package com.zakponeck.orangeds;

import android.app.Activity;
import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

// Prototipo de rendimiento: dos pantallas DS apiladas, FPS visibles, controles básicos.
public class EmulatorActivity extends Activity {
    // IDs libretro joypad
    static final int B = 0, Y = 1, SELECT = 2, START = 3, UP = 4, DOWN = 5, LEFT = 6, RIGHT = 7,
            A = 8, X = 9, L = 10, R = 11;

    private SurfaceView surface;
    private TextView fpsView;
    private volatile boolean running = false;
    private Thread emuThread;
    private AudioTrack audio;
    private String romPath;
    private File saveFile;
    private final ByteBuffer frameBuffer = ByteBuffer.allocateDirect(256 * 384 * 4).order(ByteOrder.nativeOrder());
    private final Bitmap bitmap = Bitmap.createBitmap(256, 384, Bitmap.Config.ARGB_8888);
    private volatile Rect screenRect = new Rect();

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        romPath = getIntent().getStringExtra("rom");
        File rom = new File(romPath);
        File saves = new File(getFilesDir(), "saves");
        saves.mkdirs();
        saveFile = new File(saves, rom.getName().replaceAll("\\.nds$", "") + ".sav");

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.rgb(18, 12, 8));
        surface = new SurfaceView(this);
        root.addView(surface, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        fpsView = new TextView(this);
        fpsView.setTextColor(Color.rgb(120, 255, 120));
        fpsView.setTextSize(18);
        fpsView.setBackgroundColor(Color.argb(140, 0, 0, 0));
        fpsView.setPadding(18, 8, 18, 8);
        fpsView.setText("FPS: --");
        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        flp.leftMargin = 16; flp.topMargin = 16;
        root.addView(fpsView, flp);

        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        clp.gravity = android.view.Gravity.BOTTOM;
        controls.setLayoutParams(clp);

        LinearLayout row1 = new LinearLayout(this);
        row1.addView(btn("L", L, 1));
        row1.addView(btn("↑", UP, 1));
        row1.addView(btn("X", X, 1));
        row1.addView(btn("R", R, 1));
        LinearLayout row2 = new LinearLayout(this);
        row2.addView(btn("←", LEFT, 1));
        row2.addView(btn("↓", DOWN, 1));
        row2.addView(btn("→", RIGHT, 1));
        row2.addView(btn("Y", Y, 1));
        row2.addView(btn("B", B, 1));
        row2.addView(btn("A", A, 1));
        LinearLayout row3 = new LinearLayout(this);
        row3.addView(btn("SELECT", SELECT, 1));
        row3.addView(btn("START", START, 1));
        Button exit = new Button(this);
        exit.setText("Salir");
        exit.setOnClickListener(v -> finish());
        row3.addView(exit, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        controls.addView(row1);
        controls.addView(row2);
        controls.addView(row3);
        root.addView(controls);

        surface.setOnTouchListener((v, e) -> {
            Rect r = screenRect;
            if (r.width() == 0) return true;
            // La mitad inferior del frame es la pantalla táctil.
            float fx = (e.getX() - r.left) / (float) r.width();
            float fy = (e.getY() - r.top) / (float) r.height();
            boolean pressed = e.getAction() != MotionEvent.ACTION_UP
                    && e.getAction() != MotionEvent.ACTION_CANCEL;
            int px = (int) (fx * 65534 - 32767);
            int py = (int) (fy * 65534 - 32767);
            Native.setTouch(pressed && fy >= 0.5f, clamp(px), clamp(py));
            return true;
        });

        setContentView(root);
        startEmu();
    }

    private int clamp(int v) { return Math.max(-32767, Math.min(32767, v)); }

    private Button btn(String label, int id, float weight) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(16);
        b.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, weight));
        b.setOnTouchListener((v, e) -> {
            if (e.getAction() == MotionEvent.ACTION_DOWN) Native.setButton(id, true);
            else if (e.getAction() == MotionEvent.ACTION_UP
                    || e.getAction() == MotionEvent.ACTION_CANCEL) Native.setButton(id, false);
            return true;
        });
        return b;
    }

    private void startEmu() {
        String libDir = getApplicationInfo().nativeLibraryDir;
        File sys = new File(getFilesDir(), "system"); sys.mkdirs();
        File sav = new File(getFilesDir(), "saves"); sav.mkdirs();
        if (!Native.loadCore(libDir + "/libmelonds.so", sys.getAbsolutePath(), sav.getAbsolutePath())) {
            toast("No se pudo cargar el núcleo melonDS");
            finish(); return;
        }
        if (!Native.loadGame(romPath)) {
            toast("No se pudo cargar la ROM (¿es .nds válida?)");
            Native.unload();
            finish(); return;
        }
        if (saveFile.exists()) {
            try (FileInputStream in = new FileInputStream(saveFile)) {
                byte[] data = new byte[(int) saveFile.length()];
                int off = 0, n;
                while ((n = in.read(data, off, data.length - off)) > 0) off += n;
                Native.setSaveRam(data);
            } catch (Exception ignored) {}
        }
        int minBuf = AudioTrack.getMinBufferSize(48000, AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT);
        audio = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setSampleRate(48000)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(Math.max(minBuf, 16384))
                .build();
        audio.play();

        running = true;
        emuThread = new Thread(this::emuLoop, "orange-ds-emu");
        emuThread.start();
    }

    private void emuLoop() {
        short[] audioBuf = new short[4096];
        long frameNs = 1_000_000_000L / 60;
        long next = System.nanoTime();
        int frames = 0;
        long fpsStart = System.nanoTime();
        Paint paint = new Paint();
        paint.setFilterBitmap(false);
        while (running) {
            Native.runFrame();
            int n;
            while ((n = Native.drainAudio(audioBuf)) > 0 && audio != null) {
                audio.write(audioBuf, 0, n);
            }
            int wh = Native.copyFrame(frameBuffer);
            int w = wh & 0xFFFF, h = (wh >> 16) & 0xFFFF;
            if (w > 0 && h > 0) {
                frameBuffer.rewind();
                bitmap.copyPixelsFromBuffer(frameBuffer);
                SurfaceHolder holder = surface.getHolder();
                Canvas canvas = null;
                try {
                    canvas = holder.lockCanvas();
                    if (canvas != null) {
                        int cw = canvas.getWidth(), ch = canvas.getHeight();
                        int controlsH = ch / 4;
                        int availH = ch - controlsH;
                        float scale = Math.min(cw / (float) w, availH / (float) h);
                        int dw = (int) (w * scale), dh = (int) (h * scale);
                        int dx = (cw - dw) / 2, dy = 0;
                        canvas.drawColor(Color.rgb(18, 12, 8));
                        Rect dst = new Rect(dx, dy, dx + dw, dy + dh);
                        screenRect = dst;
                        canvas.drawBitmap(bitmap, new Rect(0, 0, w, h), dst, paint);
                    }
                } catch (Exception ignored) {
                } finally {
                    if (canvas != null) {
                        try { holder.unlockCanvasAndPost(canvas); } catch (Exception ignored) {}
                    }
                }
            }
            frames++;
            long now = System.nanoTime();
            if (now - fpsStart >= 500_000_000L) {
                final double fps = frames * 1e9 / (now - fpsStart);
                frames = 0; fpsStart = now;
                runOnUiThread(() -> fpsView.setText(String.format("FPS: %.1f / 60", fps)));
            }
            next += frameNs;
            long sleep = next - System.nanoTime();
            if (sleep > 0) {
                try { Thread.sleep(sleep / 1_000_000, (int) (sleep % 1_000_000)); }
                catch (InterruptedException ignored) {}
            } else {
                next = System.nanoTime(); // va atrasado: no acumular deuda
            }
        }
    }

    @Override protected void onDestroy() {
        running = false;
        if (emuThread != null) {
            try { emuThread.join(2000); } catch (InterruptedException ignored) {}
        }
        try {
            byte[] ram = Native.getSaveRam();
            if (ram != null && ram.length > 0) {
                try (FileOutputStream os = new FileOutputStream(saveFile)) { os.write(ram); }
            }
        } catch (Exception ignored) {}
        Native.unload();
        if (audio != null) { audio.stop(); audio.release(); }
        super.onDestroy();
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
