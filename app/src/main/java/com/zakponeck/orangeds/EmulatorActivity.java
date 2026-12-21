package com.zakponeck.orangeds;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.Locale;

// Orange DS v0.2: corrección de color/audio, FPS visibles, frameskip y controles compactos.
public class EmulatorActivity extends Activity {
    // IDs libretro joypad
    static final int B = 0, Y = 1, SELECT = 2, START = 3, UP = 4, DOWN = 5, LEFT = 6, RIGHT = 7,
            A = 8, X = 9, L = 10, R = 11;

    private static final int OUTPUT_RATE = 48000;

    private GameView gameView;
    private volatile boolean running = false;
    private volatile boolean paused = false;
    private Thread emuThread;
    private AudioTrack audio;
    private String romPath;
    private File saveFile;
    private SharedPreferences prefs;

    private final Bitmap[] bitmaps = {
            Bitmap.createBitmap(256, 384, Bitmap.Config.ARGB_8888),
            Bitmap.createBitmap(256, 384, Bitmap.Config.ARGB_8888)
    };
    private final Object bitmapLock = new Object();
    private int frontBitmap = 0;
    private volatile int frameW = 256;
    private volatile int frameH = 384;
    private volatile Rect screenRect = new Rect();
    private volatile String hudText = "FPS: --";
    private volatile int currentSkip = 0;

    // Ajustes (persistentes)
    private volatile int profile;        // 0 rendimiento, 1 equilibrado, 2 calidad
    private volatile int frameskipMode;  // -1 automático, 0 sin saltos, 1..3 fijo
    private volatile boolean audioOn;
    private volatile boolean smooth;
    private volatile boolean showFps;

    private int inputRate = 32768;
    private double coreFps = 59.826;

    // Remuestreador de audio 32768 -> 48000 con estado entre bloques
    private final short[] pendingAudio = new short[32768];
    private int pendingFrames = 0;
    private double resamplePos = 0;
    private long audioFramesWritten = 0;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        prefs = getSharedPreferences("orange_ds", MODE_PRIVATE);
        profile = prefs.getInt("profile", 0);
        frameskipMode = prefs.getInt("frameskip", -1);
        audioOn = prefs.getBoolean("audio", true);
        smooth = prefs.getBoolean("smooth", false);
        showFps = prefs.getBoolean("show_fps", true);
        for (Bitmap b : bitmaps) b.setHasAlpha(false);

