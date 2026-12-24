package com.zakponeck.orangeds;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.ImageFormat;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.util.Collections;

// Orange DS v2.16: cámara DSi EN VIVO. Captura con Camera2 (frontal si
// existe) y escribe ~2 veces por segundo el frame 256x192 RGB565 en
// files/dsi_camera.rgb565, el mismo archivo que el parche
// ORANGE_DS_DSI_CAM del núcleo relee cada segundo en RequestFrame.
// Sin permiso o sin cámara, no hace nada y queda la foto/patrón.
final class DsiLiveCamera {
    private final Context ctx;
    private HandlerThread thread;
    private Handler handler;
    private CameraDevice device;
    private CameraCaptureSession session;
    private ImageReader reader;
    private volatile boolean running;
    // v2.24: generación por arranque; un callback tardío tras stop()
    // ya no puede reabrir la cámara en segundo plano.
    private volatile int generation;
    private long lastWriteMs;

    DsiLiveCamera(Context ctx) { this.ctx = ctx.getApplicationContext(); }

    boolean isRunning() { return running; }

    @SuppressLint("MissingPermission")
    synchronized boolean start() {
        if (running) return true;
        final int gen = ++generation;
        try {
            CameraManager cm = (CameraManager)
                    ctx.getSystemService(Context.CAMERA_SERVICE);
            if (cm == null) return false;
            String chosen = null;
            for (String id : cm.getCameraIdList()) {
                Integer facing = cm.getCameraCharacteristics(id)
                        .get(CameraCharacteristics.LENS_FACING);
                if (chosen == null) chosen = id;
                if (facing != null && facing
                        == CameraCharacteristics.LENS_FACING_FRONT) {
                    chosen = id; break;
                }
            }
            if (chosen == null) return false;
            thread = new HandlerThread("orange-dsi-cam");
            thread.start();
            handler = new Handler(thread.getLooper());
            reader = ImageReader.newInstance(640, 480,
                    ImageFormat.YUV_420_888, 2);
            reader.setOnImageAvailableListener(r -> {
                Image img = null;
                try {
                    img = r.acquireLatestImage();
                    if (img != null && running && gen == generation)
                        writeFrame(img);
                } catch (Throwable ignored) {
                } finally { if (img != null) img.close(); }
            }, handler);
            running = true;
            cm.openCamera(chosen, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice cam) {
                    if (!running || gen != generation) {
                        try { cam.close(); } catch (Throwable ignored) {}
                        return;
                    }
                    device = cam;
                    ImageReader currentReader = reader;
                    if (currentReader == null) {
                        try { cam.close(); } catch (Throwable ignored) {}
                        return;
                    }
                    try {
                        cam.createCaptureSession(
                                Collections.singletonList(currentReader.getSurface()),
                                new CameraCaptureSession.StateCallback() {
                                    @Override public void onConfigured(
                                            CameraCaptureSession s) {
                                        if (!running || gen != generation) {
                                            try { s.close(); } catch (Throwable ignored) {}
                                            return;
                                        }
                                        session = s;
                                        try {
                                            CaptureRequest.Builder b =
                                                    cam.createCaptureRequest(
                                                            CameraDevice
                                                                    .TEMPLATE_PREVIEW);
                                            b.addTarget(currentReader.getSurface());
                                            s.setRepeatingRequest(b.build(),
                                                    null, handler);
                                        } catch (Throwable ignored) { }
                                    }
                                    @Override public void onConfigureFailed(
                                            CameraCaptureSession s) {
                                        if (gen == generation) stop();
                                    }
                                }, handler);
                    } catch (Throwable ignored) { }
                }
                @Override public void onDisconnected(CameraDevice cam) {
                    try { cam.close(); } catch (Throwable ignored) {}
                    if (gen == generation) stop();
                }
                @Override public void onError(CameraDevice cam, int e) {
                    try { cam.close(); } catch (Throwable ignored) {}
                    if (gen == generation) stop();
                }
            }, handler);
            return true;
        } catch (Throwable t) {
            stop();
            return false;
        }
    }

    synchronized void stop() {
        generation++;
        running = false;
        try { if (session != null) session.close(); } catch (Throwable ignored) { }
        try { if (device != null) device.close(); } catch (Throwable ignored) { }
        try { if (reader != null) reader.close(); } catch (Throwable ignored) { }
        session = null; device = null; reader = null;
        if (thread != null) { thread.quitSafely(); thread = null; }
    }

    // YUV_420_888 -> recorte central 4:3 -> 256x192 RGB565 LE atómico.
    private void writeFrame(Image img) {
        long now = System.currentTimeMillis();
        if (now - lastWriteMs < 450) return;
        lastWriteMs = now;
        int w = img.getWidth(), h = img.getHeight();
        Image.Plane[] planes = img.getPlanes();
        ByteBuffer yBuf = planes[0].getBuffer();
        ByteBuffer uBuf = planes[1].getBuffer();
        ByteBuffer vBuf = planes[2].getBuffer();
        int yStride = planes[0].getRowStride();
        int uvStride = planes[1].getRowStride();
        int uvPixel = planes[1].getPixelStride();
        // Recorte central con proporción 4:3 (como la pantalla DSi).
        int cw = w, ch = w * 3 / 4;
        if (ch > h) { ch = h; cw = h * 4 / 3; }
        int x0 = (w - cw) / 2, y0 = (h - ch) / 2;
        byte[] raw = new byte[256 * 192 * 2];
        for (int dy = 0; dy < 192; dy++) {
            int sy = y0 + dy * ch / 192;
            for (int dx = 0; dx < 256; dx++) {
                int sx = x0 + dx * cw / 256;
                int yy = yBuf.get(sy * yStride + sx) & 0xFF;
                int uvIndex = (sy / 2) * uvStride + (sx / 2) * uvPixel;
                int uu = (uBuf.get(uvIndex) & 0xFF) - 128;
                int vv = (vBuf.get(uvIndex) & 0xFF) - 128;
                int r = clamp(yy + (int) (1.402f * vv));
                int g = clamp(yy - (int) (0.344f * uu + 0.714f * vv));
                int b = clamp(yy + (int) (1.772f * uu));
                int v565 = ((r & 0xF8) << 8) | ((g & 0xFC) << 3) | (b >> 3);
                int i = (dy * 256 + dx) * 2;
                raw[i] = (byte) v565;
                raw[i + 1] = (byte) (v565 >> 8);
            }
        }
        try {
            File dst = new File(ctx.getFilesDir(), "dsi_camera.rgb565");
            File tmp = new File(ctx.getFilesDir(),
                    "dsi_camera.tmp-" + System.nanoTime());
            try {
                try (FileOutputStream out = new FileOutputStream(tmp)) {
                    out.write(raw);
                    out.getFD().sync();
                }
                if (tmp.length() == raw.length) tmp.renameTo(dst);
            } finally {
                if (tmp.exists()) tmp.delete();
            }
        } catch (Throwable ignored) { }
    }

    private static int clamp(int v) {
        return v < 0 ? 0 : (v > 255 ? 255 : v);
    }
}
