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

// Orange DS v1.7: insets seguros, estados manuales con CRC32 y red de seguridad de audio; audio claro de v1.5 (volumen real, presencia en agudos y tono
// estable en bajones) sobre el pulido de v1.4 y pantallas de v1.3.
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
    private volatile Rect screenRectTop = new Rect();
    private volatile Rect screenRectBottom = new Rect();
    private volatile String hudText = "FPS: --";
    private volatile int currentSkip = 0;

    // Ajustes (persistentes)
    private volatile int profile;        // 0 rendimiento, 1 equilibrado, 2 calidad
    private volatile int frameskipMode;  // -1 automático, 0 sin saltos, 1..3 fijo
    private volatile boolean audioOn;
    private volatile float audioVolume = 1f; // 0.7..1.3, visible en ajustes
    private volatile boolean smooth;
    private volatile boolean showFps;
    private String gamePrefix = "";
    private String romName = "";
    private volatile int layoutMode = 0; // 0 arriba/abajo, 1 abajo/arriba
    private volatile int speed = 1;
    private volatile boolean autoState = true;
    private volatile boolean editMode = false;
    private volatile boolean screenEditMode = false;
    private volatile boolean settingsOpen = false;
    private volatile boolean audioFlushRequested = false;
    private int lastSaveRamHash = 0;
    private boolean saveRamHashKnown = false;
    private volatile boolean savWriteBusy = false;
    // El núcleo solo se descarga tras esperar al hilo que guarda el estado:
    // antes serialize() y unload/deinit podían correr a la vez al salir y
    // el .autostate quedaba corrupto (pantalla blanca/letras raras al volver).
    private volatile boolean coreAlive = false;
    private volatile Thread lastSaveThread = null;
    // Posición/tamaño de cada pantalla por separado (0 = mitad superior
    // del frame, 1 = mitad inferior), guardados por orientación.
    private final float[] screenOffX = {0f, 0f};
    private final float[] screenOffY = {0f, 0f};
    private final float[] screenScale = {1f, 1f};
    private volatile int editScreen = 0; // pantalla elegida en edición
    private final Object emuLock = new Object();
    private final java.util.Map<String, View> clusters = new java.util.HashMap<>();
    private final java.util.List<Button> controlButtons = new java.util.ArrayList<>();
    private int ctrlScale = 1; // 0 chico, 1 mediano, 2 grande
    private float ctrlAlpha = 1f;

    private int inputRate = 32768;
    private double coreFps = 59.826;

    // Remuestreador de audio 32768 -> 48000 con estado entre bloques
    private final short[] pendingAudio = new short[32768];
    private int pendingFrames = 0;
    private double resamplePos = 0;
    private long audioFramesWritten = 0;
    private double smoothedRatio = -1;
    // Salida no aceptada por AudioTrack (escritura no bloqueante parcial):
    // se conserva y se reintenta, en vez de perder un trozo y hacer clic.
    private final short[] pendingOut = new short[32768];
    private int pendingOutFrames = 0;
    // Presencia: paso bajo por canal para realzar agudos sin aspereza.
    private double presenceLpL = 0, presenceLpR = 0;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("orange_ds", MODE_PRIVATE);
        String romExtra = getIntent() != null ? getIntent().getStringExtra("rom") : null;
        if (romExtra == null || romExtra.isEmpty()) { finish(); return; }
        romName = new File(romExtra).getName();
        gamePrefix = "game_" + romName + "_";
        profile = prefs.getInt(gamePrefix + "profile", prefs.getInt("profile", 0));
        frameskipMode = prefs.getInt(gamePrefix + "frameskip", prefs.getInt("frameskip", -1));
        audioOn = prefs.getBoolean(gamePrefix + "audio", prefs.getBoolean("audio", true));
        audioVolume = prefs.getFloat(gamePrefix + "audio_volume",
                prefs.getFloat("audio_volume", 1f));
        if (!(audioVolume >= 0.5f && audioVolume <= 1.5f)) audioVolume = 1f;
        smooth = prefs.getBoolean(gamePrefix + "smooth", prefs.getBoolean("smooth", false));
        showFps = prefs.getBoolean("show_fps", true);
        layoutMode = prefs.getInt(gamePrefix + "layout", 0);
        autoState = prefs.getBoolean("autostate", true);
        ctrlScale = prefs.getInt("ctrl_scale", 1);
        ctrlAlpha = prefs.getFloat("ctrl_alpha", 1f);
        // Preferencias fuera de rango (p. ej. de una versión anterior) no
        // deben tumbar la app al abrir ajustes: se acotan a valores válidos.
        profile = Math.max(0, Math.min(2, profile));
        frameskipMode = Math.max(-1, Math.min(3, frameskipMode));
        layoutMode = layoutMode == 1 ? 1 : 0;
        ctrlScale = Math.max(0, Math.min(2, ctrlScale));
        if (!(ctrlAlpha >= 0.3f && ctrlAlpha <= 1f)) ctrlAlpha = 1f;
        loadScreenLayout();
        for (Bitmap b : bitmaps) { b.setHasAlpha(false); b.eraseColor(Color.rgb(16, 10, 6)); }

        romPath = romExtra;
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
        Button btnL = btn("L", L, 76, 42); btnL.setTag("L"); clusters.put("L", btnL); top.addView(btnL);
        View spacer = new View(this);
        top.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1));
        Button menu = plainBtn("⚙", 52, 42);
        menu.setContentDescription("Abrir ajustes del juego");
        menu.setTag("menu"); clusters.put("menu", menu);
        menu.setOnClickListener(v -> {
            if (editMode || screenEditMode) finishEdit(); else showSettings();
        });
        top.addView(menu);
        View spacer2 = new View(this);
        top.addView(spacer2, new LinearLayout.LayoutParams(0, 1, 1));
        Button btnR = btn("R", R, 76, 42); btnR.setTag("R"); clusters.put("R", btnR); top.addView(btnR);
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

        LinearLayout dpadView = dpad(); tagCluster(dpadView, "dpad");
        clusters.put("dpad", dpadView);
        controls.addView(dpadView);
        LinearLayout center = new LinearLayout(this);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER);
        center.setMotionEventSplittingEnabled(true);
        center.addView(btn("SELECT", SELECT, 76, 36));
        View gap = new View(this);
        center.addView(gap, new LinearLayout.LayoutParams(1, dp(10)));
        center.addView(btn("START", START, 76, 36));
        tagCluster(center, "center"); clusters.put("center", center);
        controls.addView(center, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        LinearLayout abxyView = abxy(); tagCluster(abxyView, "abxy");
        clusters.put("abxy", abxyView);
        controls.addView(abxyView);

        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        clp.gravity = Gravity.BOTTOM;
        root.addView(controls, clp);

        setContentView(root);
        // Insets: si aparecen las barras (gesto/botones), L/⚙/R y los
        // controles se apartan y siguen tocables; en inmersivo quedan igual.
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int left, topInset, right, bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars());
                left = bars.left; topInset = bars.top; right = bars.right; bottom = bars.bottom;
            } else {
                left = insets.getSystemWindowInsetLeft();
                topInset = insets.getSystemWindowInsetTop();
                right = insets.getSystemWindowInsetRight();
                bottom = insets.getSystemWindowInsetBottom();
            }
            top.setPadding(dp(8) + left, dp(6) + topInset, dp(8) + right, 0);
            controls.setPadding(dp(6) + left, dp(4), dp(6) + right, dp(8) + bottom);
            return insets;
        });
        root.requestApplyInsets();
        hideSystemBars();
        root.post(this::applyControlLayout);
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
        b.setContentDescription(label);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(label.length() > 2 ? 12 : 15);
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
        String desc;
        switch (id) {
            case UP: desc = "Cruceta arriba"; break;
            case DOWN: desc = "Cruceta abajo"; break;
            case LEFT: desc = "Cruceta izquierda"; break;
            case RIGHT: desc = "Cruceta derecha"; break;
            case L: desc = "Botón L"; break;
            case R: desc = "Botón R"; break;
            case SELECT: desc = "Botón SELECT"; break;
            case START: desc = "Botón START"; break;
            default: desc = "Botón " + label; break;
        }
        b.setContentDescription(desc);
        controlButtons.add(b);
        b.setOnTouchListener((v, e) -> {
            if (screenEditMode) return true; // en edición de pantalla los botones no juegan
            if (editMode) return dragCluster(v, e);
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

    private void tagCluster(View v, String name) {
        v.setTag(name);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) tagCluster(g.getChildAt(i), name);
        }
    }

    private String orientKey() {
        return getResources().getConfiguration().orientation
                == android.content.res.Configuration.ORIENTATION_LANDSCAPE ? "land" : "port";
    }

    private void applyControlLayout() {
        float scale = ctrlScale == 0 ? 0.82f : ctrlScale == 2 ? 1.22f : 1f;
        for (java.util.Map.Entry<String, View> e : clusters.entrySet()) {
            View v = e.getValue();
            v.setScaleX(scale); v.setScaleY(scale);
            v.setAlpha(ctrlAlpha);
            v.setTranslationX(prefs.getFloat("ctrl_" + orientKey() + "_" + e.getKey() + "_x", 0f));
            v.setTranslationY(prefs.getFloat("ctrl_" + orientKey() + "_" + e.getKey() + "_y", 0f));
            clampCluster(v);
        }
    }

    // Ningún grupo de botones (sobre todo ⚙, la única salida de los ajustes)
    // puede quedar fuera de la pantalla: siempre quedan 48dp visibles.
    // También rescata posiciones guardadas fuera de pantalla por versiones
    // anteriores, sin borrar el resto del acomodo.
    private void clampCluster(View v) {
        int sw = getResources().getDisplayMetrics().widthPixels;
        int sh = getResources().getDisplayMetrics().heightPixels;
        int keep = dp(48);
        float maxTx = Math.max(0, sw - keep);
        float maxTy = Math.max(0, sh - keep);
        v.setTranslationX(Math.max(-maxTx, Math.min(maxTx, v.getTranslationX())));
        v.setTranslationY(Math.max(-maxTy, Math.min(maxTy, v.getTranslationY())));
    }

    private void clearInputs() {
        for (int id = 0; id < 16; id++) Native.setButton(id, false);
        // Ningún botón queda pintado como presionado tras pausa/ajustes.
        for (Button b : controlButtons) b.setPressed(false);
        Native.setTouch(false, 0, 0);
        if (gameView != null) gameView.touchPointer = -1;
    }

    private void updateKeepScreenOn() {
        if (running && !paused && !settingsOpen)
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private float dragStartRawX, dragStartRawY, dragStartTx, dragStartTy;
    private boolean dragCluster(View v, MotionEvent e) {
        Object tag = v.getTag();
        View cluster = tag != null ? clusters.get(tag.toString()) : null;
        if (cluster == null) cluster = v;
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            dragStartRawX = e.getRawX(); dragStartRawY = e.getRawY();
            dragStartTx = cluster.getTranslationX(); dragStartTy = cluster.getTranslationY();
            cluster.bringToFront();
        } else if (action == MotionEvent.ACTION_MOVE) {
            cluster.setTranslationX(dragStartTx + e.getRawX() - dragStartRawX);
            cluster.setTranslationY(dragStartTy + e.getRawY() - dragStartRawY);
            clampCluster(cluster);
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            String name = tag != null ? tag.toString() : "x";
            prefs.edit()
                    .putFloat("ctrl_" + orientKey() + "_" + name + "_x", cluster.getTranslationX())
                    .putFloat("ctrl_" + orientKey() + "_" + name + "_y", cluster.getTranslationY())
                    .apply();
        }
        return true;
    }

    private void finishEdit() {
        boolean wasScreen = screenEditMode;
        editMode = false;
        screenEditMode = false;
        paused = false;
        clearInputs();
        audioFlushRequested = true;
        updateKeepScreenOn();
        if (wasScreen) saveScreenLayout();
        toast(wasScreen ? "Pantallas guardadas" : "Controles guardados");
        gameView.postInvalidate();
        hideSystemBars();
    }

    private void loadScreenLayout() {
        String o = orientKey();
        // Migración desde v1.1/v1.2: si aún no hay datos por pantalla, ambas
        // heredan la posición/tamaño conjuntos que ya tenía Brandon.
        float legacyX = prefs.getFloat("screen_" + o + "_x", 0f);
        float legacyY = prefs.getFloat("screen_" + o + "_y", 0f);
        float legacyScale = prefs.getFloat("screen_" + o + "_scale", 1f);
        String[] names = {"top", "bottom"};
        for (int i = 0; i < 2; i++) {
            String k = "screen_" + o + "_" + names[i] + "_";
            screenOffX[i] = prefs.getFloat(k + "x", legacyX);
            screenOffY[i] = prefs.getFloat(k + "y", legacyY);
            screenScale[i] = prefs.getFloat(k + "scale", legacyScale);
            if (screenScale[i] < 0.4f || screenScale[i] > 1.8f) screenScale[i] = 1f;
        }
    }

    private void saveScreenLayout() {
        String o = orientKey();
        String[] names = {"top", "bottom"};
        SharedPreferences.Editor e = prefs.edit();
        for (int i = 0; i < 2; i++) {
            String k = "screen_" + o + "_" + names[i] + "_";
            e.putFloat(k + "x", screenOffX[i])
                    .putFloat(k + "y", screenOffY[i])
                    .putFloat(k + "scale", screenScale[i]);
        }
        e.apply();
    }

    @Override public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        applyControlLayout();
        loadScreenLayout();
        if (gameView != null) gameView.postInvalidate();
    }

    private File stateFile(String suffix) {
        File dir = new File(getFilesDir(), "states"); dir.mkdirs();
        return new File(dir, romName.replaceAll("(?i)\\.nds$", "") + suffix);
    }

    // Formato del estado automático v1.2: cabecera "ORANGEDS1" + longitud +
    // CRC32 + datos. Así un archivo corrupto/truncado se detecta y se
    // descarta en vez de cargarse y dejar pantalla blanca o letras raras.
    private static final byte[] AUTO_MAGIC = {'O', 'R', 'A', 'N', 'G', 'E', 'D', 'S', '1'};

    private byte[] wrapAutoState(byte[] data) {
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        crc.update(data);
        java.nio.ByteBuffer buf = java.nio.ByteBuffer.allocate(AUTO_MAGIC.length + 8 + 8 + data.length);
        buf.put(AUTO_MAGIC);
        buf.putLong(data.length);
        buf.putLong(crc.getValue());
        buf.put(data);
        return buf.array();
    }

    private Thread saveState(String suffix, String label) {
        final Thread prev = lastSaveThread;
        Thread t = new Thread(() -> {
            if (prev != null && prev != Thread.currentThread()) {
                try { prev.join(); } catch (InterruptedException ignored) {}
            }
            String msg = null;
            synchronized (emuLock) {
                try {
                    if (!coreAlive) throw new Exception("núcleo descargado");
                    byte[] data = Native.serializeState();
                    if (data == null || data.length == 0) throw new Exception("sin datos");
                    // Todos los estados (manuales y automático) llevan
                    // cabecera + CRC32; los manuales viejos sin cabecera
                    // se siguen pudiendo cargar (ver loadStateFile).
                    byte[] out = wrapAutoState(data);
                    File tmp = new File(stateFile(suffix).getAbsolutePath() + ".tmp");
                    try (FileOutputStream os = new FileOutputStream(tmp)) {
                        os.write(out);
                        os.getFD().sync(); // que un corte no deje el estado a medias
                    }
                    if (!tmp.renameTo(stateFile(suffix))) {
                        tmp.delete();
                        throw new Exception("no se pudo guardar");
                    }
                    if (label != null)
                        msg = label + " guardado (" + formatSize(data.length) + ")";
                } catch (Exception ex) {
                    if (label != null) msg = "No se pudo guardar el estado";
                }
            }
            if (msg != null) {
                final String m = msg;
                runOnUiThread(() -> toast(m));
            }
        }, "save-state");
        lastSaveThread = t;
        t.start();
        return t;
    }

    private static String formatSize(long bytes) {
        if (bytes >= 1024 * 1024)
            return String.format(Locale.US, "%.1f MB", bytes / 1048576.0);
        return Math.max(1, bytes / 1024) + " KB";
    }

    private byte[] readAll(File f) throws Exception {
        if (f.length() <= 0 || f.length() > 64L * 1024 * 1024)
            throw new Exception("estado fuera de tamaño válido");
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] data = new byte[(int) f.length()];
            int off = 0, n;
            while ((n = in.read(data, off, data.length - off)) > 0) off += n;
            if (off != data.length) throw new Exception("lectura incompleta");
            return data;
        }
    }

    private boolean hasStateMagic(byte[] raw) {
        if (raw == null || raw.length <= AUTO_MAGIC.length + 16) return false;
        for (int i = 0; i < AUTO_MAGIC.length; i++)
            if (raw[i] != AUTO_MAGIC[i]) return false;
        return true;
    }

    // Devuelve los datos si cabecera, longitud y CRC32 cuadran; null si no.
    private byte[] unwrapState(byte[] raw) {
        if (!hasStateMagic(raw)) return null;
        int head = AUTO_MAGIC.length + 16;
        java.nio.ByteBuffer buf = java.nio.ByteBuffer.wrap(raw);
        buf.position(AUTO_MAGIC.length);
        long len = buf.getLong();
        long crcExpected = buf.getLong();
        if (len <= 0 || len != raw.length - head) return null;
        byte[] data = new byte[(int) len];
        buf.get(data);
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        crc.update(data);
        return crc.getValue() == crcExpected ? data : null;
    }

    private boolean loadStateFile(File f) {
        if (!f.exists()) return false;
        synchronized (emuLock) {
            try {
                if (!coreAlive) return false;
                byte[] raw = readAll(f);
                // Nuevo formato con CRC32; el manual antiguo sin cabecera
                // (v1.6 y anteriores) se acepta tal cual para no perderlo.
                byte[] data = hasStateMagic(raw) ? unwrapState(raw) : raw;
                if (data == null) return false;
                int expected = Native.serializeSize();
                if (expected > 0 && data.length != expected) return false;
                return Native.unserializeState(data);
            } catch (Exception e) { return false; }
        }
    }

    // Carga el estado automático solo si trae cabecera y CRC válidos. El de
    // v1.0/v1.1 (sin cabecera) pudo quedar corrupto por la carrera al salir:
    // se aparta como .bak y se entra con la partida .sav, sin pantalla blanca.
    // Devuelve: 1 cargado, 0 no había, -1 descartado por incompatible/corrupto.
    private int loadAutoState() {
        File f = stateFile(".autostate");
        if (!f.exists()) return 0;
        synchronized (emuLock) {
            try {
                if (!coreAlive) return 0;
                byte[] raw = readAll(f);
                if (!hasStateMagic(raw)) {
                    File bak = new File(f.getAbsolutePath() + ".bak");
                    if (bak.exists()) bak.delete();
                    f.renameTo(bak);
                    return -1;
                }
                byte[] data = unwrapState(raw);
                int expected = Native.serializeSize();
                if (data == null || (expected > 0 && data.length != expected)) {
                    f.delete();
                    return -1;
                }
                if (!Native.unserializeState(data)) { f.delete(); return -1; }
                return 1;
            } catch (Exception e) {
                return -1;
            }
        }
    }

    // Muestra de inmediato el frame tras cargar estado/reiniciar, aunque el
    // juego esté en pausa detrás del diálogo de ajustes.
    private void refreshFrameOnce() {
        synchronized (emuLock) {
            if (!coreAlive) return;
            Native.runFrame();
            int back = 1 - frontBitmap;
            int wh = Native.copyFrameToBitmap(bitmaps[back]);
            int w = wh & 0xFFFF, h = (wh >> 16) & 0xFFFF;
            if (w > 0 && h > 0) {
                frameW = w; frameH = h;
                synchronized (bitmapLock) { frontBitmap = back; }
            }
        }
        short[] discard = new short[8192];
        while (Native.drainAudio(discard) > 0) { /* audio del estado anterior */ }
        if (gameView != null) gameView.postInvalidate();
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
        Native.setOption("melonds_screen_layout", layoutMode == 0 ? "Top/Bottom" : "Bottom/Top");
        if (!Native.loadCore(libDir + "/libmelonds.so", sys.getAbsolutePath(), sav.getAbsolutePath())) {
            toast("No se pudo cargar el núcleo melonDS");
            finish(); return;
        }
        if (!Native.loadGame(romPath)) {
            toast("No se pudo cargar la ROM (¿es .nds válida?)");
            Native.unload();
            finish(); return;
        }
        coreAlive = true;
        inputRate = Native.getSampleRate();
        if (inputRate <= 0) inputRate = 32768;
        coreFps = Native.getFps();
        if (coreFps <= 0) coreFps = 59.826;

        if (saveFile.exists() && saveFile.length() > 0
                && saveFile.length() <= 16L * 1024 * 1024) {
            try (FileInputStream in = new FileInputStream(saveFile)) {
                byte[] data = new byte[(int) saveFile.length()];
                int off = 0, n;
                while ((n = in.read(data, off, data.length - off)) > 0) off += n;
                Native.setSaveRam(data);
                lastSaveRamHash = java.util.Arrays.hashCode(data);
                saveRamHashKnown = true;
            } catch (Exception ignored) {}
        }

        // Correr unos frames antes de cargar el estado: el núcleo queda
        // inicializado y ya hay imagen, en vez de cargar sobre un núcleo
        // recién abierto (eso dejaba pantalla blanca/letras raras).
        synchronized (emuLock) {
            for (int i = 0; i < 3; i++) Native.runFrame();
        }
        if (autoState) {
            int r = loadAutoState();
            if (r == 1) toast("Estado automático cargado: sigues donde ibas");
            else if (r == -1) toast("Estado automático anterior dañado descartado: "
                    + "entras con tu partida guardada");
        }
        synchronized (emuLock) {
            Native.runFrame();
            int wh = Native.copyFrameToBitmap(bitmaps[frontBitmap]);
            int w = wh & 0xFFFF, h = (wh >> 16) & 0xFFFF;
            if (w > 0 && h > 0) { frameW = w; frameH = h; }
        }
        short[] discard = new short[8192];
        while (Native.drainAudio(discard) > 0) { /* descartar audio de arranque */ }

        // Si el audio del sistema falla al crear la pista, el juego sigue
        // en silencio en vez de cerrarse al abrir.
        try {
            int minBuf = AudioTrack.getMinBufferSize(OUTPUT_RATE,
                    AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
            audio = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_GAME)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setSampleRate(OUTPUT_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                    .setBufferSizeInBytes(Math.max(minBuf * 2, 65536))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build();
            if (audio.getState() != AudioTrack.STATE_INITIALIZED)
                throw new IllegalStateException("AudioTrack no inicializado");
            audio.play();
        } catch (Exception e) {
            if (audio != null) {
                try { audio.release(); } catch (Exception ignored) {}
                audio = null;
            }
            toast("Audio no disponible en este momento: el juego sigue en silencio");
        }

        running = true;
        updateKeepScreenOn();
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
        double coreNsEma = targetNs;
        boolean audioGateWasOpen = true;
        long lastSavCheck = System.nanoTime();

        while (running) {
            if (paused) {
                if (audioGateWasOpen) { flushAudioQueue(); audioGateWasOpen = false; }
                try { Thread.sleep(40); } catch (InterruptedException ignored) {}
                next = System.nanoTime();
                fpsStart = next;
                coreFrames = 0;
                displayedFrames = 0;
                continue;
            }
            // Al volver de pausa, silenciar, cambiar velocidad o cargar un
            // estado, la cola vieja se descarta: si no, sonaba un trozo del
            // momento anterior y el remuestreador arrancaba desfasado.
            boolean audioGateOpen = audioOn && speed == 1;
            if (audioFlushRequested || audioGateOpen != audioGateWasOpen) {
                flushAudioQueue();
                audioFlushRequested = false;
                audioGateWasOpen = audioGateOpen;
            }
            // Partida .sav: respaldo periódico solo si cambió, para que un
            // cierre forzado o quedarse sin batería no pierda lo guardado
            // en el juego desde el último onPause.
            long nowSav = System.nanoTime();
            if (nowSav - lastSavCheck >= 20_000_000_000L) {
                lastSavCheck = nowSav;
                maybeAutoSaveRam();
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
            synchronized (emuLock) { Native.runFrame(); }
            long coreNs = System.nanoTime() - frameStart;

            int n;
            while ((n = Native.drainAudio(audioIn)) > 0) {
                if (audioOn && audio != null && speed == 1) writeAudio(audioIn, n, audioOut);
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

            // Frameskip automático según el costo sostenido del núcleo
            // (promedio móvil): un pico suelto de un frame ya no provoca un
            // salto innecesario, pero un bajón continuo (muchos corredores)
            // sigue recuperando velocidad igual que antes.
            if (!skip) coreNsEma += (coreNs - coreNsEma) * 0.35;
            if (frameskipMode < 0 && !skip) {
                int max = maxAutoSkip();
                if (coreNsEma > targetNs * 2.2) skipCountdown = max;
                else if (coreNsEma > targetNs * 1.6) skipCountdown = Math.min(2, max);
                else if (coreNsEma > targetNs * 1.15) skipCountdown = Math.min(1, max);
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

            next += targetNs / speed;
            long sleep = next - System.nanoTime();
            if (sleep > 0) {
                // parkNanos afina mejor que sleep en esperas cortas y evita
                // pasarse del ritmo (menos tirones sin gastar CPU girando).
                java.util.concurrent.locks.LockSupport.parkNanos(sleep);
            } else if (sleep < -targetNs) {
                next = System.nanoTime(); // atrasado: no acumular deuda
                if (frameskipMode < 0 && skipCountdown == 0)
                    skipCountdown = 1; // recuperar velocidad saltando un frame
            }
        }
    }

    // Solo lo llama el hilo de emulación (dueño del remuestreador).
    private void flushAudioQueue() {
        pendingFrames = 0;
        pendingOutFrames = 0;
        resamplePos = 0;
        smoothedRatio = -1;
        presenceLpL = 0;
        presenceLpR = 0;
        if (audio != null) {
            try {
                audio.pause();
                audio.flush();
                audio.play();
                audioFramesWritten = Integer.toUnsignedLong(audio.getPlaybackHeadPosition());
            } catch (Exception ignored) {}
        }
    }

    private void maybeAutoSaveRam() {
        if (!coreAlive || savWriteBusy) return;
        byte[] ram;
        synchronized (emuLock) {
            if (!coreAlive) return;
            ram = Native.getSaveRam();
        }
        if (ram == null || ram.length == 0) return;
        if (!saveFile.exists()) {
            boolean blank = true;
            for (byte b : ram) if (b != (byte) 0xFF && b != 0) { blank = false; break; }
            if (blank) return; // el juego aún no guarda nada
        }
        int hash = java.util.Arrays.hashCode(ram);
        if (saveRamHashKnown && hash == lastSaveRamHash) return;
        lastSaveRamHash = hash;
        saveRamHashKnown = true;
        savWriteBusy = true;
        new Thread(() -> {
            try { writeSaveRamAtomic(ram); }
            finally { savWriteBusy = false; }
        }, "sav-autosave").start();
    }

    private void writeSaveRamAtomic(byte[] ram) {
        try {
            File tmp = new File(saveFile.getAbsolutePath() + ".tmp");
            try (FileOutputStream os = new FileOutputStream(tmp)) {
                os.write(ram);
                os.getFD().sync();
            }
            if (!tmp.renameTo(saveFile)) tmp.delete();
        } catch (Exception ignored) {}
    }

    // El núcleo entrega audio a 32768 Hz; antes se reproducía como 48000 Hz
    // (tono agudo y distorsión). Aquí se remuestrea bien a 48000 Hz, con
    // ajuste dinámico leve según la cola y escritura no bloqueante para que
    // el audio nunca frene la emulación.
    private void writeAudio(short[] in, int count, short[] out) {
        int inFrames = count / 2;
        if (inFrames <= 0) return;

        // Primero reintentar lo que AudioTrack no aceptó antes: perder un
        // trozo a mitad de bloque producía clics/distorsión leve.
        flushPendingOut();
        long queued = audioFramesWritten
                - Integer.toUnsignedLong(audio.getPlaybackHeadPosition());
        if (queued < 0) queued = 0; // contador de AudioTrack envuelto
        if (queued > 16000) {
            // Cola llena: descartar para no atrasar el sonido, y limpiar lo
            // pendiente para no reproducir un trozo viejo tras el hueco.
            pendingFrames = 0;
            resamplePos = 0;
            return;
        }

        if (pendingFrames + inFrames > pendingAudio.length / 2) {
            pendingFrames = 0;
            resamplePos = 0;
        }
        System.arraycopy(in, 0, pendingAudio, pendingFrames * 2, inFrames * 2);
        pendingFrames += inFrames;

        // Corrección continua y suavizada según la cola (meta ~100 ms).
        // Si la emulación baja a ~85% (muchos corredores), el núcleo entrega
        // menos audio por segundo real: estirar hasta ~18% mantiene el sonido
        // continuo en vez de quedarse sin datos y distorsionar con huecos.
        double base = (double) inputRate / OUTPUT_RATE;
        double target = 4800.0;
        // Corrección continua y proporcional a la cola, como en v1.3 (la
        // que sonaba bien en el teléfono): la zona muerta y el retorno
        // lento de v1.4 dejaban el tono estirado/apagado tras cada bajón.
        double factor = Math.max(0.84, Math.min(1.06, queued / target));
        double desired = base * factor;
        if (smoothedRatio < 0) smoothedRatio = desired;
        smoothedRatio += (desired - smoothedRatio) * 0.08;
        double ratio = smoothedRatio;

        int outFrames = 0;
        int maxOut = out.length / 2;
        while (outFrames < maxOut) {
            int i = (int) resamplePos;
            if (i + 2 >= pendingFrames) break;
            double frac = resamplePos - i;
            // Interpolación cúbica Catmull-Rom: menos aspereza que la lineal
            // al pasar 32768->48000 Hz, con costo despreciable a este ritmo.
            int im = Math.max(0, i - 1);
            double vol = audioVolume;
            double rawL = cubic(pendingAudio[im * 2], pendingAudio[i * 2],
                    pendingAudio[i * 2 + 2], pendingAudio[i * 2 + 4], frac);
            double rawR = cubic(pendingAudio[im * 2 + 1], pendingAudio[i * 2 + 1],
                    pendingAudio[i * 2 + 3], pendingAudio[i * 2 + 5], frac);
            // Presencia suave (+~2 dB en agudos, casi nada en graves): el
            // DS entrega 32 kHz y sin esto se oye apagado/tapado. Antes
            // además todo iba atenuado a 0.78 fijo, o sea volumen bajo.
            presenceLpL += 0.37 * (rawL - presenceLpL);
            presenceLpR += 0.37 * (rawR - presenceLpR);
            out[outFrames * 2] = limit((rawL + 0.35 * (rawL - presenceLpL)) * vol);
            out[outFrames * 2 + 1] = limit((rawR + 0.35 * (rawR - presenceLpR)) * vol);
            outFrames++;
            resamplePos += ratio;
        }

        int consumed = Math.min((int) resamplePos, pendingFrames);
        if (consumed > 1) consumed--; // guardar 1 frame previo para la cúbica
        if (consumed > 0) {
            int remain = pendingFrames - consumed;
            System.arraycopy(pendingAudio, consumed * 2, pendingAudio, 0, remain * 2);
            pendingFrames = remain;
            resamplePos -= consumed;
        }

        if (outFrames > 0) {
            int written = audio.write(out, 0, outFrames * 2, AudioTrack.WRITE_NON_BLOCKING);
            if (written < 0) written = 0;
            written &= ~1; // nunca partir un par estéreo
            audioFramesWritten += written / 2;
            int left = outFrames - written / 2;
            if (left > 0) {
                int keep = Math.min(left, pendingOut.length / 2 - pendingOutFrames);
                if (keep > 0) {
                    System.arraycopy(out, written, pendingOut, pendingOutFrames * 2, keep * 2);
                    pendingOutFrames += keep;
                }
            }
        }
    }

    private void flushPendingOut() {
        if (pendingOutFrames <= 0 || audio == null) return;
        int written = audio.write(pendingOut, 0, pendingOutFrames * 2,
                AudioTrack.WRITE_NON_BLOCKING);
        if (written <= 0) return;
        written &= ~1;
        audioFramesWritten += written / 2;
        int remain = pendingOutFrames - written / 2;
        if (remain > 0)
            System.arraycopy(pendingOut, written, pendingOut, 0, remain * 2);
        pendingOutFrames = Math.max(0, remain);
    }

    private static double cubic(double p0, double p1, double p2, double p3, double t) {
        double t2 = t * t, t3 = t2 * t;
        return 0.5 * ((2 * p1) + (-p0 + p2) * t
                + (2 * p0 - 5 * p1 + 4 * p2 - p3) * t2
                + (-p0 + 3 * p1 - 3 * p2 + p3) * t3);
    }

    private short limit(double v) {
        // Rodilla alta: solo suaviza picos casi a fondo de escala. La
        // anterior (24000) comprimía todo y dejaba el techo en ~74%.
        if (v > 30000) v = 30000 + (v - 30000) * 0.25;
        else if (v < -30000) v = -30000 + (v + 30000) * 0.25;
        if (v > 32767) v = 32767;
        else if (v < -32768) v = -32768;
        return (short) v;
    }

    private android.widget.TextView sectionLabel(String text) {
        android.widget.TextView t = new android.widget.TextView(this);
        t.setText(text);
        t.setTextColor(Color.rgb(255, 150, 40));
        t.setTextSize(13);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setPadding(dp(4), dp(14), dp(4), dp(4));
        return t;
    }

    private void styleSettingsButton(Button b) {
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(15);
        b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        b.setPadding(dp(14), dp(10), dp(14), dp(10));
        b.setMinHeight(dp(48));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.rgb(52, 36, 22));
        bg.setCornerRadius(dp(10));
        bg.setStroke(dp(1), Color.argb(140, 255, 150, 40));
        b.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(3), 0, dp(3));
        b.setLayoutParams(lp);
    }

    private void showSettings() {
        paused = true;
        settingsOpen = true;
        clearInputs();
        updateKeepScreenOn();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), dp(8));

        Button profileBtn = new Button(this);
        Button skipBtn = new Button(this);
        Button audioBtn = new Button(this);
        Button volumeBtn = new Button(this);
        Button smoothBtn = new Button(this);
        Button fpsBtn = new Button(this);
        Button resetBtn = new Button(this);
        Button exitBtn = new Button(this);
        Button saveStateBtn = new Button(this);
        Button loadStateBtn = new Button(this);
        Button autoStateBtn = new Button(this);
        Button speedBtn = new Button(this);
        Button layoutBtn = new Button(this);
        Button moveBtn = new Button(this);
        Button sizeBtn = new Button(this);
        Button alphaBtn = new Button(this);
        Button resetCtrlBtn = new Button(this);
        Button coverBtn = new Button(this);
        Button moveTopBtn = new Button(this);
        Button moveBottomBtn = new Button(this);
        Button topSizeBtn = new Button(this);
        Button bottomSizeBtn = new Button(this);
        Button resetScreenBtn = new Button(this);
        moveTopBtn.setText("🖥 Mover pantalla superior (arrastrar · pellizcar · ⚙ terminar)");
        moveBottomBtn.setText("🖥 Mover pantalla inferior (arrastrar · pellizcar · ⚙ terminar)");
        resetScreenBtn.setText("↩ Restablecer pantallas");
        saveStateBtn.setText("💾 Guardar estado…");
        loadStateBtn.setText("📂 Cargar estado…");
        moveBtn.setText("✋ Mover botones (arrastrar; ⚙ para terminar)");
        resetCtrlBtn.setText("↩ Restablecer controles");
        coverBtn.setText("🖼 Usar esta pantalla como portada");
        resetBtn.setText("Reiniciar juego");
        exitBtn.setText("Salir");
        for (Button b : new Button[]{profileBtn, skipBtn, audioBtn, volumeBtn, smoothBtn,
                fpsBtn, resetBtn, exitBtn, saveStateBtn, loadStateBtn,
                autoStateBtn, speedBtn, layoutBtn, moveBtn, sizeBtn, alphaBtn,
                resetCtrlBtn, coverBtn, moveTopBtn, moveBottomBtn, topSizeBtn,
                bottomSizeBtn, resetScreenBtn}) styleSettingsButton(b);

        Runnable refresh = () -> {
            profileBtn.setText("Perfil: " + new String[]{
                    "Rendimiento", "Equilibrado", "Calidad"}[profile]
                    + " (salto auto máx. " + maxAutoSkip() + ")");
            skipBtn.setText("Frameskip: " + (frameskipMode < 0
                    ? "Automático" : frameskipMode == 0 ? "Sin saltos" : String.valueOf(frameskipMode)));
            audioBtn.setText("Audio: " + (audioOn ? "Activado" : "Silencio"));
            volumeBtn.setText("🔊 Volumen: " + Math.round(audioVolume * 100) + "%");
            smoothBtn.setText("Pantalla: " + (smooth ? "Suave" : "Píxel nítido"));
            fpsBtn.setText("Contador FPS: " + (showFps ? "Visible" : "Oculto"));
            autoStateBtn.setText("Estado automático al salir/volver: " + (autoState ? "Sí" : "No"));
            speedBtn.setText("Velocidad: x" + speed);
            layoutBtn.setText("Pantallas: " + (layoutMode == 0 ? "Arriba / Abajo" : "Abajo / Arriba")
                    + " (aplica al reabrir)");
            sizeBtn.setText("Tamaño de botones: " + new String[]{"Chico", "Mediano", "Grande"}[ctrlScale]);
            alphaBtn.setText("Opacidad de botones: " + Math.round(ctrlAlpha * 100) + "%");
            topSizeBtn.setText("Tamaño pantalla superior: " + Math.round(screenScale[0] * 100) + "%");
            bottomSizeBtn.setText("Tamaño pantalla inferior: " + Math.round(screenScale[1] * 100) + "%");
        };
        refresh.run();

        profileBtn.setOnClickListener(v -> {
            profile = (profile + 1) % 3;
            prefs.edit().putInt(gamePrefix + "profile", profile).apply();
            refresh.run();
        });
        skipBtn.setOnClickListener(v -> {
            frameskipMode++;
            if (frameskipMode > 3) frameskipMode = -1;
            prefs.edit().putInt(gamePrefix + "frameskip", frameskipMode).apply();
            refresh.run();
        });
        audioBtn.setOnClickListener(v -> {
            audioOn = !audioOn;
            prefs.edit().putBoolean(gamePrefix + "audio", audioOn).apply();
            refresh.run();
        });
        volumeBtn.setOnClickListener(v -> {
            float[] vols = {0.7f, 0.85f, 1f, 1.15f, 1.3f};
            int next = 0;
            for (int i = 0; i < vols.length; i++)
                if (audioVolume >= vols[i] - 0.01f) next = (i + 1) % vols.length;
            audioVolume = vols[next];
            prefs.edit().putFloat(gamePrefix + "audio_volume", audioVolume).apply();
            refresh.run();
        });
        smoothBtn.setOnClickListener(v -> {
            smooth = !smooth;
            prefs.edit().putBoolean(gamePrefix + "smooth", smooth).apply();
            refresh.run();
            gameView.postInvalidate();
        });
        fpsBtn.setOnClickListener(v -> {
            showFps = !showFps;
            prefs.edit().putBoolean("show_fps", showFps).apply();
            refresh.run();
            gameView.postInvalidate();
        });

        saveStateBtn.setOnClickListener(v -> stateDialog(true));
        loadStateBtn.setOnClickListener(v -> stateDialog(false));
        autoStateBtn.setOnClickListener(v -> {
            autoState = !autoState;
            prefs.edit().putBoolean("autostate", autoState).apply(); refresh.run();
        });
        speedBtn.setOnClickListener(v -> { speed = speed == 1 ? 2 : 1; refresh.run(); });
        layoutBtn.setOnClickListener(v -> {
            layoutMode = layoutMode == 0 ? 1 : 0;
            prefs.edit().putInt(gamePrefix + "layout", layoutMode).apply(); refresh.run();
        });
        sizeBtn.setOnClickListener(v -> {
            ctrlScale = (ctrlScale + 1) % 3;
            prefs.edit().putInt("ctrl_scale", ctrlScale).apply();
            applyControlLayout(); refresh.run();
        });
        alphaBtn.setOnClickListener(v -> {
            ctrlAlpha = ctrlAlpha > 0.85f ? 0.7f : ctrlAlpha > 0.55f ? 0.45f : 1f;
            prefs.edit().putFloat("ctrl_alpha", ctrlAlpha).apply();
            applyControlLayout(); refresh.run();
        });
        resetCtrlBtn.setOnClickListener(v -> {
            SharedPreferences.Editor e = prefs.edit();
            for (String k : prefs.getAll().keySet())
                if (k.startsWith("ctrl_port_") || k.startsWith("ctrl_land_")) e.remove(k);
            e.apply(); applyControlLayout(); toast("Controles restablecidos");
        });
        coverBtn.setOnClickListener(v -> captureCover());
        java.util.function.IntConsumer cycleSize = idx -> {
            float[] sizes = {0.55f, 0.7f, 0.85f, 1f, 1.15f, 1.3f, 1.5f, 1.75f};
            int next = 0;
            for (int i = 0; i < sizes.length; i++)
                if (screenScale[idx] >= sizes[i] - 0.01f) next = (i + 1) % sizes.length;
            screenScale[idx] = sizes[next];
            saveScreenLayout(); refresh.run(); gameView.postInvalidate();
        };
        topSizeBtn.setOnClickListener(v -> cycleSize.accept(0));
        bottomSizeBtn.setOnClickListener(v -> cycleSize.accept(1));
        resetScreenBtn.setOnClickListener(v -> {
            for (int i = 0; i < 2; i++) {
                screenOffX[i] = 0f; screenOffY[i] = 0f; screenScale[i] = 1f;
            }
            saveScreenLayout(); refresh.run(); gameView.postInvalidate();
            toast("Pantallas restablecidas");
        });
        box.addView(sectionLabel("PARTIDA"));
        box.addView(saveStateBtn);
        box.addView(loadStateBtn);
        box.addView(autoStateBtn);
        box.addView(speedBtn);
        box.addView(sectionLabel("PANTALLAS"));
        box.addView(layoutBtn);
        box.addView(moveTopBtn);
        box.addView(moveBottomBtn);
        box.addView(topSizeBtn);
        box.addView(bottomSizeBtn);
        box.addView(resetScreenBtn);
        box.addView(sectionLabel("CONTROLES"));
        box.addView(moveBtn);
        box.addView(sizeBtn);
        box.addView(alphaBtn);
        box.addView(resetCtrlBtn);
        box.addView(sectionLabel("RENDIMIENTO Y ASPECTO"));
        box.addView(profileBtn);
        box.addView(skipBtn);
        box.addView(audioBtn);
        box.addView(volumeBtn);
        box.addView(smoothBtn);
        box.addView(fpsBtn);
        box.addView(coverBtn);
        box.addView(sectionLabel("JUEGO"));
        box.addView(resetBtn);
        box.addView(exitBtn);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Orange DS — ajustes")
                .setView(scroll)
                .setPositiveButton("Seguir jugando", null)
                .create();
        moveBtn.setOnClickListener(v -> {
            editMode = true;
            clearInputs();
            dialog.dismiss();
            toast("Arrastra los botones a tu gusto y toca ⚙ para terminar");
        });
        java.util.function.IntConsumer startScreenEdit = idx -> {
            editScreen = idx;
            screenEditMode = true;
            clearInputs();
            dialog.dismiss();
            gameView.postInvalidate();
            toast("Mueves la pantalla " + (idx == 0 ? "superior" : "inferior")
                    + ": arrastra, pellizca el tamaño, toca la otra para cambiarla y ⚙ para terminar");
        };
        moveTopBtn.setOnClickListener(v -> startScreenEdit.accept(0));
        moveBottomBtn.setOnClickListener(v -> startScreenEdit.accept(1));
        resetBtn.setOnClickListener(v -> {
            synchronized (emuLock) { if (coreAlive) Native.reset(); }
            clearInputs();
            audioFlushRequested = true;
            refreshFrameOnce();
            dialog.dismiss();
        });
        exitBtn.setOnClickListener(v -> {
            dialog.dismiss();
            finish();
        });
        dialog.setOnDismissListener(d -> {
            settingsOpen = false;
            paused = editMode || screenEditMode;
            clearInputs();
            updateKeepScreenOn();
            hideSystemBars();
        });
        dialog.show();
    }

    private void stateDialog(boolean saving) {
        String[] items = new String[3];
        for (int i = 1; i <= 3; i++) {
            File f = stateFile(".state" + i);
            items[i - 1] = "Estado " + i + (f.exists()
                    ? " (" + formatSize(f.length()) + ")" : " (vacío)");
        }
        new AlertDialog.Builder(this)
                .setTitle(saving ? "💾 Guardar estado" : "📂 Cargar estado")
                .setItems(items, (d, which) -> {
                    int slot = which + 1;
                    if (saving) saveState(".state" + slot, "Estado " + slot);
                    else {
                        File f = stateFile(".state" + slot);
                        if (!f.exists()) toast("Ese estado está vacío");
                        else if (loadStateFile(f)) {
                            clearInputs();
                            audioFlushRequested = true;
                            refreshFrameOnce();
                            toast("Estado " + slot + " cargado");
                        } else toast("No se pudo cargar el estado (vacío, dañado o de otro juego)");
                    }
                })
                .show();
    }

    private void captureCover() {
        new Thread(() -> {
            String msg;
            try {
                Bitmap copy;
                synchronized (bitmapLock) {
                    copy = bitmaps[frontBitmap].copy(Bitmap.Config.ARGB_8888, false);
                }
                if (copy == null) throw new Exception("sin imagen");
                File dir = new File(getFilesDir(), "covers"); dir.mkdirs();
                File out = new File(dir, romName.replaceAll("(?i)\\.nds$", "") + ".png");
                File tmp = new File(out.getAbsolutePath() + ".tmp");
                try (FileOutputStream os = new FileOutputStream(tmp)) {
                    if (!copy.compress(Bitmap.CompressFormat.PNG, 100, os))
                        throw new Exception("compress");
                }
                copy.recycle();
                if (!tmp.renameTo(out)) { tmp.delete(); throw new Exception("rename"); }
                msg = "Portada guardada desde el juego";
            } catch (Exception e) { msg = "No se pudo guardar la portada"; }
            final String m = msg;
            runOnUiThread(() -> toast(m));
        }, "cover").start();
    }

    private void saveRam() {
        // Bajo emuLock: antes podía leer la SRAM mientras el núcleo corría
        // un frame y escribir una .sav a medias. Escritura atómica además:
        // un corte a mitad ya no corrompe la partida anterior.
        byte[] ram = null;
        synchronized (emuLock) {
            if (coreAlive) {
                try { ram = Native.getSaveRam(); } catch (Exception ignored) {}
            }
        }
        if (ram != null && ram.length > 0) {
            lastSaveRamHash = java.util.Arrays.hashCode(ram);
            saveRamHashKnown = true;
            writeSaveRamAtomic(ram);
        }
    }

    @Override protected void onPause() {
        super.onPause();
        paused = true;
        clearInputs();
        updateKeepScreenOn();
        saveRam();
        // Sin toast: el aviso tapaba los controles al volver.
        if (autoState && running && coreAlive) saveState(".autostate", null);
    }

    @Override protected void onResume() {
        super.onResume();
        // Si el diálogo de ajustes sigue abierto, el juego sigue en pausa
        // detrás de él (antes volvía a correr sin verse).
        paused = editMode || screenEditMode || settingsOpen;
        updateKeepScreenOn();
        hideSystemBars();
    }

    @Override protected void onDestroy() {
        running = false;
        paused = false;
        if (emuThread != null) {
            emuThread.interrupt();
            try { emuThread.join(3000); } catch (InterruptedException ignored) {}
        }
        // Esperar a que termine de guardar el estado ANTES de descargar el
        // núcleo: serialize() concurrente con unload/deinit corrompía el
        // .autostate y al volver salía pantalla blanca/letras raras.
        Thread save = lastSaveThread;
        if (save != null) {
            try { save.join(5000); } catch (InterruptedException ignored) {}
        }
        synchronized (emuLock) {
            saveRam();
            if ((emuThread == null || !emuThread.isAlive())
                    && (save == null || !save.isAlive())) {
                coreAlive = false;
                Native.unload();
            }
        }
        if (audio != null && (emuThread == null || !emuThread.isAlive())) {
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
        private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Rect srcTop = new Rect(), srcBottom = new Rect();
        private int touchPointer = -1;
        private float lastEditX, lastEditY, lastPinchDist;
        private boolean editAnchorReset = false;

        GameView(Context context) {
            super(context);
            setContentDescription("Pantallas del juego; la inferior es táctil (stylus)");
            setBackgroundColor(Color.rgb(16, 10, 6));
            hudPaint.setColor(Color.rgb(140, 255, 140));
            hudPaint.setTextSize(dp(13));
            hudPaint.setFakeBoldText(true);
            hudBg.setColor(Color.argb(170, 0, 0, 0));
            linePaint.setColor(Color.argb(160, 255, 150, 40));
            linePaint.setStrokeWidth(Math.max(1, dp(1)));
            borderPaint.setStyle(Paint.Style.STROKE);
        }

        // Rectángulo de una pantalla (0 superior, 1 inferior) con su propia
        // posición y tamaño. La base es el acomodo conjunto de siempre:
        // superior arriba e inferior justo debajo; cada una se desplaza y
        // escala por separado desde ahí.
        private Rect panelRect(int idx, int cw, int ch, int w, int h) {
            int reservedBottom = cw > ch ? dp(40) : dp(150);
            int topReserve = dp(52);
            int availH = Math.max(1, ch - reservedBottom - topReserve);
            float scale = Math.min(cw / (float) w, availH / (float) h);
            int baseDw = Math.max(1, (int) (w * scale));
            int baseDh = Math.max(1, (int) (h * scale));
            int baseDx = (cw - baseDw) / 2;
            int baseDy = topReserve + Math.max(0, (availH - baseDh) / 2);
            int dw = Math.max(1, (int) (w * scale * screenScale[idx]));
            int dh = Math.max(1, (int) ((h / 2f) * scale * screenScale[idx]));
            // Al escalar, la pantalla crece desde su centro para que el
            // pellizco no la desplace de golpe.
            int cx = baseDx + baseDw / 2 + Math.round(screenOffX[idx]);
            int cy = baseDy + (idx == 0 ? baseDh / 4 : baseDh * 3 / 4)
                    + Math.round(screenOffY[idx]);
            int dx = cx - dw / 2;
            int dy = cy - dh / 2;
            // Que siempre quede una parte visible para poder agarrarla.
            dx = Math.max(-dw + dp(48), Math.min(cw - dp(48), dx));
            dy = Math.max(-dh + dp(48), Math.min(ch - dp(48), dy));
            return new Rect(dx, dy, dx + dw, dy + dh);
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int cw = getWidth(), ch = getHeight();
            canvas.drawColor(Color.rgb(16, 10, 6));
            int w = frameW, h = frameH;
            Rect top = panelRect(0, cw, ch, w, h);
            Rect bottom = panelRect(1, cw, ch, w, h);
            screenRectTop = top;
            screenRectBottom = bottom;

            paint.setFilterBitmap(smooth);
            paint.setAntiAlias(smooth);
            synchronized (bitmapLock) {
                Bitmap bmp = bitmaps[frontBitmap];
                // En edición, la pantalla elegida se dibuja encima si se solapan.
                int first = screenEditMode ? 1 - editScreen : 0;
                for (int n = 0; n < 2; n++) {
                    int idx = n == 0 ? first : 1 - first;
                    Rect dst = idx == 0 ? top : bottom;
                    Rect src = idx == 0 ? srcTop : srcBottom;
                    if (idx == 0) src.set(0, 0, w, h / 2);
                    else src.set(0, h / 2, w, h);
                    canvas.drawBitmap(bmp, src, dst, paint);
                }
            }

            if (screenEditMode) {
                for (int idx = 0; idx < 2; idx++) {
                    Rect r = idx == 0 ? top : bottom;
                    boolean sel = idx == editScreen;
                    borderPaint.setStrokeWidth(dp(sel ? 3 : 1));
                    borderPaint.setColor(sel ? Color.rgb(255, 150, 40)
                            : Color.argb(140, 255, 150, 40));
                    canvas.drawRect(r, borderPaint);
                    String label = (idx == 0 ? "Superior " : "Inferior ")
                            + Math.round(screenScale[idx] * 100) + "%";
                    float lw = hudPaint.measureText(label);
                    RectF lb = new RectF(r.left, r.top, r.left + lw + dp(16),
                            r.top + dp(28));
                    canvas.drawRoundRect(lb, dp(8), dp(8), hudBg);
                    canvas.drawText(label, r.left + dp(8), r.top + dp(20), hudPaint);
                }
                String hint = "Arrastra · pellizca · toca la otra · ⚙ terminar";
                hudPaint.setTextSize(dp(13));
                float hw = hudPaint.measureText(hint);
                float maxHw = Math.max(dp(80), cw - dp(32));
                if (hw > maxHw) {
                    hudPaint.setTextSize(dp(13) * maxHw / hw);
                    hw = hudPaint.measureText(hint);
                }
                float hx = Math.max(dp(8), (cw - hw) / 2);
                RectF hb = new RectF(hx - dp(8), dp(54), hx + hw + dp(8), dp(54) + dp(28));
                canvas.drawRoundRect(hb, dp(8), dp(8), hudBg);
                canvas.drawText(hint, hx, dp(54) + dp(20), hudPaint);
                hudPaint.setTextSize(dp(13));
            }
            if (showFps && !screenEditMode) {
                String text = hudText;
                float baseSize = dp(13);
                hudPaint.setTextSize(baseSize);
                float tw = hudPaint.measureText(text);
                float maxTw = Math.max(dp(80), cw - dp(40));
                if (tw > maxTw) {
                    hudPaint.setTextSize(baseSize * maxTw / tw);
                    tw = hudPaint.measureText(text);
                }
                RectF bg = new RectF(dp(8), dp(54), dp(8) + tw + dp(16), dp(54) + dp(28));
                canvas.drawRoundRect(bg, dp(8), dp(8), hudBg);
                canvas.drawText(text, dp(16), dp(54) + dp(20), hudPaint);
                hudPaint.setTextSize(baseSize);
            }
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (screenEditMode) return screenEditTouch(e);
            // La pantalla táctil de la DS es la mitad inferior del frame
            // (o la superior si el acomodo está invertido): su rectángulo
            // propio manda, esté donde esté y mida lo que mida.
            Rect r = layoutMode == 0 ? screenRectBottom : screenRectTop;
            if (r.width() == 0 || r.height() == 0) return true;
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
                int idx = e.getActionIndex();
                if (r.contains((int) e.getX(idx), (int) e.getY(idx)))
                    touchPointer = e.getPointerId(idx);
            }
            if (touchPointer < 0) return true;
            int idx = e.findPointerIndex(touchPointer);
            if (idx < 0) {
                Native.setTouch(false, 0, 0);
                touchPointer = -1;
                return true;
            }
            boolean liftingTouch = action == MotionEvent.ACTION_UP
                    || action == MotionEvent.ACTION_CANCEL
                    || (action == MotionEvent.ACTION_POINTER_UP
                        && e.getPointerId(e.getActionIndex()) == touchPointer);
            boolean pressed = !liftingTouch;
            if (!pressed && action == MotionEvent.ACTION_POINTER_UP
                    && e.getPointerCount() > 1) {
                // Otro dedo sigue sobre la pantalla táctil: se le pasa el
                // control en vez de soltar el stylus de golpe.
                for (int i = 0; i < e.getPointerCount(); i++) {
                    if (i == e.getActionIndex()) continue;
                    if (r.contains((int) e.getX(i), (int) e.getY(i))) {
                        touchPointer = e.getPointerId(i);
                        idx = i;
                        pressed = true;
                        break;
                    }
                }
            }
            float fx = (e.getX(idx) - r.left) / (float) r.width();
            float fyPanel = (e.getY(idx) - r.top) / (float) r.height();
            // Deslizar un poco fuera del borde sujeta el stylus en el borde
            // (dibujar/escribir) en vez de soltarlo; se suelta al levantar.
            fx = Math.max(0f, Math.min(1f, fx));
            fyPanel = Math.max(0f, Math.min(1f, fyPanel));
            // Coordenadas libretro sobre todo el frame (256x384).
            float fy = layoutMode == 0 ? 0.5f + fyPanel / 2f : fyPanel / 2f;
            int px = clamp((int) (fx * 65534 - 32767));
            int py = clamp((int) (fy * 65534 - 32767));
            Native.setTouch(pressed, px, py);
            if (!pressed) touchPointer = -1;
            return true;
        }

        private int panelAt(float x, float y) {
            // Si se solapan, gana la que está dibujada encima (la elegida);
            // si el toque cae fuera, se queda la elegida.
            Rect sel = editScreen == 0 ? screenRectTop : screenRectBottom;
            Rect other = editScreen == 0 ? screenRectBottom : screenRectTop;
            if (sel.contains((int) x, (int) y)) return editScreen;
            if (other.contains((int) x, (int) y)) return 1 - editScreen;
            return editScreen;
        }

        private boolean screenEditTouch(MotionEvent e) {
            int action = e.getActionMasked();
            if (e.getPointerCount() >= 2) {
                float mx = (e.getX(0) + e.getX(1)) / 2f;
                float my = (e.getY(0) + e.getY(1)) / 2f;
                if (action == MotionEvent.ACTION_POINTER_DOWN) editScreen = panelAt(mx, my);
                float dist = (float) Math.hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1));
                if (action == MotionEvent.ACTION_POINTER_DOWN || lastPinchDist <= 0) {
                    lastPinchDist = dist;
                } else if (action == MotionEvent.ACTION_MOVE && dist > 0) {
                    screenScale[editScreen] = Math.max(0.4f, Math.min(1.8f,
                            screenScale[editScreen] * dist / lastPinchDist));
                    lastPinchDist = dist;
                    // La pantalla también sigue el centro del pellizco.
                    screenOffX[editScreen] += mx - lastEditX;
                    screenOffY[editScreen] += my - lastEditY;
                    postInvalidate();
                }
                lastEditX = mx;
                lastEditY = my;
                if (action == MotionEvent.ACTION_POINTER_UP) {
                    lastPinchDist = 0;
                    // El dedo que queda no debe hacer saltar la pantalla:
                    // su próximo movimiento solo reancla la referencia.
                    editAnchorReset = true;
                    saveScreenLayout();
                }
                return true;
            }
            lastPinchDist = 0;
            if (action == MotionEvent.ACTION_DOWN) {
                editScreen = panelAt(e.getX(), e.getY());
                lastEditX = e.getX(); lastEditY = e.getY();
                editAnchorReset = false;
                postInvalidate();
            } else if (action == MotionEvent.ACTION_MOVE) {
                if (editAnchorReset) {
                    editAnchorReset = false;
                } else {
                    screenOffX[editScreen] += e.getX() - lastEditX;
                    screenOffY[editScreen] += e.getY() - lastEditY;
                }
                lastEditX = e.getX(); lastEditY = e.getY();
                postInvalidate();
            } else if (action == MotionEvent.ACTION_UP
                    || action == MotionEvent.ACTION_CANCEL) {
                editAnchorReset = false;
                saveScreenLayout();
            }
            return true;
        }

        private int clamp(int v) { return Math.max(-32767, Math.min(32767, v)); }
    }
}