        romPath = getIntent().getStringExtra("rom");
        File rom = new File(romPath);
        File saves = new File(getFilesDir(), "saves");
        saves.mkdirs();
        saveFile = new File(saves, rom.getName().replaceAll("(?i)\\.nds$", "") + ".sav");

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.rgb(16, 10, 6));
        root.setMotionEventSplittingEnabled(true);

        gameView = new GameView(this);
        root.addView(gameView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // Barra superior: L / menú / R, sin tapar las pantallas
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setPadding(dp(8), dp(6), dp(8), 0);
        top.setMotionEventSplittingEnabled(true);
        top.addView(btn("L", L, 76, 42));
        View spacer = new View(this);
        top.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1));
        Button menu = plainBtn("⚙", 52, 42);
        menu.setOnClickListener(v -> showSettings());
        top.addView(menu);
        View spacer2 = new View(this);
        top.addView(spacer2, new LinearLayout.LayoutParams(0, 1, 1));
        top.addView(btn("R", R, 76, 42));
        FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        topLp.gravity = Gravity.TOP;
        root.addView(top, topLp);

        // Controles inferiores compactos: cruceta | select/start | ABXY
        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.BOTTOM);
        controls.setPadding(dp(6), dp(4), dp(6), dp(8));
        controls.setBackgroundColor(Color.argb(70, 0, 0, 0));
        controls.setMotionEventSplittingEnabled(true);

        controls.addView(dpad());
        LinearLayout center = new LinearLayout(this);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER);
        center.setMotionEventSplittingEnabled(true);
        center.addView(btn("SELECT", SELECT, 76, 36));
        View gap = new View(this);
        center.addView(gap, new LinearLayout.LayoutParams(1, dp(10)));
        center.addView(btn("START", START, 76, 36));
        controls.addView(center, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        controls.addView(abxy());

        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        clp.gravity = Gravity.BOTTOM;
        root.addView(controls, clp);

        setContentView(root);
        hideSystemBars();
        startEmu();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private LinearLayout dpad() {
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setMotionEventSplittingEnabled(true);
        grid.addView(row(null, btn("▲", UP, 44, 42), null));
        grid.addView(row(btn("◀", LEFT, 44, 42), null, btn("▶", RIGHT, 44, 42)));
        grid.addView(row(null, btn("▼", DOWN, 44, 42), null));
        return grid;
    }

    private LinearLayout abxy() {
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setMotionEventSplittingEnabled(true);
        grid.addView(row(null, btn("X", X, 44, 42), null));
        grid.addView(row(btn("Y", Y, 44, 42), null, btn("A", A, 44, 42)));
        grid.addView(row(null, btn("B", B, 44, 42), null));
        return grid;
    }

    private LinearLayout row(Button a, Button b, Button c) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setMotionEventSplittingEnabled(true);
        r.addView(a != null ? a : emptyCell());
        r.addView(b != null ? b : emptyCell());
        r.addView(c != null ? c : emptyCell());
        return r;
    }

    private View emptyCell() {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(42)));
        return v;
    }

    private StateListDrawable buttonBg() {
        GradientDrawable normal = new GradientDrawable();
        normal.setColor(Color.argb(150, 40, 26, 16));
        normal.setCornerRadius(dp(12));
        normal.setStroke(dp(1), Color.argb(200, 255, 150, 40));
        GradientDrawable pressed = new GradientDrawable();
        pressed.setColor(Color.argb(220, 255, 130, 20));
        pressed.setCornerRadius(dp(12));
        pressed.setStroke(dp(1), Color.WHITE);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed}, pressed);
        states.addState(new int[]{}, normal);
        return states;
    }

    private Button plainBtn(String label, int wDp, int hDp) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(15);
        b.setBackground(buttonBg());
        b.setMinWidth(0);
        b.setMinHeight(0);
        b.setPadding(0, 0, 0, 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(wDp), dp(hDp));
        lp.setMargins(dp(2), dp(2), dp(2), dp(2));
        b.setLayoutParams(lp);
        return b;
    }

    private Button btn(String label, int id, int wDp, int hDp) {
        Button b = plainBtn(label, wDp, hDp);
        b.setFocusable(false);
        b.setOnTouchListener((v, e) -> {
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
                v.setPressed(true);
                Native.setButton(id, true);
            } else if (action == MotionEvent.ACTION_UP
                    || action == MotionEvent.ACTION_POINTER_UP
                    || action == MotionEvent.ACTION_CANCEL) {
                v.setPressed(false);
                Native.setButton(id, false);
            }
            return true;
        });
        return b;
    }

    private void hideSystemBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                c.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemBars();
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
        inputRate = Native.getSampleRate();
        if (inputRate <= 0) inputRate = 32768;
        coreFps = Native.getFps();
        if (coreFps <= 0) coreFps = 59.826;

        if (saveFile.exists()) {
            try (FileInputStream in = new FileInputStream(saveFile)) {
                byte[] data = new byte[(int) saveFile.length()];
                int off = 0, n;
                while ((n = in.read(data, off, data.length - off)) > 0) off += n;
                Native.setSaveRam(data);
            } catch (Exception ignored) {}
        }

        int minBuf = AudioTrack.getMinBufferSize(OUTPUT_RATE, AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT);
        audio = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setSampleRate(OUTPUT_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(Math.max(minBuf, 32768))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build();
        audio.play();

        running = true;
        emuThread = new Thread(this::emuLoop, "orange-ds-emu");
        emuThread.setPriority(Thread.MAX_PRIORITY - 1);
        emuThread.start();
    }

    private int maxAutoSkip() {
        if (profile == 0) return 3;      // rendimiento
        if (profile == 1) return 2;      // equilibrado
        return 1;                        // calidad
    }

    private void emuLoop() {
        try { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY); }
        catch (Exception ignored) {}
        short[] audioIn = new short[8192];
        short[] audioOut = new short[16384];
        long targetNs = Math.round(1_000_000_000.0 / coreFps);
        long next = System.nanoTime();
        long fpsStart = next;
        int coreFrames = 0;
        int displayedFrames = 0;
        long frameIndex = 0;
        int skipCountdown = 0;

        while (running) {
            if (paused) {
                try { Thread.sleep(40); } catch (InterruptedException ignored) {}
                next = System.nanoTime();
                fpsStart = next;
                coreFrames = 0;
                displayedFrames = 0;
                continue;
            }

            boolean skip;
            if (frameskipMode > 0) {
                skip = (frameIndex % (frameskipMode + 1)) != 0;
                currentSkip = skip ? frameskipMode : 0;
            } else if (frameskipMode == 0) {
                skip = false;
                currentSkip = 0;
            } else {
                skip = skipCountdown > 0;
                if (skip) skipCountdown--;
                currentSkip = skip ? skipCountdown + 1 : 0;
            }
            Native.setSkipVideo(skip);

            long frameStart = System.nanoTime();
            Native.runFrame();
            long coreNs = System.nanoTime() - frameStart;

            int n;
            while ((n = Native.drainAudio(audioIn)) > 0) {
                if (audioOn && audio != null) writeAudio(audioIn, n, audioOut);
            }

            if (!skip) {
                int back = 1 - frontBitmap;
                int wh = Native.copyFrameToBitmap(bitmaps[back]);
                int w = wh & 0xFFFF, h = (wh >> 16) & 0xFFFF;
                if (w > 0 && h > 0) {
                    frameW = w;
                    frameH = h;
                    synchronized (bitmapLock) { frontBitmap = back; }
                    displayedFrames++;
                    gameView.postInvalidate();
                }
            }

            coreFrames++;
            frameIndex++;

            // Frameskip automático según lo que tardó el núcleo en este frame.
            if (frameskipMode < 0 && !skip) {
                int max = maxAutoSkip();
                if (coreNs > targetNs * 2.2) skipCountdown = max;
                else if (coreNs > targetNs * 1.6) skipCountdown = Math.min(2, max);
                else if (coreNs > targetNs * 1.15) skipCountdown = Math.min(1, max);
            }

            long now = System.nanoTime();
            if (now - fpsStart >= 500_000_000L) {
                double fps = coreFrames * 1e9 / (now - fpsStart);
                double shown = displayedFrames * 1e9 / (now - fpsStart);
                double speed = fps / coreFps * 100.0;
                String skipLabel = frameskipMode < 0
                        ? "auto " + currentSkip
                        : String.valueOf(frameskipMode);
                hudText = String.format(Locale.US,
                        "FPS %.1f/%.1f · %.0f%% · ver %.0f · salto %s",
                        fps, coreFps, speed, shown, skipLabel);
                coreFrames = 0;
                displayedFrames = 0;
                fpsStart = now;
                gameView.postInvalidate();
            }

            next += targetNs;
            long sleep = next - System.nanoTime();
            if (sleep > 0) {
                try { Thread.sleep(sleep / 1_000_000, (int) (sleep % 1_000_000)); }
                catch (InterruptedException ignored) {}
            } else if (sleep < -targetNs) {
                next = System.nanoTime(); // atrasado: no acumular deuda
            }
        }
    }

    // El núcleo entrega audio a 32768 Hz; antes se reproducía como 48000 Hz
    // (tono agudo y distorsión). Aquí se remuestrea bien a 48000 Hz, con
    // ajuste dinámico leve según la cola y escritura no bloqueante para que
    // el audio nunca frene la emulación.
    private void writeAudio(short[] in, int count, short[] out) {
        int inFrames = count / 2;
        if (inFrames <= 0) return;

        long queued = audioFramesWritten - audio.getPlaybackHeadPosition();
        if (queued > 14000) return; // cola llena: descartar para no atrasar el sonido

        if (pendingFrames + inFrames > pendingAudio.length / 2) {
            pendingFrames = 0;
            resamplePos = 0;
        }
        System.arraycopy(in, 0, pendingAudio, pendingFrames * 2, inFrames * 2);
        pendingFrames += inFrames;

        double ratio = (double) inputRate / OUTPUT_RATE;
        if (queued < 1200) ratio *= 0.94;       // estirar un poco si falta audio
        else if (queued < 2600) ratio *= 0.97;
        else if (queued > 9000) ratio *= 1.03;  // acortar si sobra

        int outFrames = 0;
        int maxOut = out.length / 2;
        while (outFrames < maxOut) {
            int i = (int) resamplePos;
            if (i + 1 >= pendingFrames) break;
            double frac = resamplePos - i;
            int l0 = pendingAudio[i * 2], r0 = pendingAudio[i * 2 + 1];
            int l1 = pendingAudio[i * 2 + 2], r1 = pendingAudio[i * 2 + 3];
            out[outFrames * 2] = limit((l0 + (l1 - l0) * frac) * 0.82);
            out[outFrames * 2 + 1] = limit((r0 + (r1 - r0) * frac) * 0.82);
            outFrames++;
            resamplePos += ratio;
        }

        int consumed = Math.min((int) resamplePos, pendingFrames);
        if (consumed > 0) {
            int remain = pendingFrames - consumed;
            System.arraycopy(pendingAudio, consumed * 2, pendingAudio, 0, remain * 2);
            pendingFrames = remain;
            resamplePos -= consumed;
        }

        if (outFrames > 0) {
            int written = audio.write(out, 0, outFrames * 2, AudioTrack.WRITE_NON_BLOCKING);
            if (written > 0) audioFramesWritten += written / 2;
        }
    }

    private short limit(double v) {
        if (v > 28000) v = 28000 + (v - 28000) * 0.25;
        else if (v < -28000) v = -28000 + (v + 28000) * 0.25;
        if (v > 32767) v = 32767;
        else if (v < -32768) v = -32768;
        return (short) v;
    }

    private void showSettings() {
        paused = true;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), dp(8));

        Button profileBtn = new Button(this);
        Button skipBtn = new Button(this);
        Button audioBtn = new Button(this);
        Button smoothBtn = new Button(this);
        Button fpsBtn = new Button(this);
        Button resetBtn = new Button(this);
        Button exitBtn = new Button(this);
        resetBtn.setText("Reiniciar juego");
        exitBtn.setText("Salir");

        Runnable refresh = () -> {
            profileBtn.setText("Perfil: " + new String[]{
                    "Rendimiento", "Equilibrado", "Calidad"}[profile]);
            skipBtn.setText("Frameskip: " + (frameskipMode < 0
                    ? "Automático" : frameskipMode == 0 ? "Sin saltos" : String.valueOf(frameskipMode)));
            audioBtn.setText("Audio: " + (audioOn ? "Activado" : "Silencio"));
            smoothBtn.setText("Pantalla: " + (smooth ? "Suave" : "Píxel nítido"));
            fpsBtn.setText("Contador FPS: " + (showFps ? "Visible" : "Oculto"));
        };
        refresh.run();

        profileBtn.setOnClickListener(v -> {
            profile = (profile + 1) % 3;
            prefs.edit().putInt("profile", profile).apply();
            refresh.run();
        });
        skipBtn.setOnClickListener(v -> {
            frameskipMode++;
            if (frameskipMode > 3) frameskipMode = -1;
            prefs.edit().putInt("frameskip", frameskipMode).apply();
            refresh.run();
        });
        audioBtn.setOnClickListener(v -> {
            audioOn = !audioOn;
            prefs.edit().putBoolean("audio", audioOn).apply();
            refresh.run();
        });
        smoothBtn.setOnClickListener(v -> {
            smooth = !smooth;
            prefs.edit().putBoolean("smooth", smooth).apply();
            refresh.run();
            gameView.postInvalidate();
        });
        fpsBtn.setOnClickListener(v -> {
            showFps = !showFps;
            prefs.edit().putBoolean("show_fps", showFps).apply();
            refresh.run();
            gameView.postInvalidate();
        });

        box.addView(profileBtn);
        box.addView(skipBtn);
        box.addView(audioBtn);
        box.addView(smoothBtn);
        box.addView(fpsBtn);
        box.addView(resetBtn);
        box.addView(exitBtn);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Orange DS — ajustes")
                .setView(scroll)
                .setPositiveButton("Seguir jugando", null)
                .create();
        resetBtn.setOnClickListener(v -> {
            Native.reset();
            dialog.dismiss();
        });
        exitBtn.setOnClickListener(v -> {
            dialog.dismiss();
            finish();
        });
        dialog.setOnDismissListener(d -> {
            paused = false;
            hideSystemBars();
        });
        dialog.show();
    }

    private void saveRam() {
        try {
            byte[] ram = Native.getSaveRam();
            if (ram != null && ram.length > 0) {
                try (FileOutputStream os = new FileOutputStream(saveFile)) { os.write(ram); }
            }
        } catch (Exception ignored) {}
    }

    @Override protected void onPause() {
        super.onPause();
        paused = true;
        saveRam();
    }

    @Override protected void onResume() {
        super.onResume();
        paused = false;
        hideSystemBars();
    }

    @Override protected void onDestroy() {
        running = false;
        paused = false;
        if (emuThread != null) {
            emuThread.interrupt();
            try { emuThread.join(3000); } catch (InterruptedException ignored) {}
        }
        saveRam();
        if (emuThread == null || !emuThread.isAlive()) Native.unload();
        if (audio != null) {
            try { audio.stop(); } catch (Exception ignored) {}
            audio.release();
        }
        super.onDestroy();
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private class GameView extends View {
        private final Paint paint = new Paint();
        private final Paint hudPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint hudBg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint linePaint = new Paint();
        private int touchPointer = -1;

        GameView(Context context) {
            super(context);
            setBackgroundColor(Color.rgb(16, 10, 6));
            hudPaint.setColor(Color.rgb(140, 255, 140));
            hudPaint.setTextSize(dp(13));
            hudPaint.setFakeBoldText(true);
            hudBg.setColor(Color.argb(170, 0, 0, 0));
            linePaint.setColor(Color.argb(160, 255, 150, 40));
            linePaint.setStrokeWidth(Math.max(1, dp(1)));
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int cw = getWidth(), ch = getHeight();
            canvas.drawColor(Color.rgb(16, 10, 6));
            int reservedBottom = cw > ch ? dp(40) : dp(150);
            int topReserve = dp(52);
            int availH = Math.max(1, ch - reservedBottom - topReserve);
            int w = frameW, h = frameH;
            float scale = Math.min(cw / (float) w, availH / (float) h);
            int dw = Math.max(1, (int) (w * scale));
            int dh = Math.max(1, (int) (h * scale));
            int dx = (cw - dw) / 2;
            int dy = topReserve + Math.max(0, (availH - dh) / 2);
            Rect dst = new Rect(dx, dy, dx + dw, dy + dh);
            screenRect = dst;

            paint.setFilterBitmap(smooth);
            paint.setAntiAlias(smooth);
            synchronized (bitmapLock) {
                canvas.drawBitmap(bitmaps[frontBitmap], new Rect(0, 0, w, h), dst, paint);
            }
            canvas.drawLine(dx, dy + dh / 2f, dx + dw, dy + dh / 2f, linePaint);

            if (showFps) {
                String text = hudText;
                float tw = hudPaint.measureText(text);
                RectF bg = new RectF(dp(8), dp(54), dp(8) + tw + dp(16), dp(54) + dp(28));
                canvas.drawRoundRect(bg, dp(8), dp(8), hudBg);
                canvas.drawText(text, dp(16), dp(54) + dp(20), hudPaint);
            }
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            Rect r = screenRect;
            if (r.width() == 0 || r.height() == 0) return true;
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
                int idx = e.getActionIndex();
                float fy = (e.getY(idx) - r.top) / (float) r.height();
                if (fy >= 0.5f && fy <= 1.0f) touchPointer = e.getPointerId(idx);
            }
            if (touchPointer < 0) return true;
            int idx = e.findPointerIndex(touchPointer);
            if (idx < 0) {
                Native.setTouch(false, 0, 0);
                touchPointer = -1;
                return true;
            }
            float fx = (e.getX(idx) - r.left) / (float) r.width();
            float fy = (e.getY(idx) - r.top) / (float) r.height();
            boolean pressed = action != MotionEvent.ACTION_UP
                    && action != MotionEvent.ACTION_POINTER_UP
                    && action != MotionEvent.ACTION_CANCEL;
            // Coordenadas libretro sobre todo el frame; la mitad inferior es táctil.
            int px = clamp((int) (fx * 65534 - 32767));
            int py = clamp((int) (fy * 65534 - 32767));
            Native.setTouch(pressed && fy >= 0.5f, px, py);
            if (!pressed) touchPointer = -1;
            return true;
        }

        private int clamp(int v) { return Math.max(-32767, Math.min(32767, v)); }
    }
}
