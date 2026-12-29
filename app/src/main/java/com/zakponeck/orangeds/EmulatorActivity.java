package com.zakponeck.orangeds;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Presentation;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.PowerManager;
import android.util.Log;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.MediaStore;
import android.text.InputType;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Display;
import android.hardware.display.DisplayManager;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

// Orange DS v2.12: pulido (tema propio, área táctil mínima 48 dp aunque achiques el control, pantallas/HUD respetan notch e insets, textos de ajustes completos, menos asignaciones por frame en Canvas/GL y HUD solo si se ve); sobre v2.11: voz real PCM al núcleo (parche ORANGE_DS_MIC_PCM), presentación OpenGL ES 3.0 opcional con filtros en shader (no renderer interno: ese pide GL core 3.1/GLSL 140 de escritorio), RetroAchievements local en juego evaluando MemAddr sobre MainRAM, diagnóstico STUN/NAT para online e intento guardado de estados DSi con respaldo; sobre v2.10: compatibilidad/optimización real (ABI efectiva y página 16 KB en DeviceCompat, .so 64 bits alineadas a 16 KB, perfil Auto adaptativo por gama, Commons Compress 1.27.1/IO 2.22.0, créditos en Ajustes); sobre v2.9: pulido biblioteca/controles/pantallas (48 dp, insets con cutout, texto, rotación, HUD/audio/batería); sobre v2.8 editor de controles sin recortes (arrastrar a cualquier punto, pellizco/grupo/botón, opacidad y perfiles por orientación); sobre v2.7 universal; sobre v2.5: rendimiento/audio C75 (frameskip adaptativo anticipado, audio lineal con ajuste fino, menos copias); sobre v2.4: multijugador con código de sala/contraseña, relay del anfitrión e invitado por IP/VPN; sobre v2.3: sonido con foco/ruta y pantallas hasta llenar; sobre v2.2: MP4, TV externa, guardia calor/batería, notas; sobre v2.1: pulido de controles/ajustes/estados sobre v2.0; runtime completo sobre melonDS libretro en renderer
// software 1x (sin OpenGL ni resolución interna; el filtrado es de
// pantalla). Perfiles, layouts, DSi con precheck, GBA slot 2, WiFi local,
// velocidad 0.5-8x, rebobinar, 10 estados con miniatura, captura PNG y
// GIF, vibración, turbo, macro, mando remapeable + analógicos, micrófono
// real por soplido, lupa stylus, filtros LCD/CRT, trucos AR cada frame,
// playtime y batería en HUD. Prefs por juego: game_<romName>_*.
public class EmulatorActivity extends Activity {
    // IDs libretro joypad
    static final int B = 0, Y = 1, SELECT = 2, START = 3, UP = 4, DOWN = 5, LEFT = 6, RIGHT = 7,
            A = 8, X = 9, L = 10, R = 11, MIC = 12, SWAP = 13, LID = 14, TOUCHBTN = 15;

    private static final int OUTPUT_RATE = 48000;
    private static final int REQ_MIC = 41;
    private static final int REQ_DSI_CAM = 42;
    private static final int REQ_TEXTURE = 43;
    private static final int REQ_CAM_LIVE = 44;
    private DsiLiveCamera dsiLiveCamera; // v2.16 cámara DSi en vivo
    private static final String[] PROFILE_NAMES =
            {"Rendimiento", "Equilibrado", "Calidad", "Batería", "Auto"};
    private static final String[] SCREEN_MODE_NAMES = {
            "Doble movable", "Libro (izq/der)", "Solo superior",
            "Solo inferior", "Híbrido superior", "Híbrido inferior"};
    private static final String[] FILTER_NAMES = {"Píxel nítido", "Suave", "LCD", "CRT", "Nitidez HD", "HD Suave+", "HD Bordes (GPU)"};
    private static final String[] LANGUAGE_NAMES =
            {"Japonés", "Inglés", "Francés", "Alemán", "Italiano", "Español"};
    private static final String[] LANGUAGE_CORE =
            {"Japanese", "English", "French", "German", "Italian", "Spanish"};
    private static final double[] SPEEDS = {0.5, 1, 2, 4, 8};

    private GameView gameView;
    private GlPresentationView glView;
    private volatile boolean glEnabled;   // presentación OpenGL ES 3.0
    private boolean glFailNotified;
    private volatile boolean running = false;
    private volatile boolean paused = false;
    private Thread emuThread;
    private volatile AudioTrack audio;
    private final Object audioLock = new Object();
    private volatile boolean audioDucked = false;
    private volatile long audioSamplesLastCheck = 0;
    private AudioManager audioManager;
    private AudioFocusRequest audioFocusRequest;
    private volatile boolean audioFocusHeld = false;
    private volatile boolean audioBroken = false;
    // v2.22 diagnóstico/recuperación audio: si la pista no avanza o el
    // núcleo entrega silencio, se ve en Ajustes/HUD y se recrea sola
    // con otra configuración en vez de quedarse muda.
    private volatile int outputRate = OUTPUT_RATE;
    private volatile int audioConfigIdx = 0;
    private volatile String audioConfigLabel = "";
    private volatile long audioSamplesIn = 0;
    private volatile int audioPeak = 0;
    private volatile long audioHeadLast = -1;
    private volatile int audioStuckChecks = 0;
    private volatile boolean audioRecoveredToast = false;
    private String romPath;
    // v2.27: temporal en caché del juego referenciado (se borra al salir).
    private File tempRomFile;
    private File saveFile;
    private SharedPreferences prefs;
    private UiTheme theme = UiTheme.of(0);
    // Insets seguros (barras + cutout) para pantallas y HUD: en
    // horizontal el notch quedaba encima de una pantalla.
    private volatile int safeLeft, safeTop, safeRight, safeBottom;

    // Bitmaps con sitio para el frame híbrido (772x384) y margen.
    private final Bitmap[] bitmaps = {
            Bitmap.createBitmap(1024, 512, Bitmap.Config.ARGB_8888),
            Bitmap.createBitmap(1024, 512, Bitmap.Config.ARGB_8888)
    };
    private final Object bitmapLock = new Object();
    private int frontBitmap = 0;
    private volatile int frameW = 256;
    private volatile int frameH = 384;
    private volatile Rect screenRectTop = new Rect();
    private volatile Rect screenRectBottom = new Rect();
    private volatile Rect wholeRect = new Rect();
    private volatile String hudText = "FPS: --";
    private volatile int currentSkip = 0;

    // Ajustes por juego (contrato game_<romName>_)
    private volatile int profile;        // 0 Rend,1 Eq,2 Calidad,3 Batería,4 Auto
    private volatile int frameskipMode;  // -1 automático, 0 sin saltos, 1..3 fijo
    private volatile int screenMode;     // 0 doble movable,1 libro,2 top,3 bottom,4 hybTop,5 hybBottom
    private volatile int layoutMode = 0; // legacy: 0 arriba/abajo, 1 abajo/arriba (modo 0)
    private volatile boolean audioOn;
    private volatile float audioVolume = 1f;
    private volatile int filter;         // 0 píxel,1 suave,2 LCD,3 CRT
    private volatile boolean showFps;
    private volatile boolean batteryHud;
    private volatile int batteryPct = -1;
    private String gamePrefix = "";
    private String romName = "";
    private volatile double speedFactor = 1;
    private volatile boolean autoState = true;
    // v2.23 arranque seguro: marcador persistente antes de cargar el
    // autostate. Si el proceso muere al ejecutarlo, el siguiente arranque
    // lo pone en cuarentena y entra limpio con el .sav, sin bucle de cierre.
    private volatile boolean autoStateMarkerPending = false;
    private volatile int autoStateSafeFrames = 0;
    private volatile boolean editMode = false;
    private volatile boolean screenEditMode = false;
    private volatile boolean settingsOpen = false;
    // v2.31: guarda anti doble-toque (reiniciar, estados, ocultar).
    private final TapGate tapGate = new TapGate();
    private boolean gate(String key, long windowMs) {
        return tapGate.tryAcquire(key,
                android.os.SystemClock.elapsedRealtime(), windowMs);
    }
    private volatile boolean audioFlushRequested = false;
    private volatile boolean jitOn;
    private volatile int jitBlock;
    private volatile boolean threadedOn;
    private volatile int consoleMode;    // 0 DS, 1 DSi (pedido)
    private volatile int effectiveConsole; // tras precheck DSi
    private volatile boolean dsiSd;
    private volatile boolean bootDirect;
    private volatile boolean fwSettings;
    private volatile int language;       // índice 0..5, defecto 5 español
    private volatile int micType;        // 0 Blow, 1 White
    private volatile boolean randomMac;
    private volatile boolean wifiLocal;
    private volatile boolean vibrationOn;
    private volatile boolean turboA;
    private volatile boolean turboB;
    private volatile boolean stylusZoom;
    private volatile boolean rewindOn;
    private volatile boolean micReal;
    private volatile boolean micVoice;    // v2.11: voz PCM real (no solo soplido)
    private volatile boolean gamepadSwap;
    private volatile int presentationScale = 1;
    // v2.30: resolución de presentación (PresentationMode): 0 Original,
    // 1 480p, 2 720p, 3 1080p suave. Solo reescala el cuadro 1x ya
    // dibujado; no es resolución interna.
    private volatile int presentationMode = PresentationMode.DEFAULT;
    private volatile boolean thermalGuard = true;
    private volatile int tvMode = 0;
    private volatile int batteryTempTenths = -1;
    private volatile boolean batteryCharging = false;
    private volatile int thermalStatus = -1;
    private volatile boolean thermalLimited = false;
    private volatile long lastThermalCheckMs = 0;
    private TvPresentation tvPresentation;
    private volatile long lastTvFrameMs = 0;
    private String cheatsPref = "";
    private String gbaPath = "";
    private String gbaName = "";
    private String macroPref = "";
    private volatile boolean swappedScreens = false;
    private volatile long playtimeSec = 0;

    private int lastSaveRamHash = 0;
    private boolean saveRamHashKnown = false;
    private volatile boolean savWriteBusy = false;
    private volatile boolean coreAlive = false;
    private volatile Thread lastSaveThread = null;
    private final float[] screenOffX = {0f, 0f};
    private final float[] screenOffY = {0f, 0f};
    private final float[] screenScale = {1f, 1f};
    private volatile int editScreen = 0;
    private final Object emuLock = new Object();
    private final java.util.Map<String, View> clusters = new java.util.LinkedHashMap<>();
    private final java.util.List<Button> controlButtons = new java.util.ArrayList<>();
    private final java.util.Map<String, Button> editableButtons = new java.util.LinkedHashMap<>();
    private final java.util.Map<String, String> buttonCluster = new java.util.HashMap<>();
    private final java.util.Map<String, String> controlLabels = new java.util.HashMap<>();
    private FrameLayout rootView;
    private ControlRoot controlRoot;
    private LinearLayout topBar;
    private LinearLayout controlsBar;
    private LinearLayout editorBar;
    private android.widget.HorizontalScrollView editorScroll;
    private TextView editorLabel;
    private Button editorModeBtn;
    private Button editorProfileBtn;
    private Button editorHideBtn;
    private int ctrlScale = 1; // migración v<=2.7: 0 chico, 1 mediano, 2 grande
    private float ctrlAlpha = 1f;
    private int ctrlProfile = 1;
    // v2.28: estilo/color/forma de controles y palanca analógica.
    private int ctrlStyle = 0; // 0 Orange, 1 DS original, 2 GBA, 3 Neón, 4 Cristal
    private int ctrlColor = 0; // 0 automático del estilo
    private int ctrlShape = 0; // 0 automática, 1 redonda, 2 redondeada, 3 cuadrada, 4 píldora
    private int analogMode = 0; // 0 apagada, 1 reemplaza cruceta, 2 extra
    private FrameLayout analogView;
    private View analogBase;
    private TextView analogKnob;
    private LinearLayout dpadClusterView;
    private int analogPointer = -1;
    private final java.util.List<Button> allControlButtons = new java.util.ArrayList<>();
    private final java.util.Map<Button, String> controlButtonLabels =
            new java.util.IdentityHashMap<>();
    private boolean editIndividual = false;
    private String selectedControl = "dpad";

    private int inputRate = 32768;
    private double coreFps = 59.826;
    private volatile double fpsRatio = 1;

    // Entrada por fuentes: táctil, mando, ejes y macro se combinan (OR).
    private final boolean[] heldTouch = new boolean[16];
    private final boolean[] heldPad = new boolean[16];
    private final boolean[] heldAxis = new boolean[16];
    private final boolean[] heldMacro = new boolean[16];
    private final boolean[] heldStick = new boolean[16];
    private final boolean[] effectiveBtn = new boolean[16];
    // v2.24: dedos por botón táctil; soltar uno de dos no suelta el botón.
    private final int[] touchCount = new int[16];
    private volatile boolean micNoise = false; // soplido real detectado
    private volatile boolean turboPhase = true;
    private volatile float analogRx = 0, analogRy = 0;
    private volatile float stylusFx = 0.5f, stylusFy = 0.5f; // sobre pantalla táctil
    private volatile boolean padStylusVisible = false;
    private long lastVibrateMs = 0;

    // Rebobinar: estado comprimido cada 2 s de juego, hasta 30 s / 64 MB.
    private static class RewindEntry {
        long timeMs; byte[] compressed; int rawLen;
    }
    private final ArrayDeque<RewindEntry> rewindBuf = new ArrayDeque<>();
    private long rewindBytes = 0;
    private volatile long lastRewindCaptureMs = 0;
    private final java.util.concurrent.atomic.AtomicBoolean rewindCompressBusy =
            new java.util.concurrent.atomic.AtomicBoolean(false);
    private android.hardware.input.InputManager inputManager;
    private final android.hardware.input.InputManager.InputDeviceListener padListener =
            new android.hardware.input.InputManager.InputDeviceListener() {
                public void onInputDeviceAdded(int id) {}
                public void onInputDeviceChanged(int id) {}
                public void onInputDeviceRemoved(int id) {
                    // Mando desconectado con botón/eje apretado: soltar todo
                    // (antes heldPad/heldAxis quedaban pegados).
                    clearInputs();
                }
            };
    private volatile boolean rewindUsable = true;
    private volatile boolean rewindSizeChecked = false;
    private volatile boolean dsiFallback = false;
    private volatile boolean padTouching = false;

    // Trucos activos ya validados (se reaplican cada frame).
    private volatile List<String> activeCheats = new ArrayList<>();

    // Macro
    private volatile boolean macroRunning = false;
    private volatile boolean macroCancel = false;
    private volatile boolean macroRecording = false;
    private final StringBuilder macroRecordBuf = new StringBuilder();
    private long macroRecordLastMs = 0;
    private String macroRecordHeld = "";

    // Micrófono real
    private volatile boolean micThreadRun = false;
    private volatile int micGeneration = 0;
    private Thread micThread;
    private volatile AudioRecord micRecord;

    // RetroAchievements local en juego (v2.11)
    private volatile boolean raEnabled;
    private volatile List<RetroLocal.Achievement> raList = new ArrayList<>();
    private volatile boolean raThreadRun = false;
    private Thread raThread;

    // WiFi local / sala multijugador
    private WifiManager.MulticastLock multicastLock;
    private MultiplayerRoom multiplayerRoom;

    // GIF 5 s
    private volatile boolean gifRecording = false;
    private final List<Bitmap> gifFrames = new ArrayList<>();
    private volatile long gifStartMs = 0;
    private volatile long lastGifCaptureMs = 0;
    private volatile boolean mp4Recording = false;
    private final List<Bitmap> mp4Frames = new ArrayList<>();
    private volatile long mp4StartMs = 0;
    private volatile long lastMp4CaptureMs = 0;

    // Remapeo de mando
    private String remapCaptureAction = null;
    private AlertDialog remapDialog;

    // Remuestreador de audio 32768 -> 48000 con estado entre bloques
    private final short[] pendingAudio = new short[32768];
    private int pendingFrames = 0;
    private double resamplePos = 0;
    private long audioFramesWritten = 0;
    private double smoothedRatio = -1;
    private final short[] pendingOut = new short[32768];
    private int pendingOutFrames = 0;
    private double presenceLpL = 0, presenceLpR = 0;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("orange_ds", MODE_PRIVATE);
        theme = UiTheme.load(prefs);
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        String romExtra = getIntent() != null ? getIntent().getStringExtra("rom") : null;
        if (romExtra == null || romExtra.isEmpty()) { finish(); return; }
        romName = new File(romExtra).getName();
        gamePrefix = "game_" + romName + "_";
        loadPrefs();
        multiplayerRoom = new MultiplayerRoom(romName);
        try {
            MultiplayerRoom.appVersion = getPackageManager()
                    .getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignored) {}
        loadScreenLayout();
        for (Bitmap b : bitmaps) { b.setHasAlpha(false); b.eraseColor(theme.gameBg); }

        romPath = romExtra;
        File rom = new File(romPath);
        File saves = new File(getFilesDir(), "saves");
        saves.mkdirs();
        saveFile = new File(saves, rom.getName().replaceAll("(?i)\\.(nds|dsi|ids)$", "") + ".sav");

        ControlRoot root = new ControlRoot(this);
        rootView = root;
        controlRoot = root;
        root.setBackgroundColor(theme.gameBg);
        root.setMotionEventSplittingEnabled(true);
        root.setClipChildren(false);
        root.setClipToPadding(false);

        // v2.11: presentación OpenGL ES 3.0 bajo GameView (que sigue
        // llevando tacto/HUD/lupa). Apagada por defecto; si el contexto
        // ES 3.0 falla, GameView vuelve al Canvas y avisa una vez.
        glView = new GlPresentationView(this, new GlPresentationView.FrameSource() {
            // v2.12: arreglos reutilizados; antes cada frame GL creaba
            // Rect[], Rect x2, int[] x2 en el hilo de render.
            private final int[] wh = new int[2];
            private final Rect[] rects2 = {new Rect(), new Rect()};
            private final Rect[] rects1 = {new Rect()};
            private final int[] halves = new int[2];
            @Override public int[] copyFramePixels(int[] reuse) {
                synchronized (bitmapLock) {
                    return GlPresentationView.pixelsFrom(
                            bitmaps[frontBitmap], frameW, frameH, reuse, wh);
                }
            }
            @Override public Rect[] screenRects() {
              synchronized (bitmapLock) {
                if (screenMode == 0) {
                    rects2[0].set(screenRectTop);
                    rects2[1].set(screenRectBottom);
                    return rects2;
                }
                rects1[0].set(wholeRect);
                return rects1;
              }
            }
            @Override public int[] sourceHalves() {
                if (screenMode != 0) return null;
                int bottom = bottomHalfIndex();
                halves[0] = 1 - bottom;
                halves[1] = bottom;
                return halves;
            }
            @Override public int filter() { return filter; }
            @Override public int presentationScale() {
                return presentationScale;
            }
            @Override public int presentationMode() {
                return presentationMode;
            }
        }, theme.gameBg);
        glView.setVisibility(glEnabled ? View.VISIBLE : View.GONE);
        root.addView(glView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        gameView = new GameView(this);
        root.addView(gameView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // Barra superior: L / mic / swap / tapa / macro / menú / R
        LinearLayout top = new LinearLayout(this);
        topBar = top;
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.TOP);
        top.setPadding(dp(8), dp(6), dp(8), 0);
        top.setMotionEventSplittingEnabled(true);
        top.setClipChildren(false);
        top.setClipToPadding(false);
        Button btnL = btn("L", L, 56, 48, "btn_l", "L");
        registerCluster("L", "Botón L", btnL); top.addView(btnL);
        View spacer = new View(this);
        top.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1));
        Button micBtn = btn("🎤", MIC, 44, 48, "btn_mic", "mic");
        registerCluster("mic", "Micrófono", micBtn);
        micBtn.setContentDescription("Ruido de micrófono (soplido)");
        top.addView(micBtn);
        Button swapBtn = btn("⇄", SWAP, 44, 48, "btn_swap", "swap");
        registerCluster("swap", "Intercambiar pantallas", swapBtn);
        swapBtn.setContentDescription("Intercambiar pantallas");
        top.addView(swapBtn);
        Button lidBtn = btn("▭", LID, 44, 48, "btn_lid", "lid");
        registerCluster("lid", "Tapa", lidBtn);
        lidBtn.setContentDescription("Cerrar tapa (mantener)");
        top.addView(lidBtn);
        Button macroBtn = plainBtn("M▶", 44, 48);
        registerEditableButton("btn_macro", "Macro", macroBtn, "macro");
        registerCluster("macro", "Macro", macroBtn);
        macroBtn.setOnTouchListener((v, e) -> editMode
                ? handleEditTouch("btn_macro", "macro", macroBtn, e) : false);
        macroBtn.setContentDescription("Ejecutar macro");
        macroBtn.setOnClickListener(v -> {
            if (macroRecording) stopMacroRecord();
            else runMacro();
        });
        top.addView(macroBtn);
        Button captureBtn = plainBtn("📸", 44, 48);
        captureBtn.setMinWidth(dp(40));
        registerEditableButton("btn_capture", "Captura 📸", captureBtn, "capture");
        registerCluster("capture", "Captura 📸", captureBtn);
        captureBtn.setContentDescription("Captura PNG (mantener para compartir)");
        captureBtn.setOnTouchListener((v, e) -> editMode
                ? handleEditTouch("btn_capture", "capture", captureBtn, e) : false);
        captureBtn.setOnClickListener(v -> {
            if (!editMode && !screenEditMode) captureScreenshot();
        });
        captureBtn.setOnLongClickListener(v -> {
            if (!editMode && !screenEditMode) captureScreenshot(true);
            return true;
        });
        top.addView(captureBtn);
        Button menu = plainBtn("⚙", 48, 48);
        menu.setContentDescription("Abrir ajustes del juego");
        registerEditableButton("btn_menu", "Menú ⚙", menu, "menu");
        registerCluster("menu", "Menú ⚙", menu);
        menu.setOnTouchListener((v, e) -> editMode
                ? handleEditTouch("btn_menu", "menu", menu, e) : false);
        menu.setOnClickListener(v -> {
            if (editMode || screenEditMode) finishEdit(); else showSettings();
        });
        top.addView(menu);
        View spacer2 = new View(this);
        top.addView(spacer2, new LinearLayout.LayoutParams(0, 1, 1));
        Button btnR = btn("R", R, 56, 48, "btn_r", "R");
        registerCluster("R", "Botón R", btnR); top.addView(btnR);
        FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
        topLp.gravity = Gravity.TOP;
        root.addView(top, topLp);

        // Controles inferiores compactos: cruceta | select/start | ABXY
        LinearLayout controls = new LinearLayout(this);
        controlsBar = controls;
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.BOTTOM);
        controls.setPadding(dp(6), dp(4), dp(6), dp(8));
        // Sin fondo de barra: no tapa la pantalla táctil inferior.
        controls.setBackgroundColor(Color.TRANSPARENT);
        controls.setMotionEventSplittingEnabled(true);
        controls.setClipChildren(false);
        controls.setClipToPadding(false);

        LinearLayout dpadView = dpad();
        dpadClusterView = dpadView;
        registerCluster("dpad", "Cruceta", dpadView);
        controls.addView(dpadView);
        LinearLayout center = new LinearLayout(this);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER);
        center.setMotionEventSplittingEnabled(true);
        center.setClipChildren(false);
        center.setClipToPadding(false);
        center.addView(btn("SELECT", SELECT, 78, 48, "btn_select", "center"));
        View gap = new View(this);
        center.addView(gap, new LinearLayout.LayoutParams(1, dp(6)));
        center.addView(btn("START", START, 78, 48, "btn_start", "center"));
        registerCluster("center", "SELECT / START", center);
        controls.addView(center, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        LinearLayout abxyView = abxy();
        registerCluster("abxy", "Botones ABXY", abxyView);
        controls.addView(abxyView);

        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
        clp.gravity = Gravity.BOTTOM;
        root.addView(controls, clp);
        buildAnalogStick(root);
        applyAnalogMode();
        buildEditorBar(root);
        disableClipping(root);

        setContentView(root);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int left, topInset, right, bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout());
                left = bars.left; topInset = bars.top; right = bars.right; bottom = bars.bottom;
            } else {
                left = insets.getSystemWindowInsetLeft();
                topInset = insets.getSystemWindowInsetTop();
                right = insets.getSystemWindowInsetRight();
                bottom = insets.getSystemWindowInsetBottom();
            }
            safeLeft = left; safeTop = topInset;
            safeRight = right; safeBottom = bottom;
            top.setPadding(dp(8) + left, dp(6) + topInset, dp(8) + right, 0);
            controls.setPadding(dp(6) + left, dp(4), dp(6) + right, dp(8) + bottom);
            if (editorScroll != null) {
                FrameLayout.LayoutParams elp =
                        (FrameLayout.LayoutParams) editorScroll.getLayoutParams();
                elp.topMargin = dp(58) + topInset;
                elp.leftMargin = dp(6) + left;
                elp.rightMargin = dp(6) + right;
                editorScroll.setLayoutParams(elp);
            }
            root.post(this::applyControlLayout);
            if (gameView != null) gameView.postInvalidate();
            return insets;
        });
        root.requestApplyInsets();
        hideSystemBars();
        root.post(this::applyControlLayout);
        prepareRomThenStart();
        if (getIntent() != null
                && getIntent().getBooleanExtra("open_multiplayer", false)) {
            root.postDelayed(() -> {
                if (!isFinishing() && !isDestroyed()) multiplayerDialog();
            }, 900);
        }
    }

    @Override public void onBackPressed() {
        if (editMode || screenEditMode) {
            finishEdit();
            return;
        }
        if (macroRecording) {
            stopMacroRecord();
            return;
        }
        if (!settingsOpen && running) {
            showSettings();
            return;
        }
        super.onBackPressed();
    }

    private void loadPrefs() {
        profile = clampInt(prefs.getInt(gamePrefix + "profile", prefs.getInt("profile", 0)), 0, 4);
        frameskipMode = clampInt(prefs.getInt(gamePrefix + "frameskip",
                prefs.getInt("frameskip", profile == 2 ? 0 : -1)), -1, 3);
        screenMode = clampInt(prefs.getInt(gamePrefix + "screen_mode", 0), 0, 5);
        layoutMode = prefs.getInt(gamePrefix + "layout", 0) == 1 ? 1 : 0;
        audioOn = prefs.getBoolean(gamePrefix + "audio", prefs.getBoolean("audio", true));
        audioVolume = prefVolume(gamePrefix + "volume",
                prefVolume(gamePrefix + "audio_volume",
                        prefVolume("audio_volume", 1f)));
        if (!(audioVolume >= 0.5f && audioVolume <= 1.5f)) audioVolume = 1f;
        // filter 0..3; migración desde el boolean smooth anterior.
        if (prefs.contains(gamePrefix + "filter")) {
            filter = clampInt(prefs.getInt(gamePrefix + "filter", 0), 0, 6);
        } else {
            boolean smooth = prefs.getBoolean(gamePrefix + "smooth",
                    prefs.getBoolean("smooth", false));
            filter = smooth ? 1 : 0;
        }
        showFps = prefs.getBoolean("show_fps", true);
        batteryHud = prefs.getBoolean(gamePrefix + "battery_hud",
                prefs.getBoolean("battery_hud", false));
        autoState = prefs.getBoolean("autostate", true);
        ctrlScale = clampInt(prefs.getInt("ctrl_scale", 1), 0, 2);
        ctrlAlpha = prefs.getFloat("ctrl_alpha", 1f);
        if (!(ctrlAlpha >= 0.3f && ctrlAlpha <= 1f)) ctrlAlpha = 1f;
        ctrlProfile = clampInt(prefs.getInt("ctrl_profile", 1), 1, 3);
        ctrlStyle = clampInt(prefs.getInt("ctrl_style", 0), 0, 4);
        ctrlColor = clampInt(prefs.getInt("ctrl_color", 0), 0, 7);
        ctrlShape = clampInt(prefs.getInt("ctrl_shape", 0), 0, 4);
        analogMode = clampInt(prefs.getInt("analog_mode", 0), 0, 2);
        editIndividual = prefs.getBoolean("ctrl_edit_individual", false);
        // Núcleo: explícito por juego o defecto del perfil.
        // v2.7: JIT solo en arm64-v8a/x86_64; en 32 bits intérprete.
        jitOn = DeviceCompat.jitAvailable()
                && prefs.getBoolean(gamePrefix + "jit", true);
        jitBlock = clampInt(prefs.getInt(gamePrefix + "jit_block", defaultJitBlock()), 1, 32);
        threadedOn = prefs.getBoolean(gamePrefix + "threaded", defaultThreaded());
        consoleMode = clampInt(prefs.getInt(gamePrefix + "console_mode", 0), 0, 1);
        effectiveConsole = consoleMode;
        dsiSd = prefs.getBoolean(gamePrefix + "dsi_sd", false);
        bootDirect = prefs.getBoolean(gamePrefix + "boot_direct", true);
        fwSettings = prefs.getBoolean(gamePrefix + "fw_settings", false);
        language = clampInt(prefs.getInt(gamePrefix + "language", 5), 0, 5);
        micType = clampInt(prefs.getInt(gamePrefix + "mic_type", 0), 0, 1);
        randomMac = prefs.getBoolean(gamePrefix + "random_mac", false);
        wifiLocal = prefs.getBoolean(gamePrefix + "wifi_local", false);
        vibrationOn = prefs.getBoolean(gamePrefix + "vibration",
                prefs.getBoolean("vibration", false));
        turboA = prefs.getBoolean(gamePrefix + "turbo_a", false);
        turboB = prefs.getBoolean(gamePrefix + "turbo_b", false);
        stylusZoom = prefs.getBoolean(gamePrefix + "stylus_zoom", false);
        rewindOn = prefs.getBoolean(gamePrefix + "rewind", false);
        micReal = prefs.getBoolean(gamePrefix + "mic_real", false);
        micVoice = prefs.getBoolean(gamePrefix + "mic_voice", false);
        glEnabled = prefs.getBoolean(gamePrefix + "gl_presentation", false);
        raEnabled = prefs.getBoolean(gamePrefix + "ra_local_on", false);
        raList = RetroLocal.deserialize(
                prefs.getString(gamePrefix + "ra_local_list", ""));
        gamepadSwap = prefs.getBoolean(gamePrefix + "gamepad_swap", false);
        presentationScale = clampInt(prefs.getInt(gamePrefix + "presentation_scale", 1), 1, 4);
        // Por juego -1/ausente = general de la biblioteca.
        int perGameMode = prefs.getInt(
                gamePrefix + PresentationMode.PREF_KEY, -1);
        presentationMode = PresentationMode.clamp(perGameMode >= 0
                ? perGameMode
                : prefs.getInt(PresentationMode.PREF_KEY,
                        PresentationMode.DEFAULT));
        thermalGuard = prefs.getBoolean(gamePrefix + "thermal_guard", true);
        tvMode = clampInt(prefs.getInt(gamePrefix + "tv_mode", 0), 0, 2);
        cheatsPref = prefs.getString(gamePrefix + "cheats", "");
        if (cheatsPref == null) cheatsPref = "";
        gbaPath = prefs.getString(gamePrefix + "gba_path", "");
        if (gbaPath == null) gbaPath = "";
        gbaName = prefs.getString(gamePrefix + "gba_name", "");
        if (gbaName == null) gbaName = "";
        macroPref = prefs.getString(gamePrefix + "macro", "");
        if (macroPref == null) macroPref = "";
        playtimeSec = Math.max(0, prefLongFlexible("playtime_" + romName));
        activeCheats = parseCheats(cheatsPref, null);
    }

    // Volumen tolerante: float 0.5-1.5 o porcentaje 50-150 según quién lo guarde.
    private float prefVolume(String key, float fallback) {
        Object v = prefs.getAll().get(key);
        if (!(v instanceof Number)) return fallback;
        float f = ((Number) v).floatValue();
        if (f > 1.5f) f /= 100f;
        return f;
    }

    private long prefLongFlexible(String key) {
        Object v = prefs.getAll().get(key);
        return v instanceof Number ? ((Number) v).longValue() : 0;
    }

    private static int clampInt(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private int defaultJitBlock() {
        switch (profile) {
            case 1: return 16;
            case 3: return 8;
            // v2.10 Auto: en gama baja bloque 16 (menos memoria y
            // tirones al compilar JIT que 32); en media/alta, 32.
            case 4: return DeviceCompat.lowTier(this) ? 16 : 32;
            default: return 32;
        }
    }

    private boolean defaultThreaded() {
        // v2.7: en gama baja/RAM baja/pocos núcleos, sin hilos extra
        // por defecto para no robar CPU al audio ni calentar.
        // v2.10: Auto usa la misma gama estimada de DeviceCompat
        // (incluye 32 bits sin JIT, no solo RAM/núcleos).
        if (DeviceCompat.lowRam(this) || DeviceCompat.cores() <= 4)
            return false;
        if (profile == 4 && DeviceCompat.lowTier(this)) return false;
        return profile == 0 || profile == 1 || profile == 4;
    }

    private String profileAudioInterp() {
        switch (profile) {
            case 2: return "Cubic";
            case 0: case 3: return "None";
            // v2.10 Auto: audio ligero en gama baja, lineal en el resto.
            case 4: return DeviceCompat.lowTier(this) ? "None" : "Linear";
            default: return "Linear";
        }
    }

    private String profileAudioBitrate() {
        switch (profile) {
            case 2: return "16-bit";
            case 0: case 3: return "10-bit";
            case 4: return DeviceCompat.lowTier(this)
                    ? "10-bit" : "Automatic";
            default: return "Automatic";
        }
    }

    private String coreScreenLayout() {
        switch (screenMode) {
            case 1: return "Left/Right";
            case 2: return "Top Only";
            case 3: return "Bottom Only";
            case 4: return "Hybrid Top";
            case 5: return "Hybrid Bottom";
            default: return layoutMode == 0 ? "Top/Bottom" : "Bottom/Top";
        }
    }

    // Opciones del núcleo antes de cargar la ROM (algunas solo aplican
    // al abrir: consola, JIT, arranque, firmware, idioma, SD DSi).
    private void applyCoreOptionsBeforeLoad() {
        Native.setOption("melonds_console_mode", effectiveConsole == 1 ? "DSi" : "DS");
        Native.setOption("melonds_boot_directly", bootDirect ? "enabled" : "disabled");
        Native.setOption("melonds_use_fw_settings", fwSettings ? "enabled" : "disabled");
        Native.setOption("melonds_language", LANGUAGE_CORE[language]);
        Native.setOption("melonds_dsi_sdcard", dsiSd ? "enabled" : "disabled");
        Native.setOption("melonds_jit_enable", jitOn ? "enabled" : "disabled");
        Native.setOption("melonds_jit_block_size", String.valueOf(jitBlock));
        Native.setOption("melonds_jit_branch_optimisations", "enabled");
        Native.setOption("melonds_jit_literal_optimisations", "enabled");
        Native.setOption("melonds_jit_fast_memory", "enabled");
        // Software 1x siempre: el OpenGL del núcleo es GL core 3.1/
        // GLSL 140 de escritorio (no GLES); la GPU va en presentación.
        Native.setOption("melonds_opengl_renderer", "disabled");
        Native.setOption("melonds_opengl_resolution", "1x native (256x192)");
        Native.setOption("melonds_opengl_better_polygons", "disabled");
        Native.setOption("melonds_opengl_filtering", "nearest");
        Native.setOption("melonds_screen_gap", "0");
        Native.setOption("melonds_hybrid_small_screen", "Bottom");
        Native.setOption("melonds_hybrid_ratio", "2");
        Native.setOption("melonds_swapscreen_mode", "Toggle");
        Native.setOption("melonds_touch_mode", "Touch");
        applyLiveCoreOptions();
    }

    // Opciones que el núcleo relee en caliente vía variable-update.
    private void applyLiveCoreOptions() {
        Native.setOption("melonds_screen_layout", coreScreenLayout());
        Native.setOption("melonds_mic_input", micType == 1 ? "White Noise" : "Blow Noise");
        Native.setOption("melonds_randomize_mac_address", randomMac ? "enabled" : "disabled");
        Native.setOption("melonds_threaded_renderer", threadedOn ? "enabled" : "disabled");
        Native.setOption("melonds_audio_interpolation", profileAudioInterp());
        Native.setOption("melonds_audio_bitrate", profileAudioBitrate());
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private LinearLayout dpad() {
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setMotionEventSplittingEnabled(true);
        grid.setClipChildren(false);
        grid.setClipToPadding(false);
        grid.addView(row(null, btn("▲", UP, 48, 48, "btn_up", "dpad"), null));
        grid.addView(row(btn("◀", LEFT, 48, 48, "btn_left", "dpad"), null,
                btn("▶", RIGHT, 48, 48, "btn_right", "dpad")));
        grid.addView(row(null, btn("▼", DOWN, 48, 48, "btn_down", "dpad"), null));
        return grid;
    }

    private LinearLayout abxy() {
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setMotionEventSplittingEnabled(true);
        grid.setClipChildren(false);
        grid.setClipToPadding(false);
        grid.addView(row(null, btn("X", X, 48, 48, "btn_x", "abxy"), null));
        grid.addView(row(btn("Y", Y, 48, 48, "btn_y", "abxy"), null,
                btn("A", A, 48, 48, "btn_a", "abxy")));
        grid.addView(row(null, btn("B", B, 48, 48, "btn_b", "abxy"), null));
        return grid;
    }

    private LinearLayout row(Button a, Button b, Button c) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setMotionEventSplittingEnabled(true);
        r.setClipChildren(false);
        r.setClipToPadding(false);
        r.addView(a != null ? a : emptyCell());
        r.addView(b != null ? b : emptyCell());
        r.addView(c != null ? c : emptyCell());
        return r;
    }

    private View emptyCell() {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        return v;
    }

    private static final String[] CTRL_STYLE_NAMES = {
            "Orange", "DS original", "GBA", "Neón", "Cristal"};
    private static final String[] CTRL_COLOR_NAMES = {
            "Automático del estilo", "Naranja", "Azul", "Morado",
            "Verde", "Rosa", "Gris plata", "Negro"};
    private static final String[] CTRL_SHAPE_NAMES = {
            "Automática", "Redonda", "Cuadrada redondeada",
            "Cuadrada", "Píldora"};
    private static final String[] ANALOG_MODE_NAMES = {
            "Apagada", "Reemplaza la cruceta", "Extra junto a la cruceta"};

    private int ctrlColorValue() {
        switch (ctrlColor) {
            case 1: return Color.rgb(245, 124, 0);
            case 2: return Color.rgb(33, 150, 243);
            case 3: return Color.rgb(124, 77, 255);
            case 4: return Color.rgb(0, 172, 120);
            case 5: return Color.rgb(236, 64, 122);
            case 6: return Color.rgb(176, 190, 197);
            case 7: return Color.rgb(38, 38, 42);
            default: return 0;
        }
    }

    private int withAlpha(int color, int alpha) {
        return Color.argb(alpha, Color.red(color), Color.green(color),
                Color.blue(color));
    }

    private int darken(int color, float factor) {
        return Color.rgb(Math.round(Color.red(color) * factor),
                Math.round(Color.green(color) * factor),
                Math.round(Color.blue(color) * factor));
    }

    private int lighten(int color, float amount) {
        return Color.rgb(
                Math.round(Color.red(color) + (255 - Color.red(color)) * amount),
                Math.round(Color.green(color) + (255 - Color.green(color)) * amount),
                Math.round(Color.blue(color) + (255 - Color.blue(color)) * amount));
    }

    private boolean isDpadLabel(String label) {
        return "▲".equals(label) || "▼".equals(label)
                || "◀".equals(label) || "▶".equals(label);
    }

    private boolean isFaceLabel(String label) {
        return "A".equals(label) || "B".equals(label)
                || "X".equals(label) || "Y".equals(label);
    }

    private boolean isPillLabel(String label) {
        return "SELECT".equals(label) || "START".equals(label)
                || "L".equals(label) || "R".equals(label);
    }

    private int controlTextColor(String label) {
        if (ctrlColor == 6) return Color.rgb(38, 49, 61);
        if (ctrlColor != 0) return Color.WHITE;
        if (ctrlStyle == 1 && !isDpadLabel(label))
            return Color.rgb(38, 49, 61);
        return Color.WHITE;
    }

    private StateListDrawable buttonBg() { return buttonBg(""); }

    private StateListDrawable buttonBg(String label) {
        int override = ctrlColorValue();
        int topColor, bottomColor, stroke, pressedColor;
        int alpha = 190;
        if (override != 0) {
            topColor = lighten(override, 0.18f);
            bottomColor = darken(override, 0.72f);
            stroke = lighten(override, 0.35f);
            pressedColor = lighten(override, 0.3f);
            if (isDpadLabel(label)) {
                topColor = darken(override, 0.55f);
                bottomColor = darken(override, 0.35f);
            }
        } else if (ctrlStyle == 1) { // DS original: plata y gris oscuro
            if (isDpadLabel(label)) {
                topColor = Color.rgb(92, 102, 112);
                bottomColor = Color.rgb(47, 56, 66);
                stroke = Color.rgb(30, 37, 44);
                pressedColor = Color.rgb(120, 134, 148);
            } else if (isFaceLabel(label)) {
                topColor = Color.rgb(244, 246, 248);
                bottomColor = Color.rgb(174, 183, 193);
                stroke = Color.rgb(124, 135, 148);
                pressedColor = Color.rgb(143, 163, 184);
            } else {
                topColor = Color.rgb(232, 235, 239);
                bottomColor = Color.rgb(185, 192, 201);
                stroke = Color.rgb(124, 135, 148);
                pressedColor = Color.rgb(159, 175, 190);
            }
            alpha = 235;
        } else if (ctrlStyle == 2) { // GBA: índigo/morado
            if (isDpadLabel(label)) {
                topColor = Color.rgb(72, 79, 92);
                bottomColor = Color.rgb(40, 45, 56);
                stroke = Color.rgb(24, 27, 34);
                pressedColor = Color.rgb(104, 112, 128);
            } else if (isFaceLabel(label)) {
                topColor = Color.rgb(190, 92, 166);
                bottomColor = Color.rgb(122, 48, 116);
                stroke = Color.rgb(224, 164, 214);
                pressedColor = Color.rgb(224, 122, 198);
            } else if ("SELECT".equals(label) || "START".equals(label)) {
                topColor = Color.rgb(126, 134, 148);
                bottomColor = Color.rgb(84, 91, 104);
                stroke = Color.rgb(190, 198, 210);
                pressedColor = Color.rgb(160, 168, 182);
            } else {
                topColor = Color.rgb(101, 84, 196);
                bottomColor = Color.rgb(58, 46, 128);
                stroke = Color.rgb(164, 150, 235);
                pressedColor = Color.rgb(132, 112, 224);
            }
            alpha = 232;
        } else if (ctrlStyle == 3) { // Neón
            int neon = isFaceLabel(label) ? Color.rgb(255, 45, 149)
                    : isDpadLabel(label) ? Color.rgb(0, 229, 255)
                    : Color.rgb(140, 90, 255);
            topColor = darken(neon, 0.35f);
            bottomColor = Color.rgb(8, 10, 18);
            stroke = neon;
            pressedColor = neon;
            alpha = 205;
        } else if (ctrlStyle == 4) { // Cristal
            topColor = Color.WHITE;
            bottomColor = Color.rgb(190, 205, 220);
            stroke = Color.WHITE;
            pressedColor = Color.WHITE;
            alpha = 72;
        } else { // Orange (tema)
            topColor = theme.controlBgArgb(255);
            bottomColor = theme.controlBgArgb(255);
            stroke = theme.accent;
            pressedColor = theme.accent;
            alpha = 150;
        }

        int shape = ctrlShape;
        boolean oval = false;
        float radius = dp(12);
        if (shape == 1) {
            oval = !isPillLabel(label) && label.length() <= 2;
            radius = dp(999);
        } else if (shape == 2) {
            radius = dp(12);
        } else if (shape == 3) {
            radius = dp(4);
        } else if (shape == 4) {
            radius = dp(999);
        } else { // automática según estilo y botón
            if (isFaceLabel(label) && ctrlStyle != 0 && ctrlStyle != 4)
                oval = true;
            else if (isPillLabel(label) && ctrlStyle != 0)
                radius = dp(999);
            else if (isDpadLabel(label) && (ctrlStyle == 1 || ctrlStyle == 2))
                radius = dp(6);
            else
                radius = dp(12);
        }

        GradientDrawable normal = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{withAlpha(topColor, alpha),
                        withAlpha(bottomColor, alpha)});
        normal.setShape(oval ? GradientDrawable.OVAL
                : GradientDrawable.RECTANGLE);
        if (!oval) normal.setCornerRadius(radius);
        normal.setStroke(dp(ctrlStyle == 3 ? 2 : 1), withAlpha(stroke, 220));
        GradientDrawable pressed = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{withAlpha(lighten(pressedColor, 0.15f), 235),
                        withAlpha(darken(pressedColor, 0.8f), 235)});
        pressed.setShape(oval ? GradientDrawable.OVAL
                : GradientDrawable.RECTANGLE);
        if (!oval) pressed.setCornerRadius(radius);
        pressed.setStroke(dp(2), Color.WHITE);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed}, pressed);
        states.addState(new int[]{}, normal);
        return states;
    }

    private void restyleControls() {
        for (Button b : allControlButtons) {
            String label = controlButtonLabels.get(b);
            if (label == null) label = String.valueOf(b.getText());
            b.setBackground(buttonBg(label));
            b.setTextColor(controlTextColor(label));
            b.setTypeface(isFaceLabel(label) || isDpadLabel(label)
                    ? android.graphics.Typeface.DEFAULT_BOLD
                    : android.graphics.Typeface.DEFAULT);
        }
        styleAnalogStick();
    }

    private GradientDrawable analogDrawable(boolean knob) {
        int override = ctrlColorValue();
        int main = override != 0 ? override
                : ctrlStyle == 1 ? Color.rgb(185, 192, 201)
                : ctrlStyle == 2 ? Color.rgb(101, 84, 196)
                : ctrlStyle == 3 ? Color.rgb(0, 229, 255)
                : ctrlStyle == 4 ? Color.WHITE : theme.accent;
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                knob ? new int[]{withAlpha(lighten(main, 0.35f), 240),
                        withAlpha(darken(main, 0.65f), 240)}
                     : new int[]{withAlpha(darken(main, 0.45f), 150),
                        withAlpha(darken(main, 0.25f), 175)});
        d.setShape(GradientDrawable.OVAL);
        d.setStroke(dp(knob ? 2 : 2),
                withAlpha(knob ? Color.WHITE : main, knob ? 230 : 210));
        return d;
    }

    private void styleAnalogStick() {
        if (analogBase != null) analogBase.setBackground(analogDrawable(false));
        if (analogKnob != null) {
            analogKnob.setBackground(analogDrawable(true));
            analogKnob.setTextColor(ctrlColor == 6 || ctrlStyle == 1
                    ? Color.rgb(38, 49, 61) : Color.WHITE);
        }
    }

    private void buildAnalogStick(FrameLayout root) {
        analogView = new FrameLayout(this);
        analogView.setContentDescription(
                "Palanca analógica: mueve la cruceta en 8 direcciones");
        analogBase = new View(this);
        FrameLayout.LayoutParams baseLp = new FrameLayout.LayoutParams(
                dp(132), dp(132));
        baseLp.gravity = Gravity.CENTER;
        analogView.addView(analogBase, baseLp);
        String[] arrows = {"▲", "▼", "◀", "▶"};
        int[] gravities = {Gravity.TOP | Gravity.CENTER_HORIZONTAL,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL,
                Gravity.START | Gravity.CENTER_VERTICAL,
                Gravity.END | Gravity.CENTER_VERTICAL};
        for (int i = 0; i < arrows.length; i++) {
            TextView arrow = new TextView(this);
            arrow.setText(arrows[i]);
            arrow.setTextColor(Color.WHITE);
            arrow.setTextSize(13);
            arrow.setGravity(Gravity.CENTER);
            FrameLayout.LayoutParams alp = new FrameLayout.LayoutParams(
                    dp(28), dp(28));
            alp.gravity = gravities[i];
            analogView.addView(arrow, alp);
        }
        analogKnob = new TextView(this);
        analogKnob.setText("●");
        analogKnob.setTextSize(20);
        analogKnob.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams knobLp = new FrameLayout.LayoutParams(
                dp(58), dp(58));
        knobLp.gravity = Gravity.CENTER;
        analogView.addView(analogKnob, knobLp);
        analogView.setOnTouchListener(this::handleAnalogTouch);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                dp(140), dp(140));
        lp.gravity = Gravity.BOTTOM | Gravity.START;
        lp.leftMargin = dp(8);
        lp.bottomMargin = dp(10);
        root.addView(analogView, lp);
        registerCluster("analog", "Palanca analógica", analogView);
        styleAnalogStick();
    }

    private void applyAnalogMode() {
        if (analogView != null) {
            FrameLayout.LayoutParams lp =
                    (FrameLayout.LayoutParams) analogView.getLayoutParams();
            lp.bottomMargin = dp(analogMode == 2 ? 172 : 10);
            lp.leftMargin = dp(analogMode == 2 ? 14 : 8);
            analogView.setLayoutParams(lp);
            analogView.bringToFront();
            if (editorScroll != null && editMode) editorScroll.bringToFront();
        }
        applyHiddenControls();
        if (analogMode == 0 || isControlHidden("analog")) resetAnalogStick();
    }

    private void setStickDirection(int id, boolean pressed) {
        if (heldStick[id] == pressed) return;
        heldStick[id] = pressed;
        applyButton(id);
        if (macroRecording) macroRecordChange();
    }

    private void resetAnalogStick() {
        analogPointer = -1;
        if (analogKnob != null) {
            analogKnob.setTranslationX(0);
            analogKnob.setTranslationY(0);
        }
        setStickDirection(UP, false);
        setStickDirection(DOWN, false);
        setStickDirection(LEFT, false);
        setStickDirection(RIGHT, false);
        Native.setAnalogLeft(0, 0);
    }

    private float analogEditStartX, analogEditStartY;
    private float analogEditStartTx, analogEditStartTy;
    private float analogPinchStartDist, analogPinchStartScale;

    private boolean handleAnalogTouch(View view, MotionEvent event) {
        if (screenEditMode) return true;
        if (editMode) {
            selectedControl = "analog";
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                analogEditStartX = event.getRawX();
                analogEditStartY = event.getRawY();
                analogEditStartTx = analogView.getTranslationX();
                analogEditStartTy = analogView.getTranslationY();
                highlightSelectedControl();
            } else if (action == MotionEvent.ACTION_POINTER_DOWN
                    && event.getPointerCount() >= 2) {
                analogPinchStartDist = Math.max(1f, (float) Math.hypot(
                        event.getX(0) - event.getX(1),
                        event.getY(0) - event.getY(1)));
                analogPinchStartScale = storedScale("g", "analog");
            } else if (action == MotionEvent.ACTION_MOVE) {
                if (event.getPointerCount() >= 2) {
                    float dist = Math.max(1f, (float) Math.hypot(
                            event.getX(0) - event.getX(1),
                            event.getY(0) - event.getY(1)));
                    float next = Math.max(0.4f, Math.min(3f,
                            analogPinchStartScale * dist
                                    / analogPinchStartDist));
                    prefs.edit().putFloat(
                            ctrlPrefix() + "g_analog_s", next).apply();
                    saveControlTransform("g", "analog", analogView);
                    applyControlLayout();
                } else {
                    analogView.setTranslationX(analogEditStartTx
                            + event.getRawX() - analogEditStartX);
                    analogView.setTranslationY(analogEditStartTy
                            + event.getRawY() - analogEditStartY);
                    clampViewToRoot(analogView,
                            visualBounds(analogView), 1f);
                    updateEditorLabel();
                }
            } else if (action == MotionEvent.ACTION_UP
                    || action == MotionEvent.ACTION_CANCEL
                    || action == MotionEvent.ACTION_POINTER_UP) {
                saveControlTransform("g", "analog", analogView);
                applyControlLayout();
                highlightSelectedControl();
            }
            return true;
        }
        int action = event.getActionMasked();
        int index = event.getActionIndex();
        int pointerId = event.getPointerId(index);
        if (action == MotionEvent.ACTION_DOWN
                || action == MotionEvent.ACTION_POINTER_DOWN) {
            if (analogPointer != -1) return true;
            analogPointer = pointerId;
            updateAnalogStick(event.getX(index), event.getY(index));
            vibratePress();
        } else if (action == MotionEvent.ACTION_MOVE) {
            int i = event.findPointerIndex(analogPointer);
            if (i >= 0) updateAnalogStick(event.getX(i), event.getY(i));
        } else if (action == MotionEvent.ACTION_UP
                || action == MotionEvent.ACTION_POINTER_UP
                || action == MotionEvent.ACTION_CANCEL) {
            if (pointerId == analogPointer || action == MotionEvent.ACTION_CANCEL)
                resetAnalogStick();
        }
        return true;
    }

    private void updateAnalogStick(float x, float y) {
        if (analogView == null || analogKnob == null) return;
        float cx = analogView.getWidth() / 2f;
        float cy = analogView.getHeight() / 2f;
        float dx = x - cx;
        float dy = y - cy;
        float max = dp(42);
        float len = (float) Math.hypot(dx, dy);
        if (len > max) {
            dx = dx / len * max;
            dy = dy / len * max;
            len = max;
        }
        analogKnob.setTranslationX(dx);
        analogKnob.setTranslationY(dy);
        float nx = dx / max;
        float ny = dy / max;
        boolean active = len / max >= 0.30f;
        setStickDirection(LEFT, active && nx < -0.38f);
        setStickDirection(RIGHT, active && nx > 0.38f);
        setStickDirection(UP, active && ny < -0.38f);
        setStickDirection(DOWN, active && ny > 0.38f);
        Native.setAnalogLeft(Math.round(nx * 32767),
                Math.round(ny * 32767));
    }

    private Button plainBtn(String label, int wDp, int hDp) {
        Button b = new Button(this);
        b.setText(label);
        b.setContentDescription(label);
        b.setAllCaps(false);
        b.setTextColor(controlTextColor(label));
        b.setTextSize(label.length() > 2 ? 13 : 16);
        b.setLineSpacing(0, 1f);
        b.setMaxLines(1);
        b.setEllipsize(null);
        b.setIncludeFontPadding(false);
        b.setGravity(Gravity.CENTER);
        b.setBackground(buttonBg(label));
        b.setMinWidth(dp(48));
        b.setMinHeight(dp(48));
        b.setPadding(0, 0, 0, 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(wDp), dp(hDp));
        lp.setMargins(dp(2), dp(2), dp(2), dp(2));
        b.setLayoutParams(lp);
        allControlButtons.add(b);
        controlButtonLabels.put(b, label);
        return b;
    }

    private Button btn(String label, int id, int wDp, int hDp,
                       String key, String cluster) {
        Button b = plainBtn(label, wDp, hDp);
        registerEditableButton(key, label, b, cluster);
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
            if (screenEditMode) return true;
            if (editMode) return handleEditTouch(key, cluster, b, e);
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
                boolean wasHeld = heldTouch[id];
                touchCount[id]++;
                v.setPressed(true);
                setHeld(heldTouch, id, true);
                if (!wasHeld) {
                    vibratePress();
                    if (macroRecording) macroRecordChange();
                }
            } else if (action == MotionEvent.ACTION_UP
                    || action == MotionEvent.ACTION_POINTER_UP
                    || action == MotionEvent.ACTION_CANCEL) {
                // v2.24: con dos dedos en el mismo botón, levantar uno
                // no lo suelta hasta que se levanta el último.
                touchCount[id] = Math.max(0, touchCount[id] - 1);
                boolean stillHeld = touchCount[id] > 0;
                v.setPressed(stillHeld);
                if (!stillHeld && heldTouch[id]) {
                    setHeld(heldTouch, id, false);
                    if (macroRecording) macroRecordChange();
                }
            }
            return true;
        });
        return b;
    }

    private void registerCluster(String key, String label, View view) {
        clusters.put(key, view);
        controlLabels.put(key, label);
        view.setTag(key);
        if (view instanceof ViewGroup) {
            ((ViewGroup) view).setClipChildren(false);
            ((ViewGroup) view).setClipToPadding(false);
        }
    }

    private void registerEditableButton(String key, String label, Button button,
                                        String cluster) {
        editableButtons.put(key, button);
        buttonCluster.put(key, cluster);
        controlLabels.put(key, label);
        button.setTag(key);
    }

    private void disableClipping(View view) {
        if (!(view instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) view;
        group.setClipChildren(false);
        group.setClipToPadding(false);
        for (int i = 0; i < group.getChildCount(); i++)
            disableClipping(group.getChildAt(i));
    }

    private String orientKey() {
        return getResources().getConfiguration().orientation
                == android.content.res.Configuration.ORIENTATION_LANDSCAPE ? "land" : "port";
    }

    private String ctrlPrefix() {
        return "ctrl2_p" + ctrlProfile + "_" + orientKey() + "_";
    }

    // ---- v2.29: ocultar/mostrar botón por botón ----
    // Clave en el mismo ámbito que posición/tamaño: perfil de controles
    // (P1-P3) + orientación (vertical/horizontal). Ocultar NO borra
    // _x/_y/_s/_a: al mostrar vuelve exacto donde y como estaba.
    // El menú ⚙ nunca es ocultable (es la vía de vuelta).
    private static final String[][] HIDEABLE = {
            {"btn_up", "Cruceta ▲"}, {"btn_down", "Cruceta ▼"},
            {"btn_left", "Cruceta ◀"}, {"btn_right", "Cruceta ▶"},
            {"btn_a", "Botón A"}, {"btn_b", "Botón B"},
            {"btn_x", "Botón X"}, {"btn_y", "Botón Y"},
            {"btn_l", "Botón L"}, {"btn_r", "Botón R"},
            {"btn_select", "SELECT"}, {"btn_start", "START"},
            {"btn_mic", "Micrófono 🎤"},
            {"btn_swap", "Intercambiar pantallas ⇄"},
            {"btn_lid", "Tapa ▭"}, {"btn_macro", "Macro M▶"},
            {"btn_capture", "Captura 📸"},
            {"analog", "Palanca analógica 🕹"}};

    private String hidePrefKey(String key) {
        return ctrlPrefix() + ("analog".equals(key)
                ? "g_analog_hide" : "b_" + key + "_hide");
    }

    private boolean isControlHidden(String key) {
        if (key == null || "btn_menu".equals(key)) return false;
        return prefs.getBoolean(hidePrefKey(key), false);
    }

    private int hiddenControlCount() {
        int n = 0;
        for (String[] e : HIDEABLE) {
            if ("analog".equals(e[0]) && analogMode == 0) continue;
            if (isControlHidden(e[0])) n++;
        }
        return n;
    }

    private String hideableLabel(String key) {
        for (String[] e : HIDEABLE) if (e[0].equals(key)) return e[1];
        String l = controlLabels.get(key);
        return l != null ? l : key;
    }

    private int touchIdForKey(String key) {
        switch (key) {
            case "btn_up": return UP; case "btn_down": return DOWN;
            case "btn_left": return LEFT; case "btn_right": return RIGHT;
            case "btn_a": return A; case "btn_b": return B;
            case "btn_x": return X; case "btn_y": return Y;
            case "btn_l": return L; case "btn_r": return R;
            case "btn_select": return SELECT; case "btn_start": return START;
            case "btn_mic": return MIC; case "btn_swap": return SWAP;
            case "btn_lid": return LID;
            default: return -1;
        }
    }

    private void setControlHidden(String key, boolean hide) {
        if ("btn_menu".equals(key)) return; // ⚙ siempre visible
        prefs.edit().putBoolean(hidePrefKey(key), hide).apply();
        if (hide) {
            // Soltar cualquier pulsación táctil en curso de ese botón.
            if ("analog".equals(key)) resetAnalogStick();
            int id = touchIdForKey(key);
            if (id >= 0) {
                touchCount[id] = 0;
                if (heldTouch[id]) setHeld(heldTouch, id, false);
                Button b = editableButtons.get(key);
                if (b != null) b.setPressed(false);
            }
        }
        applyControlLayout();
        applyHiddenControls();
        highlightSelectedControl();
    }

    private void showAllControls() {
        SharedPreferences.Editor ed = prefs.edit();
        for (String[] e : HIDEABLE) ed.remove(hidePrefKey(e[0]));
        ed.apply();
        applyControlLayout();
        applyHiddenControls();
        highlightSelectedControl();
    }

    // En juego: oculto = INVISIBLE (no se dibuja, conserva su hueco en
    // el layout para que nada se mueva y hitButton lo salta: sin toques).
    // En Editar controles: fantasma semitransparente, arrastrable.
    private void applyHiddenControls() {
        for (java.util.Map.Entry<String, Button> e : editableButtons.entrySet()) {
            boolean hidden = isControlHidden(e.getKey());
            e.getValue().setVisibility(hidden && !editMode
                    ? View.INVISIBLE : View.VISIBLE);
            if (hidden && !editMode) e.getValue().setPressed(false);
        }
        if (analogView != null) {
            analogView.setVisibility(analogMode == 0 ? View.GONE
                    : isControlHidden("analog") && !editMode
                            ? View.INVISIBLE : View.VISIBLE);
        }
        if (dpadClusterView != null)
            dpadClusterView.setVisibility(analogMode == 1
                    ? View.INVISIBLE : View.VISIBLE);
        if (editorHideBtn != null) {
            int n = hiddenControlCount();
            editorHideBtn.setText(n > 0 ? "👁 " + n : "👁");
            editorHideBtn.setContentDescription(
                    "Ocultar o mostrar botones (" + n + " ocultos)");
        }
    }

    private void confirmHide(String key, String warning, Runnable onConfirm) {
        new AlertDialog.Builder(this)
                .setTitle("🙈 Ocultar " + hideableLabel(key))
                .setMessage(warning
                        + "\n\nNo se borra: conserva posición y tamaño, y lo "
                        + "muestras de nuevo en ⚙ → CONTROLES → 👁 Ocultar / "
                        + "mostrar, o con 👁 en Editar controles.")
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Ocultar igual", (d, w) -> onConfirm.run())
                .show();
    }

    /** Lista 👁: palomita = visible. Ámbito perfil + orientación. */
    private void showHideShowDialog(Runnable onDone) {
        if (!gate("hide-show", 700)) return;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), dp(8));
        TextView note = new TextView(this);
        note.setText("Palomita = visible. Se guarda para el perfil "
                + ctrlProfile + " en "
                + (orientKey().equals("land") ? "horizontal" : "vertical")
                + " (cada perfil/orientación lo suyo). Ocultar no borra "
                + "posición ni tamaño; en Editar controles el oculto se ve "
                + "fantasma y se puede arrastrar. El menú ⚙ nunca se oculta.");
        note.setTextColor(theme.textMuted);
        note.setTextSize(13);
        note.setLineSpacing(0, 1.15f);
        box.addView(note);
        java.util.Map<String, CheckBox> boxes = new java.util.LinkedHashMap<>();
        for (String[] e : HIDEABLE) {
            String key = e[0];
            if ("analog".equals(key) && analogMode == 0) continue;
            CheckBox cb = new CheckBox(this);
            String label = e[1];
            if ("analog".equals(key) && analogMode == 1)
                label += " (reemplaza la cruceta)";
            if (key.startsWith("btn_") && analogMode == 1
                    && ("btn_up".equals(key) || "btn_down".equals(key)
                    || "btn_left".equals(key) || "btn_right".equals(key)))
                label += " (reemplazada por la palanca)";
            cb.setText(label);
            cb.setTextColor(Color.WHITE);
            cb.setTextSize(16);
            cb.setMinHeight(dp(52));
            cb.setChecked(!isControlHidden(key));
            boolean[] suppress = {false};
            cb.setOnCheckedChangeListener((v, checked) -> {
                if (suppress[0]) return;
                if (checked) {
                    setControlHidden(key, false);
                    toast("👁 Visible: " + hideableLabel(key));
                    if (onDone != null) onDone.run();
                    return;
                }
                // Avisos donde ocultar deja sin dirección táctil.
                String warn = null;
                if ("analog".equals(key) && analogMode == 1)
                    warn = "La palanca está reemplazando la cruceta: si la "
                            + "ocultas te quedas sin cruceta táctil (solo "
                            + "mando físico) hasta mostrarla o apagar la "
                            + "palanca.";
                else if (analogMode == 1 && key.startsWith("btn_")
                        && touchIdForKey(key) >= UP
                        && touchIdForKey(key) <= RIGHT)
                    warn = "La cruceta ya está reemplazada por la palanca; "
                            + "ocultar esta dirección hará que siga oculta "
                            + "cuando apagues la palanca.";
                else if (analogMode == 0 && touchIdForKey(key) >= UP
                        && touchIdForKey(key) <= RIGHT) {
                    int visibleDirs = 0;
                    for (String d : new String[]{"btn_up", "btn_down",
                            "btn_left", "btn_right"})
                        if (!d.equals(key) && !isControlHidden(d)) visibleDirs++;
                    if (visibleDirs == 0)
                        warn = "Es la última dirección visible de la "
                                + "cruceta y la palanca está apagada: te "
                                + "quedas sin cruceta táctil (solo mando "
                                + "físico) hasta mostrarla.";
                }
                if (warn == null) {
                    setControlHidden(key, true);
                    toast("🙈 Oculto: " + hideableLabel(key));
                    if (onDone != null) onDone.run();
                } else {
                    // Revertir la palomita hasta confirmar.
                    suppress[0] = true;
                    cb.setChecked(true);
                    suppress[0] = false;
                    confirmHide(key, warn, () -> {
                        setControlHidden(key, true);
                        suppress[0] = true;
                        cb.setChecked(false);
                        suppress[0] = false;
                        toast("🙈 Oculto: " + hideableLabel(key));
                        if (onDone != null) onDone.run();
                    });
                }
            });
            boxes.put(key, cb);
            box.addView(cb);
        }
        if (analogMode == 0) {
            TextView off = new TextView(this);
            off.setText("🕹 Palanca analógica: apagada (actívala en "
                    + "CONTROLES para poder ocultarla/mostrarla).");
            off.setTextColor(theme.textFaint);
            off.setTextSize(13);
            off.setPadding(0, dp(8), 0, dp(4));
            box.addView(off);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        int n = hiddenControlCount();
        new AlertDialog.Builder(this)
                .setTitle("👁 Ocultar / mostrar botones"
                        + (n > 0 ? " (" + n + (n == 1 ? " oculto)" : " ocultos)") : ""))
                .setView(scroll)
                .setNeutralButton("Mostrar todos", (d, w) -> {
                    showAllControls();
                    toast("👁 Todos los botones visibles (perfil "
                            + ctrlProfile + ", "
                            + (orientKey().equals("land")
                                    ? "horizontal" : "vertical") + ")");
                    if (onDone != null) onDone.run();
                })
                .setPositiveButton("Listo", null)
                .show();
    }


    private float legacyGlobalScale() {
        return ctrlScale == 0 ? 0.82f : ctrlScale == 2 ? 1.22f : 1f;
    }

    private float globalCtrlScale() {
        float fallback = ctrlProfile == 1 ? legacyGlobalScale() : 1f;
        float value = prefs.getFloat(ctrlPrefix() + "global_s", fallback);
        return value >= 0.45f && value <= 2.6f ? value : fallback;
    }

    private float globalCtrlAlpha() {
        float fallback = ctrlProfile == 1 ? ctrlAlpha : 1f;
        float value = prefs.getFloat(ctrlPrefix() + "global_a", fallback);
        return value >= 0.25f && value <= 1f ? value : fallback;
    }

    private float storedScale(String kind, String key) {
        float value = prefs.getFloat(ctrlPrefix() + kind + "_" + key + "_s", 1f);
        return value >= 0.4f && value <= 3f ? value : 1f;
    }

    private float storedAlpha(String kind, String key) {
        float value = prefs.getFloat(ctrlPrefix() + kind + "_" + key + "_a", 1f);
        return value >= 0.25f && value <= 1f ? value : 1f;
    }

    private float storedTranslation(String kind, String key, String axis) {
        String pref = ctrlPrefix() + kind + "_" + key + "_" + axis;
        // v2.32: saneado (NaN/enorme de un respaldo dejaba el control fuera).
        if (prefs.contains(pref))
            return PrefSanitize.clampOffset(prefs.getFloat(pref, 0f));
        // Migración: posiciones de grupo guardadas hasta v2.7.
        if (ctrlProfile == 1 && kind.equals("g"))
            return PrefSanitize.clampOffset(prefs.getFloat(
                    "ctrl_" + orientKey() + "_" + key + "_" + axis, 0f));
        return 0f;
    }

    private void saveControlTransform(String kind, String key, View view) {
        prefs.edit()
                .putFloat(ctrlPrefix() + kind + "_" + key + "_x", view.getTranslationX())
                .putFloat(ctrlPrefix() + kind + "_" + key + "_y", view.getTranslationY())
                .putFloat(ctrlPrefix() + kind + "_" + key + "_s",
                        kind.equals("g")
                                ? view.getScaleX() / Math.max(0.01f, globalCtrlScale())
                                : view.getScaleX())
                .apply();
    }

    private Rect visualBounds(View view) {
        // Rectángulo real en coordenadas de la raíz, con escala del
        // grupo y del botón, pivote y traducción incluidos. getLocation
        // no basta: no multiplica la escala del contenedor.
        RectF rect = new RectF(0, 0, view.getWidth(), view.getHeight());
        View current = view;
        while (current != null && current != rootView) {
            Matrix matrix = new Matrix(current.getMatrix());
            matrix.postTranslate(current.getLeft(), current.getTop());
            matrix.mapRect(rect);
            ViewParent parent = current.getParent();
            current = parent instanceof View ? (View) parent : null;
        }
        return new Rect(Math.round(rect.left), Math.round(rect.top),
                Math.round(rect.right), Math.round(rect.bottom));
    }

    private Rect clusterVisualBounds(String key, View cluster) {
        Rect bounds = visualBounds(cluster);
        for (java.util.Map.Entry<String, Button> entry : editableButtons.entrySet()) {
            if (!key.equals(buttonCluster.get(entry.getKey()))) continue;
            Rect child = visualBounds(entry.getValue());
            bounds.union(child);
        }
        return bounds;
    }

    private void capScaleToRoot(View view, Rect bounds) {
        if (rootView == null || rootView.getWidth() <= 0 || rootView.getHeight() <= 0)
            return;
        float availW = Math.max(dp(48),
                rootView.getWidth() - safeLeft - safeRight - dp(8));
        float availH = Math.max(dp(48),
                rootView.getHeight() - safeTop - safeBottom - dp(8));
        float factor = Math.min(1f, Math.min(availW / Math.max(1f, bounds.width()),
                availH / Math.max(1f, bounds.height())));
        if (factor < 1f) {
            view.setScaleX(view.getScaleX() * factor);
            view.setScaleY(view.getScaleY() * factor);
        }
    }

    private void clampViewToRoot(View view, Rect bounds, float parentScale) {
        if (rootView == null || rootView.getWidth() <= 0 || rootView.getHeight() <= 0)
            return;
        // v2.31: dentro del área segura (notch y barra de navegación),
        // no solo dentro de la pantalla: un botón movido a mano ya no
        // queda bajo los gestos/botones del sistema.
        int margin = dp(4);
        int loX = safeLeft + margin, hiX = rootView.getWidth() - safeRight - margin;
        int loY = safeTop + margin, hiY = rootView.getHeight() - safeBottom - margin;
        int dx = 0;
        int dy = 0;
        if (bounds.left < loX) dx = loX - bounds.left;
        else if (bounds.right > hiX) dx = hiX - bounds.right;
        if (bounds.top < loY) dy = loY - bounds.top;
        else if (bounds.bottom > hiY) dy = hiY - bounds.bottom;
        float divisor = Math.max(0.05f, parentScale);
        if (dx != 0) view.setTranslationX(view.getTranslationX() + dx / divisor);
        if (dy != 0) view.setTranslationY(view.getTranslationY() + dy / divisor);
    }

    private void applyControlLayout() {
        if (rootView != null) disableClipping(rootView);
        // v2.22: el acomodo vertical guardado de versiones viejas
        // solapaba SELECT/Y y tapaba el HUD (captura Metal Slug).
        // Una sola migración por perfil: se limpia solo portrait,
        // landscape conserva su acomodo. Perfiles siguen separados.
        if ("port".equals(orientKey())
                && !prefs.getBoolean("ctrl_port_v222_" + ctrlProfile, false)) {
            SharedPreferences.Editor ed = prefs.edit();
            String pre = "ctrl2_p" + ctrlProfile + "_port_";
            for (String k : prefs.getAll().keySet())
                if (k.startsWith(pre)) ed.remove(k);
            ed.putBoolean("ctrl_port_v222_" + ctrlProfile, true).apply();
        }
        float globalScale = globalCtrlScale();
        // En vertical, cruceta+diamante+centro deben caber sin solape:
        // escala global acotada al ancho real (412dp típico -> ~0,92).
        if ("port".equals(orientKey()) && rootView != null
                && rootView.getWidth() > 0) {
            float needDp = 156 + 156 + 86 + 24;
            float availDp = rootView.getWidth()
                    / getResources().getDisplayMetrics().density;
            globalScale = Math.min(globalScale, Math.max(0.62f, availDp / needDp));
        }
        float globalAlpha = globalCtrlAlpha();
        for (java.util.Map.Entry<String, View> entry : clusters.entrySet()) {
            String key = entry.getKey();
            View view = entry.getValue();
            float scale = globalScale * storedScale("g", key);
            view.setPivotX(view.getWidth() / 2f);
            view.setPivotY(view.getHeight() / 2f);
            view.setScaleX(scale);
            view.setScaleY(scale);
            float clusterAlpha = Math.max(0.2f, Math.min(1f,
                    globalAlpha * storedAlpha("g", key)));
            if (editMode && isControlHidden(key))
                clusterAlpha = Math.min(clusterAlpha, 0.3f); // fantasma
            view.setAlpha(clusterAlpha);
            view.setTranslationX(storedTranslation("g", key, "x"));
            view.setTranslationY(storedTranslation("g", key, "y"));
        }
        for (java.util.Map.Entry<String, Button> entry : editableButtons.entrySet()) {
            String key = entry.getKey();
            Button button = entry.getValue();
            float scale = storedScale("b", key);
            button.setPivotX(button.getWidth() / 2f);
            button.setPivotY(button.getHeight() / 2f);
            button.setScaleX(scale);
            button.setScaleY(scale);
            float btnAlpha = Math.max(0.2f, Math.min(1f, storedAlpha("b", key)));
            if (editMode && isControlHidden(key))
                btnAlpha = Math.min(btnAlpha, 0.3f); // fantasma en editor
            button.setAlpha(btnAlpha);
            button.setTranslationX(storedTranslation("b", key, "x"));
            button.setTranslationY(storedTranslation("b", key, "y"));
        }
        if (rootView == null || rootView.getWidth() <= 0) return;
        // Primero se limita el tamaño para que quepa completo; después se
        // mueve el rectángulo visual entero dentro de la pantalla. Así
        // aumentar ya no recorta/borra parte del control.
        for (java.util.Map.Entry<String, View> entry : clusters.entrySet()) {
            capScaleToRoot(entry.getValue(),
                    clusterVisualBounds(entry.getKey(), entry.getValue()));
        }
        for (Button button : editableButtons.values())
            capScaleToRoot(button, visualBounds(button));
        for (java.util.Map.Entry<String, Button> entry : editableButtons.entrySet()) {
            View cluster = clusters.get(buttonCluster.get(entry.getKey()));
            float parentScale = cluster != null ? cluster.getScaleX() : 1f;
            clampViewToRoot(entry.getValue(), visualBounds(entry.getValue()), parentScale);
        }
        for (java.util.Map.Entry<String, View> entry : clusters.entrySet()) {
            clampViewToRoot(entry.getValue(),
                    clusterVisualBounds(entry.getKey(), entry.getValue()), 1f);
        }
        applyHiddenControls();
        updateEditorLabel();
    }

    private Button editorButton(String text, View.OnClickListener listener) {
        Button button = plainBtn(text, 52, 48);
        button.setTextSize(13);
        button.setMinWidth(dp(48));
        button.setMinHeight(dp(48));
        button.setOnClickListener(listener);
        return button;
    }

    private void buildEditorBar(FrameLayout root) {
        editorBar = new LinearLayout(this);
        editorBar.setOrientation(LinearLayout.HORIZONTAL);
        editorBar.setGravity(Gravity.CENTER_VERTICAL);
        editorBar.setPadding(dp(6), dp(4), dp(6), dp(4));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(theme.controlBgArgb(225));
        bg.setCornerRadius(dp(14));
        bg.setStroke(dp(1), theme.accentArgb(220));
        editorBar.setBackground(bg);
        editorBar.setClipChildren(false);
        editorBar.setClipToPadding(false);
        editorBar.setVisibility(View.VISIBLE);

        editorLabel = new TextView(this);
        editorLabel.setTextColor(Color.WHITE);
        editorLabel.setTextSize(13);
        editorLabel.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        editorLabel.setPadding(dp(6), 0, dp(6), 0);
        editorLabel.setLineSpacing(0, 1.12f);
        editorBar.addView(editorLabel, new LinearLayout.LayoutParams(
                dp(170), LinearLayout.LayoutParams.WRAP_CONTENT));

        editorModeBtn = editorButton("Grupo", v -> {
            editIndividual = !editIndividual;
            prefs.edit().putBoolean("ctrl_edit_individual", editIndividual).apply();
            if (editIndividual && clusters.containsKey(selectedControl)) {
                for (java.util.Map.Entry<String, String> e : buttonCluster.entrySet())
                    if (selectedControl.equals(e.getValue())) {
                        selectedControl = e.getKey();
                        break;
                    }
            } else if (!editIndividual && buttonCluster.containsKey(selectedControl)) {
                selectedControl = buttonCluster.get(selectedControl);
            }
            updateEditorLabel();
            highlightSelectedControl();
        });
        editorBar.addView(editorModeBtn);
        editorBar.addView(editorButton("−", v -> resizeSelected(0.9f)));
        editorBar.addView(editorButton("+", v -> resizeSelected(1.11f)));
        editorBar.addView(editorButton("◐", v -> cycleSelectedAlpha()));
        editorProfileBtn = editorButton("P1", v -> {
            ctrlProfile = ctrlProfile >= 3 ? 1 : ctrlProfile + 1;
            prefs.edit().putInt("ctrl_profile", ctrlProfile).apply();
            applyControlLayout();
            highlightSelectedControl();
        });
        editorBar.addView(editorProfileBtn);
        editorHideBtn = editorButton("👁", v -> showHideShowDialog(null));
        editorHideBtn.setContentDescription("Ocultar o mostrar botones");
        editorBar.addView(editorHideBtn);
        editorBar.addView(editorButton("↩", v -> resetSelectedControl()));
        editorBar.addView(editorButton("✓", v -> finishEdit()));

        editorScroll = new android.widget.HorizontalScrollView(this);
        editorScroll.setHorizontalScrollBarEnabled(false);
        editorScroll.setClipChildren(false);
        editorScroll.setClipToPadding(false);
        editorScroll.setVisibility(View.GONE);
        editorBar.setVisibility(View.VISIBLE);
        editorScroll.addView(editorBar, new android.widget.HorizontalScrollView.LayoutParams(
                android.widget.HorizontalScrollView.LayoutParams.WRAP_CONTENT,
                android.widget.HorizontalScrollView.LayoutParams.WRAP_CONTENT));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.topMargin = dp(58);
        lp.leftMargin = dp(6);
        lp.rightMargin = dp(6);
        root.addView(editorScroll, lp);
    }

    private String selectedKind() {
        return editIndividual ? "b" : "g";
    }

    private View selectedView() {
        if (editIndividual) {
            Button button = editableButtons.get(selectedControl);
            if (button != null) return button;
        }
        View cluster = clusters.get(selectedControl);
        if (cluster != null) return cluster;
        String clusterKey = buttonCluster.get(selectedControl);
        return clusterKey != null ? clusters.get(clusterKey) : null;
    }

    private void updateEditorLabel() {
        if (editorLabel == null) return;
        String label = controlLabels.get(selectedControl);
        if (label == null) label = selectedControl;
        View view = selectedView();
        float scale = view != null ? view.getScaleX() : 1f;
        if (!editIndividual) scale /= Math.max(0.01f, globalCtrlScale());
        boolean selHidden = isControlHidden(selectedControl);
        editorLabel.setText((editIndividual ? "Botón: " : "Grupo: ") + label
                + (selHidden ? " 🙈 oculto" : "")
                + " · " + Math.round(scale * 100) + "% · "
                + (orientKey().equals("land") ? "horizontal" : "vertical"));
        if (editorModeBtn != null)
            editorModeBtn.setText(editIndividual ? "Botón" : "Grupo");
        if (editorProfileBtn != null)
            editorProfileBtn.setText("P" + ctrlProfile);
    }

    private void highlightSelectedControl() {
        for (View view : clusters.values()) view.setForeground(null);
        for (Button button : editableButtons.values()) button.setForeground(null);
        if (!editMode) return;
        View view = selectedView();
        if (view == null) return;
        GradientDrawable outline = new GradientDrawable();
        outline.setColor(Color.TRANSPARENT);
        outline.setCornerRadius(dp(14));
        outline.setStroke(dp(3), theme.accentSoft);
        view.setForeground(outline);
        ViewParent parent = view.getParent();
        if (parent instanceof ViewGroup) ((ViewGroup) parent).bringChildToFront(view);
        if (editorScroll != null) editorScroll.bringToFront();
        updateEditorLabel();
    }

    private void startControlEdit() {
        editMode = true;
        // v2.31: pausar de verdad al editar (antes el diálogo se
        // cerraba antes de activar editMode y el juego seguía).
        paused = true;
        clearInputs();
        if (selectedControl == null || selectedView() == null)
            selectedControl = editIndividual ? "btn_up" : "dpad";
        if (editorScroll != null) {
            editorScroll.setVisibility(View.VISIBLE);
            editorScroll.bringToFront();
        }
        applyControlLayout();
        applyHiddenControls();
        highlightSelectedControl();
        toast("Arrastra a cualquier punto · pellizca tamaño · 👁 ocultar/mostrar · ✓ terminar");
    }

    private void resizeSelected(float factor) {
        View view = selectedView();
        if (view == null) return;
        String kind = selectedKind();
        float current = storedScale(kind, selectedControl);
        float next = Math.max(0.4f, Math.min(3f, current * factor));
        prefs.edit().putFloat(ctrlPrefix() + kind + "_" + selectedControl + "_s", next)
                .apply();
        applyControlLayout();
        // Guardar la posición ya limitada: el botón completo queda dentro.
        saveControlTransform(kind, selectedControl, view);
        highlightSelectedControl();
    }

    private void cycleSelectedAlpha() {
        String kind = selectedKind();
        float current = storedAlpha(kind, selectedControl);
        float next = current > 0.9f ? 0.85f
                : current > 0.75f ? 0.7f
                : current > 0.6f ? 0.55f
                : current > 0.45f ? 0.4f : 1f;
        prefs.edit().putFloat(ctrlPrefix() + kind + "_" + selectedControl + "_a", next)
                .apply();
        applyControlLayout();
        highlightSelectedControl();
        toast("Opacidad " + Math.round(next * 100) + "%");
    }

    private void resetSelectedControl() {
        String kind = selectedKind();
        SharedPreferences.Editor editor = prefs.edit();
        for (String suffix : new String[]{"_x", "_y", "_s", "_a"})
            editor.remove(ctrlPrefix() + kind + "_" + selectedControl + suffix);
        if (ctrlProfile == 1 && kind.equals("g")) {
            editor.remove("ctrl_" + orientKey() + "_" + selectedControl + "_x");
            editor.remove("ctrl_" + orientKey() + "_" + selectedControl + "_y");
        }
        editor.remove(hidePrefKey(selectedControl));
        editor.apply();
        applyControlLayout();
        applyHiddenControls();
        highlightSelectedControl();
        toast("Restablecido y visible: " + controlLabels.get(selectedControl));
    }

    private void resetCurrentControlProfile() {
        String prefix = ctrlPrefix();
        SharedPreferences.Editor editor = prefs.edit();
        for (String key : prefs.getAll().keySet())
            if (key.startsWith(prefix)) editor.remove(key);
        if (ctrlProfile == 1) {
            editor.remove("ctrl_scale").remove("ctrl_alpha");
            for (String key : prefs.getAll().keySet())
                if (key.startsWith("ctrl_" + orientKey() + "_")) editor.remove(key);
            ctrlScale = 1;
            ctrlAlpha = 1f;
        }
        editor.apply();
        applyControlLayout();
        highlightSelectedControl();
    }

    // Raíz que entrega toques a botones aunque estén movidos/escalados
    // fuera de su contenedor original. Sin esto Android deja de tocarlos
    // al salir de la barra superior/inferior. Multitouch: cada dedo se
    // asigna a su botón; en editor, dos dedos del mismo grupo/botón
    // hacen pellizco para cambiar tamaño.
    private class ControlRoot extends FrameLayout {
        private final java.util.Map<Integer, String> pointerButtons =
                new java.util.HashMap<>();

        ControlRoot(Context context) {
            super(context);
            setMotionEventSplittingEnabled(true);
            setClipChildren(false);
            setClipToPadding(false);
        }

        void clearPointers() { pointerButtons.clear(); }

        private boolean isGameButton(String key) {
            return key != null && !"btn_menu".equals(key)
                    && !"btn_macro".equals(key);
        }

        private String hitButton(float x, float y) {
            java.util.List<String> keys =
                    new java.util.ArrayList<>(editableButtons.keySet());
            // El seleccionado y los de arriba se prueban primero.
            java.util.Collections.reverse(keys);
            if (editableButtons.containsKey(selectedControl)) {
                keys.remove(selectedControl);
                keys.add(0, selectedControl);
            }
            for (String key : keys) {
                Button button = editableButtons.get(key);
                if (button == null || button.getVisibility() != View.VISIBLE) continue;
                if (visualBounds(button).contains(Math.round(x), Math.round(y)))
                    return key;
            }
            // v2.12 área táctil mínima de 48 dp: si el usuario achicó un
            // control por debajo de 48 dp, el toque sigue contando en un
            // cuadrado de 48 dp centrado en el botón. Entre vecinos que
            // se solapan gana el centro más cercano, no el orden de lista,
            // para no robarle el toque a la cruceta/ABXY de al lado.
            int minTouch = dp(48);
            String best = null;
            double bestDist = Double.MAX_VALUE;
            for (String key : keys) {
                Button button = editableButtons.get(key);
                if (button == null || button.getVisibility() != View.VISIBLE) continue;
                Rect b = visualBounds(button);
                if (b.width() >= minTouch && b.height() >= minTouch) continue;
                float cx = b.exactCenterX(), cy = b.exactCenterY();
                float halfW = Math.max(b.width(), minTouch) / 2f;
                float halfH = Math.max(b.height(), minTouch) / 2f;
                if (Math.abs(x - cx) > halfW || Math.abs(y - cy) > halfH)
                    continue;
                double dist = (x - cx) * (x - cx) + (y - cy) * (y - cy);
                if (dist < bestDist) { bestDist = dist; best = key; }
            }
            return best;
        }

        private boolean insideEditorBar(float x, float y) {
            return editMode && editorScroll != null
                    && editorScroll.getVisibility() == View.VISIBLE
                    && x >= editorScroll.getLeft() && x <= editorScroll.getRight()
                    && y >= editorScroll.getTop() && y <= editorScroll.getBottom();
        }

        private MotionEvent synthesize(MotionEvent source,
                                       java.util.List<Integer> pointerIds,
                                       int action) {
            int count = pointerIds.size();
            MotionEvent.PointerProperties[] props =
                    new MotionEvent.PointerProperties[count];
            MotionEvent.PointerCoords[] coords =
                    new MotionEvent.PointerCoords[count];
            for (int i = 0; i < count; i++) {
                int index = source.findPointerIndex(pointerIds.get(i));
                if (index < 0) index = 0;
                props[i] = new MotionEvent.PointerProperties();
                source.getPointerProperties(index, props[i]);
                coords[i] = new MotionEvent.PointerCoords();
                source.getPointerCoords(index, coords[i]);
            }
            return MotionEvent.obtain(source.getDownTime(), source.getEventTime(),
                    action, count, props, coords, source.getMetaState(),
                    source.getButtonState(), source.getXPrecision(),
                    source.getYPrecision(), source.getDeviceId(),
                    source.getEdgeFlags(), source.getSource(), source.getFlags());
        }

        private boolean deliver(MotionEvent source, String buttonKey,
                                java.util.List<Integer> pointerIds, int action) {
            Button button = editableButtons.get(buttonKey);
            if (button == null || pointerIds.isEmpty()) return false;
            MotionEvent event = synthesize(source, pointerIds, action);
            // Coordenadas locales para que Button reconozca el toque/clic
            // aunque esté movido a cualquier punto; el editor reconstruye
            // la posición en raíz sumando el rectángulo visual.
            Rect bounds = visualBounds(button);
            event.offsetLocation(-bounds.left, -bounds.top);
            if (!editMode && event.getPointerCount() > 0) {
                // Toque en el área expandida de 48 dp: se lleva dentro del
                // botón para que también cuente como clic (menú/macro),
                // no solo como pulsación. Editando no se toca: el arrastre
                // necesita la posición real.
                float lx = event.getX(0), ly = event.getY(0);
                float cx = Math.max(0f, Math.min(button.getWidth() - 1f, lx));
                float cy = Math.max(0f, Math.min(button.getHeight() - 1f, ly));
                if (cx != lx || cy != ly) event.offsetLocation(cx - lx, cy - ly);
            }
            try {
                return button.dispatchTouchEvent(event);
            } finally {
                event.recycle();
            }
        }

        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            if (screenEditMode) return super.dispatchTouchEvent(event);
            int action = event.getActionMasked();
            int actionIndex = event.getActionIndex();
            int actionPointer = event.getPointerId(actionIndex);

            if (action == MotionEvent.ACTION_DOWN
                    || action == MotionEvent.ACTION_POINTER_DOWN) {
                if (insideEditorBar(event.getX(actionIndex), event.getY(actionIndex)))
                    return super.dispatchTouchEvent(event);
                String hit = hitButton(event.getX(actionIndex), event.getY(actionIndex));
                if (hit == null) {
                    // v2.24: un pointerId reutilizado tras un diálogo no
                    // debe heredar el botón viejo y tragarse el stylus.
                    pointerButtons.remove(actionPointer);
                    return super.dispatchTouchEvent(event);
                }
                pointerButtons.put(actionPointer, hit);
            } else if (!pointerButtons.containsKey(actionPointer)
                    && action != MotionEvent.ACTION_MOVE) {
                return super.dispatchTouchEvent(event);
            }

            // v2.24: deslizar el dedo de un botón de juego a otro (p. ej.
            // cruceta o A -> B) transfiere la pulsación en vez de dejar
            // el primero pegado y el segundo sin pulsar. Menú y macro no
            // participan: son clics, no botones mantenidos.
            if (action == MotionEvent.ACTION_MOVE && !editMode) {
                for (int i = 0; i < event.getPointerCount(); i++) {
                    int pointerId = event.getPointerId(i);
                    String oldKey = pointerButtons.get(pointerId);
                    if (!isGameButton(oldKey)) continue;
                    String hit = hitButton(event.getX(i), event.getY(i));
                    if (hit == null || hit.equals(oldKey)
                            || !isGameButton(hit)) continue;
                    java.util.List<Integer> one =
                            java.util.Collections.singletonList(pointerId);
                    deliver(event, oldKey, one, MotionEvent.ACTION_CANCEL);
                    pointerButtons.put(pointerId, hit);
                    deliver(event, hit, one, MotionEvent.ACTION_DOWN);
                }
            }

            // Agrupar dedos: jugando, por botón; editando grupo, por grupo
            // para que el pellizco funcione con dos botones del mismo grupo.
            java.util.Map<String, java.util.List<Integer>> groups =
                    new java.util.LinkedHashMap<>();
            for (int i = 0; i < event.getPointerCount(); i++) {
                int pointerId = event.getPointerId(i);
                String buttonKey = pointerButtons.get(pointerId);
                if (buttonKey == null) continue;
                String groupKey = editMode && !editIndividual
                        ? buttonCluster.get(buttonKey) : buttonKey;
                if (groupKey == null) groupKey = buttonKey;
                java.util.List<Integer> ids = groups.get(groupKey);
                if (ids == null) {
                    ids = new java.util.ArrayList<>();
                    groups.put(groupKey, ids);
                }
                ids.add(pointerId);
            }
            if (groups.isEmpty()) return super.dispatchTouchEvent(event);

            boolean handled = false;
            for (java.util.Map.Entry<String, java.util.List<Integer>> entry
                    : groups.entrySet()) {
                java.util.List<Integer> ids = entry.getValue();
                String deliverKey = editMode && !editIndividual
                        ? pointerButtons.get(ids.get(0)) : entry.getKey();
                int deliverAction;
                if (action == MotionEvent.ACTION_MOVE) {
                    deliverAction = MotionEvent.ACTION_MOVE;
                } else if (action == MotionEvent.ACTION_CANCEL) {
                    deliverAction = MotionEvent.ACTION_CANCEL;
                } else if (ids.contains(actionPointer)) {
                    int localIndex = ids.indexOf(actionPointer);
                    if (action == MotionEvent.ACTION_DOWN
                            || action == MotionEvent.ACTION_POINTER_DOWN) {
                        deliverAction = ids.size() == 1
                                ? MotionEvent.ACTION_DOWN
                                : MotionEvent.ACTION_POINTER_DOWN
                                        | (localIndex << MotionEvent.ACTION_POINTER_INDEX_SHIFT);
                    } else {
                        deliverAction = ids.size() == 1
                                ? MotionEvent.ACTION_UP
                                : MotionEvent.ACTION_POINTER_UP
                                        | (localIndex << MotionEvent.ACTION_POINTER_INDEX_SHIFT);
                    }
                } else {
                    // Otro grupo recibió el dedo nuevo/levantado: este sigue
                    // en movimiento sin saltos.
                    deliverAction = MotionEvent.ACTION_MOVE;
                }
                handled |= deliver(event, deliverKey, ids, deliverAction);
            }

            if (action == MotionEvent.ACTION_UP
                    || action == MotionEvent.ACTION_CANCEL) {
                pointerButtons.clear();
            } else if (action == MotionEvent.ACTION_POINTER_UP) {
                pointerButtons.remove(actionPointer);
            }
            return handled || true;
        }
    }

    // ---- Entrada combinada (táctil + mando + ejes + macro + mic real) ----
    private void setHeld(boolean[] source, int id, boolean pressed) {
        if (id < 0 || id >= 16) return;
        source[id] = pressed;
        applyButton(id);
    }

    private boolean anyHeld(int id) {
        return heldTouch[id] || heldPad[id] || heldAxis[id] || heldMacro[id]
                || heldStick[id]
                || (id == MIC && micNoise);
    }

    private void applyButton(int id) {
        boolean held = anyHeld(id);
        boolean was = effectiveBtn[id];
        effectiveBtn[id] = held;
        boolean nativePressed = held;
        if ((id == A && turboA) || (id == B && turboB))
            nativePressed = held && turboPhase;
        Native.setButton(id, nativePressed);
        if (id == SWAP && held && !was) {
            swappedScreens = !swappedScreens;
            if (gameView != null) gameView.postInvalidate();
        }
    }

    private void clearInputs() {
        macroCancel = true;
        for (int id = 0; id < 16; id++) {
            heldTouch[id] = heldPad[id] = heldAxis[id] = heldMacro[id]
                    = heldStick[id] = false;
            effectiveBtn[id] = false;
            touchCount[id] = 0;
            Native.setButton(id, false);
        }
        micNoise = false;
        analogRx = analogRy = 0;
        Native.setAnalogRight(0, 0);
        Native.setAnalogLeft(0, 0);
        for (Button b : controlButtons) b.setPressed(false);
        for (Button b : editableButtons.values()) b.setPressed(false);
        // v2.24: sin esto, levantar el dedo dentro de un diálogo dejaba
        // el pointerId asignado al botón viejo y el siguiente toque en
        // la pantalla táctil perdía MOVE/UP (stylus pegado).
        if (controlRoot != null) controlRoot.clearPointers();
        analogPointer = -1;
        if (analogKnob != null) {
            analogKnob.setTranslationX(0);
            analogKnob.setTranslationY(0);
        }
        Native.setTouch(false, 0, 0);
        padTouching = false;
        if (gameView != null) {
            gameView.touchPointer = -1;
            gameView.fingerX = -1;
            gameView.fingerY = -1;
        }
    }

    private void vibratePress() {
        if (!vibrationOn) return;
        long now = System.currentTimeMillis();
        if (now - lastVibrateMs < 60) return;
        lastVibrateMs = now;
        try {
            Vibrator v = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
            if (v == null || !v.hasVibrator()) return;
            if (Build.VERSION.SDK_INT >= 26)
                v.vibrate(VibrationEffect.createOneShot(15, 80));
            else
                v.vibrate(15);
        } catch (Exception ignored) {}
    }

    private void updateKeepScreenOn() {
        if (running && !paused && !settingsOpen)
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private float dragStartRawX, dragStartRawY, dragStartTx, dragStartTy;
    private float pinchStartDist, pinchStartScale, pinchLastCenterX, pinchLastCenterY;
    private boolean editPinching = false;

    private boolean handleEditTouch(String buttonKey, String clusterKey,
                                    Button source, MotionEvent event) {
        String kind = selectedKind();
        String key = editIndividual ? buttonKey : clusterKey;
        View target = editIndividual ? source : clusters.get(clusterKey);
        if (target == null) target = source;
        int action = event.getActionMasked();
        Rect sourceBounds = visualBounds(source);
        java.util.function.IntToDoubleFunction rootX =
                index -> event.getX(index) + sourceBounds.left;
        java.util.function.IntToDoubleFunction rootY =
                index -> event.getY(index) + sourceBounds.top;

        if (action == MotionEvent.ACTION_DOWN) {
            selectedControl = key;
            editPinching = false;
            dragStartRawX = (float) rootX.applyAsDouble(0);
            dragStartRawY = (float) rootY.applyAsDouble(0);
            dragStartTx = target.getTranslationX();
            dragStartTy = target.getTranslationY();
            highlightSelectedControl();
        } else if (action == MotionEvent.ACTION_POINTER_DOWN
                && event.getPointerCount() >= 2) {
            selectedControl = key;
            editPinching = true;
            pinchStartDist = Math.max(1f, (float) Math.hypot(
                    event.getX(0) - event.getX(1), event.getY(0) - event.getY(1)));
            pinchStartScale = storedScale(kind, key);
            pinchLastCenterX = (float) ((rootX.applyAsDouble(0)
                    + rootX.applyAsDouble(1)) / 2.0);
            pinchLastCenterY = (float) ((rootY.applyAsDouble(0)
                    + rootY.applyAsDouble(1)) / 2.0);
            highlightSelectedControl();
        } else if (action == MotionEvent.ACTION_MOVE) {
            selectedControl = key;
            if (editPinching && event.getPointerCount() >= 2) {
                float dist = Math.max(1f, (float) Math.hypot(
                        event.getX(0) - event.getX(1), event.getY(0) - event.getY(1)));
                float next = Math.max(0.4f, Math.min(3f,
                        pinchStartScale * dist / pinchStartDist));
                prefs.edit().putFloat(ctrlPrefix() + kind + "_" + key + "_s", next)
                        .apply();
                float centerX = (float) ((rootX.applyAsDouble(0)
                        + rootX.applyAsDouble(1)) / 2.0);
                float centerY = (float) ((rootY.applyAsDouble(0)
                        + rootY.applyAsDouble(1)) / 2.0);
                float parentScale = 1f;
                if (editIndividual) {
                    View cluster = clusters.get(clusterKey);
                    if (cluster != null) parentScale = cluster.getScaleX();
                }
                float divisor = Math.max(0.05f, parentScale);
                target.setTranslationX(target.getTranslationX()
                        + (centerX - pinchLastCenterX) / divisor);
                target.setTranslationY(target.getTranslationY()
                        + (centerY - pinchLastCenterY) / divisor);
                pinchLastCenterX = centerX;
                pinchLastCenterY = centerY;
                // applyControlLayout recarga traducción guardada; guardar
                // antes para no perder el desplazamiento del pellizco.
                saveControlTransform(kind, key, target);
                applyControlLayout();
            } else if (event.getPointerCount() >= 1) {
                float parentScale = 1f;
                if (editIndividual) {
                    View cluster = clusters.get(clusterKey);
                    if (cluster != null) parentScale = cluster.getScaleX();
                }
                float divisor = Math.max(0.05f, parentScale);
                target.setTranslationX(dragStartTx
                        + ((float) rootX.applyAsDouble(0) - dragStartRawX) / divisor);
                target.setTranslationY(dragStartTy
                        + ((float) rootY.applyAsDouble(0) - dragStartRawY) / divisor);
                Rect bounds = editIndividual
                        ? visualBounds(target) : clusterVisualBounds(key, target);
                clampViewToRoot(target, bounds, parentScale);
                // v2.22 snap suave: cerca del centro horizontal o de
                // los bordes seguros se pega con guía (se ve alineado
                // al mover, sin solapes raros).
                if (rootView != null && rootView.getWidth() > 0) {
                    Rect b2 = editIndividual ? visualBounds(target)
                            : clusterVisualBounds(key, target);
                    int cx = (b2.left + b2.right) / 2;
                    int mid = rootView.getWidth() / 2;
                    float div = Math.max(0.05f, parentScale);
                    if (Math.abs(cx - mid) < dp(10))
                        target.setTranslationX(target.getTranslationX()
                                + (mid - cx) / div);
                    else if (Math.abs(b2.left - safeLeft - dp(6)) < dp(10))
                        target.setTranslationX(target.getTranslationX()
                                + (safeLeft + dp(6) - b2.left) / div);
                    else if (Math.abs(b2.right - (rootView.getWidth()
                            - safeRight - dp(6))) < dp(10))
                        target.setTranslationX(target.getTranslationX()
                                + (rootView.getWidth() - safeRight - dp(6)
                                - b2.right) / div);
                }
                updateEditorLabel();
            }
        } else if (action == MotionEvent.ACTION_POINTER_UP) {
            saveControlTransform(kind, key, target);
            applyControlLayout();
            editPinching = false;
            // Reanclar al dedo que queda para que no salte.
            int remaining = event.getActionIndex() == 0 && event.getPointerCount() > 1
                    ? 1 : 0;
            if (remaining < event.getPointerCount()) {
                dragStartRawX = (float) rootX.applyAsDouble(remaining);
                dragStartRawY = (float) rootY.applyAsDouble(remaining);
                dragStartTx = target.getTranslationX();
                dragStartTy = target.getTranslationY();
            }
            highlightSelectedControl();
        } else if (action == MotionEvent.ACTION_UP
                || action == MotionEvent.ACTION_CANCEL) {
            saveControlTransform(kind, key, target);
            applyControlLayout();
            editPinching = false;
            highlightSelectedControl();
        }
        return true;
    }

    private void finishEdit() {
        boolean wasScreen = screenEditMode;
        editMode = false;
        screenEditMode = false;
        if (editorScroll != null) editorScroll.setVisibility(View.GONE);
        highlightSelectedControl();
        applyControlLayout();
        applyHiddenControls();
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
        String[] names = {"top", "bottom"};
        boolean v23 = prefs.getBoolean(gamePrefix + "screen_" + o + "_v23", false);
        for (int i = 0; i < 2; i++) {
            String k = gamePrefix + "screen_" + o + "_" + names[i] + "_";
            String old = "screen_" + o + "_" + names[i] + "_";
            if (v23) {
                screenOffX[i] = prefs.getFloat(k + "x", 0f);
                screenOffY[i] = prefs.getFloat(k + "y", 0f);
                screenScale[i] = prefs.getFloat(k + "scale", 1f);
            } else if (o.equals("land")) {
                // v2.3: la base horizontal ahora es lado a lado llenando el
                // ancho; las escalas viejas (tope 180%) ya no significan lo
                // mismo, se arranca en 100% = cada pantalla media pantalla.
                screenOffX[i] = 0f; screenOffY[i] = 0f; screenScale[i] = 1f;
            } else {
                screenOffX[i] = prefs.getFloat(old + "x",
                        prefs.getFloat("screen_" + o + "_x", 0f));
                screenOffY[i] = prefs.getFloat(old + "y",
                        prefs.getFloat("screen_" + o + "_y", 0f));
                screenScale[i] = prefs.getFloat(old + "scale",
                        prefs.getFloat("screen_" + o + "_scale", 1f));
            }
            if (!(screenScale[i] >= 0.4f)) screenScale[i] = 1f;
            if (screenScale[i] > 4f) screenScale[i] = 4f;
            // v2.32: una pantalla con desplazamiento corrupto volvía sola.
            screenOffX[i] = PrefSanitize.clampOffset(screenOffX[i]);
            screenOffY[i] = PrefSanitize.clampOffset(screenOffY[i]);
        }
        if (!v23) saveScreenLayout();
    }

    private void saveScreenLayout() {
        String o = orientKey();
        String[] names = {"top", "bottom"};
        SharedPreferences.Editor e = prefs.edit();
        for (int i = 0; i < 2; i++) {
            String k = gamePrefix + "screen_" + o + "_" + names[i] + "_";
            e.putFloat(k + "x", screenOffX[i])
                    .putFloat(k + "y", screenOffY[i])
                    .putFloat(k + "scale", screenScale[i]);
        }
        e.putBoolean(gamePrefix + "screen_" + o + "_v23", true);
        e.apply();
    }

    @Override public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        loadScreenLayout();
        hideSystemBars();
        if (rootView != null) rootView.requestApplyInsets();
        if (rootView != null) rootView.post(() -> {
            applyControlLayout();
            highlightSelectedControl();
        });
        if (gameView != null) gameView.postInvalidate();
    }

    // ---- Mando físico remapeable + analógicos ----
    private static final String[] PAD_ACTIONS = {
            "a", "b", "x", "y", "l", "r", "up", "down", "left", "right",
            "start", "select", "mic", "swap", "lid", "touch",
            "rewind2", "rewind10", "screenshot", "gif", "speed", "menu", "macro"};
    private static final String[] PAD_ACTION_LABELS = {
            "A", "B", "X", "Y", "L", "R", "Cruceta ↑", "Cruceta ↓", "Cruceta ←", "Cruceta →",
            "START", "SELECT", "Micrófono", "Swap pantallas", "Tapa", "Touch (stylus)",
            "Rebobinar 2 s", "Rebobinar 10 s", "Captura PNG", "GIF 5 s",
            "Velocidad", "Ajustes", "Macro"};

    private int padActionButtonId(String action) {
        switch (action) {
            case "a": return A; case "b": return B; case "x": return X; case "y": return Y;
            case "l": return L; case "r": return R;
            case "up": return UP; case "down": return DOWN;
            case "left": return LEFT; case "right": return RIGHT;
            case "start": return START; case "select": return SELECT;
            case "mic": return MIC; case "swap": return SWAP;
            case "lid": return LID; case "touch": return TOUCHBTN;
            default: return -1;
        }
    }

    private int defaultPadKey(String action) {
        // gamepad_swap intercambia A/B y X/Y (posición Nintendo <-> Xbox)
        // solo en el mapeo por defecto; un remapeo manual manda.
        String a = action;
        if (gamepadSwap) {
            if (a.equals("a")) a = "b"; else if (a.equals("b")) a = "a";
            else if (a.equals("x")) a = "y"; else if (a.equals("y")) a = "x";
        }
        switch (a) {
            case "a": return KeyEvent.KEYCODE_BUTTON_A;
            case "b": return KeyEvent.KEYCODE_BUTTON_B;
            case "x": return KeyEvent.KEYCODE_BUTTON_X;
            case "y": return KeyEvent.KEYCODE_BUTTON_Y;
            case "l": return KeyEvent.KEYCODE_BUTTON_L1;
            case "r": return KeyEvent.KEYCODE_BUTTON_R1;
            case "up": return KeyEvent.KEYCODE_DPAD_UP;
            case "down": return KeyEvent.KEYCODE_DPAD_DOWN;
            case "left": return KeyEvent.KEYCODE_DPAD_LEFT;
            case "right": return KeyEvent.KEYCODE_DPAD_RIGHT;
            case "start": return KeyEvent.KEYCODE_BUTTON_START;
            case "select": return KeyEvent.KEYCODE_BUTTON_SELECT;
            case "mic": return KeyEvent.KEYCODE_BUTTON_L2;
            case "swap": return KeyEvent.KEYCODE_BUTTON_R2;
            case "lid": return KeyEvent.KEYCODE_BUTTON_THUMBL;
            case "touch": return KeyEvent.KEYCODE_BUTTON_THUMBR;
            case "menu": return KeyEvent.KEYCODE_BUTTON_MODE;
            default: return 0;
        }
    }

    private int padKeyFor(String action) {
        int custom = prefs.getInt(gamePrefix + "keymap_" + action, 0);
        if (custom == -1) return 0; // borrado a propósito
        if (custom != 0) return custom;
        return defaultPadKey(action);
    }

    private String padActionForKey(int keyCode) {
        for (String action : PAD_ACTIONS)
            if (padKeyFor(action) == keyCode && keyCode != 0) return action;
        return null;
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        if (remapCaptureAction != null && e.getAction() == KeyEvent.ACTION_DOWN) {
            String action = remapCaptureAction;
            remapCaptureAction = null;
            if (remapDialog != null) remapDialog.dismiss();
            if (code == KeyEvent.KEYCODE_BACK) {
                toast("Remapeo cancelado");
            } else if (code == KeyEvent.KEYCODE_DEL
                    || code == KeyEvent.KEYCODE_FORWARD_DEL) {
                prefs.edit().putInt(gamePrefix + "keymap_" + action, -1).apply();
                toast("Tecla borrada para " + action);
            } else {
                prefs.edit().putInt(gamePrefix + "keymap_" + action, code).apply();
                toast(action + " → " + KeyEvent.keyCodeToString(code));
            }
            return true;
        }
        String action = padActionForKey(code);
        if (action == null) return super.dispatchKeyEvent(e);
        int btnId = padActionButtonId(action);
        if (btnId >= 0) {
            if (e.getAction() == KeyEvent.ACTION_DOWN) {
                if (e.getRepeatCount() == 0) vibratePress();
                setHeld(heldPad, btnId, true);
            } else if (e.getAction() == KeyEvent.ACTION_UP) {
                setHeld(heldPad, btnId, false);
            }
            return true;
        }
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
            switch (action) {
                case "rewind2": rewindSeconds(2); break;
                case "rewind10": rewindSeconds(10); break;
                case "screenshot": captureScreenshot(); break;
                case "gif": startGif(); break;
                case "speed": cycleSpeed(); break;
                case "menu": if (!settingsOpen) showSettings(); break;
                case "macro": runMacro(); break;
            }
        }
        return true;
    }

    @Override public boolean onGenericMotionEvent(MotionEvent e) {
        int source = e.getSource();
        if ((source & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
                || (source & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD) {
            float lx = e.getAxisValue(MotionEvent.AXIS_X);
            float ly = e.getAxisValue(MotionEvent.AXIS_Y);
            float rx = e.getAxisValue(MotionEvent.AXIS_Z);
            float ry = e.getAxisValue(MotionEvent.AXIS_RZ);
            float hatX = e.getAxisValue(MotionEvent.AXIS_HAT_X);
            float hatY = e.getAxisValue(MotionEvent.AXIS_HAT_Y);
            float lt = Math.max(e.getAxisValue(MotionEvent.AXIS_LTRIGGER),
                    e.getAxisValue(MotionEvent.AXIS_BRAKE));
            float rt = Math.max(e.getAxisValue(MotionEvent.AXIS_RTRIGGER),
                    e.getAxisValue(MotionEvent.AXIS_GAS));
            // Analógico izquierdo = cruceta (con zona muerta).
            setHeld(heldAxis, LEFT, lx < -0.4f || hatX < -0.5f);
            setHeld(heldAxis, RIGHT, lx > 0.4f || hatX > 0.5f);
            setHeld(heldAxis, UP, ly < -0.4f || hatY < -0.5f);
            setHeld(heldAxis, DOWN, ly > 0.4f || hatY > 0.5f);
            // Gatillos analógicos: L2 micrófono, R2 swap.
            setHeld(heldAxis, MIC, lt > 0.5f);
            setHeld(heldAxis, SWAP, rt > 0.5f);
            // Analógico derecho: al núcleo y mueve el stylus virtual.
            analogRx = Math.abs(rx) < 0.15f ? 0 : rx;
            analogRy = Math.abs(ry) < 0.15f ? 0 : ry;
            Native.setAnalogRight(Math.round(analogRx * 32767),
                    Math.round(analogRy * 32767));
            Native.setAnalogLeft(Math.round(lx * 32767), Math.round(ly * 32767));
            if (analogRx != 0 || analogRy != 0) padStylusVisible = true;
            return true;
        }
        return super.onGenericMotionEvent(e);
    }

    // Coordenadas libretro (sobre todo el frame) desde la pantalla táctil
    // en fracciones 0..1, según modo y swap.
    private int[] touchFrameCoords(float fx, float fy) {
        float frameFx, frameFy;
        int mode = screenMode;
        if (mode == 0) {
            int bottomHalf = bottomHalfIndex();
            frameFx = fx;
            frameFy = bottomHalf * 0.5f + fy / 2f;
        } else {
            int eff = mode;
            if (swappedScreens) {
                if (mode == 1) eff = -1;      // Right/Left: táctil a la izquierda
                else if (mode == 2) eff = 3;
                else if (mode == 3) eff = 2;
                else if (mode == 4) eff = 5;
                else if (mode == 5) eff = 4;
            }
            switch (eff) {
                case 1: frameFx = 0.5f + fx / 2f; frameFy = fy; break;
                case -1: frameFx = fx / 2f; frameFy = fy; break;
                case 4: // híbrido superior: táctil pequeña abajo-derecha
                    frameFx = (513f + fx * 256f) / 772f;
                    frameFy = (192f + fy * 192f) / 384f;
                    break;
                case 5: // híbrido inferior: táctil grande a la izquierda
                    frameFx = (fx * 512f) / 772f;
                    frameFy = fy;
                    break;
                default: frameFx = fx; frameFy = fy; break; // solo inferior/superior
            }
        }
        int px = clampAxis((int) (frameFx * 65534 - 32767));
        int py = clampAxis((int) (frameFy * 65534 - 32767));
        return new int[]{px, py};
    }

    private int bottomHalfIndex() {
        // Mitad del frame (0/1) donde está la pantalla inferior en modo 0.
        int topHalf = layoutMode == 0 ? 0 : 1;
        if (swappedScreens) topHalf = 1 - topHalf;
        return 1 - topHalf;
    }

    private int clampAxis(int v) { return Math.max(-32767, Math.min(32767, v)); }

    // ---- Macro: "A:100;UP+A:200;WAIT:500" ----
    private int macroButtonId(String name) {
        switch (name.trim().toUpperCase(Locale.US)) {
            case "A": return A; case "B": return B; case "X": return X; case "Y": return Y;
            case "L": return L; case "R": return R;
            case "UP": return UP; case "DOWN": return DOWN;
            case "LEFT": return LEFT; case "RIGHT": return RIGHT;
            case "START": return START; case "SELECT": return SELECT;
            case "MIC": return MIC; case "SWAP": return SWAP; case "LID": return LID;
            default: return -1;
        }
    }

    private String macroHeldNames() {
        String[] names = {"B", "Y", "SELECT", "START", "UP", "DOWN", "LEFT", "RIGHT",
                "A", "X", "L", "R", "MIC", "SWAP", "LID", ""};
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 15; i++) {
            if (heldTouch[i]) {
                if (sb.length() > 0) sb.append('+');
                sb.append(names[i]);
            }
        }
        return sb.length() == 0 ? "WAIT" : sb.toString();
    }

    private void macroRecordChange() {
        long now = System.currentTimeMillis();
        long dur = Math.max(30, Math.min(10000, now - macroRecordLastMs));
        if (macroRecordBuf.length() > 0) macroRecordBuf.append(';');
        macroRecordBuf.append(macroRecordHeld).append(':').append(dur);
        macroRecordHeld = macroHeldNames();
        macroRecordLastMs = now;
    }

    private void startMacroRecord() {
        macroRecording = true;
        macroRecordBuf.setLength(0);
        macroRecordHeld = macroHeldNames();
        macroRecordLastMs = System.currentTimeMillis();
        toast("Grabando macro: pulsa botones táctiles y toca M▶ para terminar");
    }

    private void stopMacroRecord() {
        if (!macroRecording) return;
        macroRecordChange();
        macroRecording = false;
        macroPref = macroRecordBuf.toString();
        prefs.edit().putString(gamePrefix + "macro", macroPref).apply();
        toast("Macro grabada: " + macroPref);
    }

    private void runMacro() {
        if (macroRunning) { macroCancel = true; return; }
        if (settingsOpen) {
            toast("Cierra los ajustes y toca M▶ para ejecutar la macro");
            return;
        }
        String macro = macroPref == null ? "" : macroPref.trim();
        if (macro.isEmpty()) {
            toast("No hay macro: grábala o edítala en Ajustes → Macro");
            return;
        }
        macroRunning = true;
        macroCancel = false;
        new Thread(() -> {
            try {
                String[] steps = macro.split(";");
                int count = 0;
                for (String step : steps) {
                    if (macroCancel || !running || count++ > 200) break;
                    String[] parts = step.trim().split(":");
                    if (parts.length != 2) continue;
                    long ms;
                    try { ms = Long.parseLong(parts[1].trim()); }
                    catch (Exception ex) { continue; }
                    ms = Math.max(10, Math.min(10000, ms));
                    boolean[] want = new boolean[16];
                    if (!parts[0].trim().equalsIgnoreCase("WAIT")) {
                        for (String name : parts[0].split("\\+")) {
                            int id = macroButtonId(name);
                            if (id >= 0) want[id] = true;
                        }
                    }
                    for (int i = 0; i < 16; i++)
                        if (heldMacro[i] != want[i]) setHeld(heldMacro, i, want[i]);
                    Thread.sleep(ms);
                }
            } catch (InterruptedException ignored) {
            } finally {
                for (int i = 0; i < 16; i++)
                    if (heldMacro[i]) setHeld(heldMacro, i, false);
                macroRunning = false;
            }
        }, "macro").start();
    }

    // ---- Micrófono real: soplido o voz PCM (v2.11) ----
    // Modo soplido: detecta volumen y activa el ruido Blow/White (L2).
    // Modo voz: PCM mono 44.1 kHz del teléfono entra de verdad al
    // MicInputFrame del núcleo (parche ORANGE_DS_MIC_PCM en build.sh);
    // si el núcleo no trae el puente, se avisa y cae a soplido.
    private void setMicReal(boolean on) {
        micReal = on;
        prefs.edit().putBoolean(gamePrefix + "mic_real", on).apply();
        if (on) {
            if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                    == PackageManager.PERMISSION_GRANTED) {
                startMic();
            } else {
                requestPermissions(
                        new String[]{android.Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            }
        } else {
            stopMic();
        }
    }

    @Override public void onRequestPermissionsResult(int req, String[] perms, int[] results) {
        super.onRequestPermissionsResult(req, perms, results);
        if (req == REQ_MIC) {
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
                toast(micVoice && Native.micPcmSupported()
                        ? "Micrófono listo: tu voz entra al juego"
                        : "Micrófono listo: sopla y se activa el ruido del juego");
                startMic();
            } else {
                micReal = false;
                prefs.edit().putBoolean(gamePrefix + "mic_real", false).apply();
                toast("Sin permiso de micrófono: usa el botón 🎤");
            }
        }
        if (req == REQ_CAM_LIVE) {
            if (results.length > 0
                    && results[0] == PackageManager.PERMISSION_GRANTED) {
                toggleDsiLiveCamera();
            } else {
                toast("Sin permiso de cámara: queda la foto o el patrón");
            }
        }
    }

    // v2.16: cámara DSi en vivo (frontal, ~2 fps al archivo del núcleo).
    private void toggleDsiLiveCamera() {
        if (dsiLiveCamera != null && dsiLiveCamera.isRunning()) {
            dsiLiveCamera.stop();
            toast("Cámara DSi en vivo apagada");
            return;
        }
        if (checkSelfPermission(android.Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                    new String[]{android.Manifest.permission.CAMERA},
                    REQ_CAM_LIVE);
            return;
        }
        if (dsiLiveCamera == null) dsiLiveCamera = new DsiLiveCamera(this);
        toast(dsiLiveCamera.start()
                ? "Cámara DSi en vivo encendida (modo DSi)"
                : "No se pudo abrir la cámara de este equipo");
    }

    private void startMic() {
        if (micThreadRun || !micReal) return;
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) return;
        // v2.24: generación por arranque. Pausar/reanudar rápido podía
        // hacer que el hilo viejo, al morir, apagara el micrófono nuevo
        // y liberara su AudioRecord.
        final int generation = ++micGeneration;
        micThreadRun = true;
        micThread = new Thread(() -> {
            AudioRecord record = null;
            try {
                int rate = 44100;
                int minBuf = AudioRecord.getMinBufferSize(rate,
                        AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                record = new AudioRecord(MediaRecorder.AudioSource.MIC, rate,
                        AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                        Math.max(minBuf, 8192));
                if (generation != micGeneration) return;
                micRecord = record;
                if (record.getState() != AudioRecord.STATE_INITIALIZED)
                    throw new IllegalStateException("AudioRecord");
                record.startRecording();
                short[] buf = new short[2048];
                short[] gained = new short[2048];
                boolean blowing = false;
                boolean voice = micVoice && Native.micPcmSupported();
                if (micVoice && !voice)
                    runOnUiThread(() -> toast("Este núcleo no trae puente "
                            + "de voz: micrófono en modo soplido"));
                while (micThreadRun && generation == micGeneration) {
                    int n = record.read(buf, 0, buf.length);
                    if (n <= 0) {
                        if (!micThreadRun || generation != micGeneration) break;
                        continue;
                    }
                    if (voice) {
                        for (int i = 0; i < n; i++) {
                            int v = buf[i] * 2;
                            gained[i] = (short) Math.max(-32768,
                                    Math.min(32767, v));
                        }
                        Native.feedMicPcm(gained, n);
                        continue;
                    }
                    double sum = 0;
                    for (int i = 0; i < n; i++) sum += (double) buf[i] * buf[i];
                    double rms = Math.sqrt(sum / n);
                    boolean now = blowing ? rms > 1200 : rms > 2500;
                    if (now != blowing) {
                        blowing = now;
                        micNoise = now;
                        applyButton(MIC);
                    }
                }
            } catch (Exception e) {
                if (generation == micGeneration)
                    runOnUiThread(() -> toast("Micrófono no disponible: usa el botón 🎤"));
            } finally {
                if (generation == micGeneration) {
                    micNoise = false;
                    applyButton(MIC);
                    micThreadRun = false;
                }
                if (micRecord == record) micRecord = null;
                if (record != null) {
                    try { record.stop(); } catch (Exception ignored) {}
                    try { record.release(); } catch (Exception ignored) {}
                }
            }
        }, "mic-real");
        micThread.start();
    }

    private void stopMic() {
        micGeneration++;
        micThreadRun = false;
        micNoise = false;
        applyButton(MIC);
        // Desbloquear el read() para que el hilo muera ya y no al
        // siguiente bloque de audio.
        AudioRecord record = micRecord;
        if (record != null) {
            try { record.stop(); } catch (Exception ignored) {}
        }
    }

    // ---- WiFi local (multicast lock para el multijugador local) ----
    private void applyWifiLock() {
        try {
            if (wifiLocal && running) {
                if (multicastLock == null) {
                    WifiManager wm = (WifiManager) getApplicationContext()
                            .getSystemService(Context.WIFI_SERVICE);
                    if (wm != null) {
                        multicastLock = wm.createMulticastLock("orange-ds-local");
                        multicastLock.setReferenceCounted(false);
                    }
                }
                if (multicastLock != null && !multicastLock.isHeld())
                    multicastLock.acquire();
            } else if (multicastLock != null && multicastLock.isHeld()) {
                multicastLock.release();
            }
        } catch (Exception ignored) {}
    }

    private void cycleSpeed() {
        int idx = 0;
        for (int i = 0; i < SPEEDS.length; i++)
            if (Math.abs(speedFactor - SPEEDS[i]) < 0.01) idx = i;
        speedFactor = SPEEDS[(idx + 1) % SPEEDS.length];
        audioFlushRequested = true;
        toast("Velocidad x" + speedLabel() + (speedFactor > 2
                ? " (sin audio)" : speedFactor != 1
                ? " (audio con tono cambiado)" : " (audio normal)"));
    }

    private String speedLabel() {
        return speedFactor == 0.5 ? "0.5" : String.valueOf((int) speedFactor);
    }

    private String formatPlaytime(long sec) {
        return String.format(Locale.US, "%d:%02d:%02d",
                sec / 3600, (sec % 3600) / 60, sec % 60);
    }

    private void persistPlaytime() {
        prefs.edit().putLong("playtime_" + romName, playtimeSec).apply();
    }

    private void updateBattery() {
        try {
            Intent i = registerReceiver(null,
                    new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (i != null) {
                int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
                batteryPct = (level >= 0 && scale > 0) ? level * 100 / scale : -1;
                batteryTempTenths = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1);
                int status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                batteryCharging = status == BatteryManager.BATTERY_STATUS_CHARGING
                        || status == BatteryManager.BATTERY_STATUS_FULL;
            }
            if (Build.VERSION.SDK_INT >= 29) {
                PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
                if (pm != null) thermalStatus = pm.getCurrentThermalStatus();
            }
        } catch (Exception ignored) {}
    }

    private File stateFile(String suffix) {
        File dir = new File(getFilesDir(), "states"); dir.mkdirs();
        return new File(dir, romName.replaceAll("(?i)\\.(nds|dsi|ids)$", "") + suffix);
    }

    private static final byte[] AUTO_MAGIC = {'O', 'R', 'A', 'N', 'G', 'E', 'D', 'S', '2'};
    private static final byte[] AUTO_MAGIC_V1 = {'O', 'R', 'A', 'N', 'G', 'E', 'D', 'S', '1'};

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

    private boolean statesDisabled() {
        return effectiveConsole == 1; // el núcleo no soporta estados en DSi
    }

    // v2.11 intento honesto de estados DSi: el núcleo rechaza serialize
    // en DSi (retro_serialize devuelve false y DoSavestate ni siquiera
    // guarda los 16 MB de RAM ni los subsistemas DSi, así que quitar el
    // candado daría estados corruptos). Aquí se intenta de verdad con
    // guardas: respaldo fechado del .sav antes, archivo .dsistate
    // separado con CRC, y carga solo si el núcleo algún día acepta y el
    // tamaño coincide. Hoy lo normal es que avise del rechazo sin tocar
    // tu partida ni tus estados DS.
    private void dsiStateAttempt(boolean saving, int slot) {
        new Thread(() -> {
            String msg;
            synchronized (emuLock) {
                try {
                    if (!coreAlive) throw new Exception("núcleo descargado");
                    // Respaldo del .sav antes de cualquier intento.
                    byte[] ram = Native.getSaveRam();
                    if (ram != null && ram.length > 0) {
                        File bak = new File(saveFile.getAbsolutePath()
                                + ".antes-dsi-estado.bak");
                        File bakTmp = new File(bak.getAbsolutePath()
                                + ".tmp-" + System.nanoTime());
                        try {
                            try (FileOutputStream os =
                                         new FileOutputStream(bakTmp)) {
                                os.write(ram);
                                os.getFD().sync();
                            }
                            if (bakTmp.length() != ram.length
                                    || !bakTmp.renameTo(bak))
                                throw new Exception("respaldo .sav");
                        } finally {
                            if (bakTmp.exists()) bakTmp.delete();
                        }
                    }
                    File f = stateFile(".dsistate" + slot);
                    if (saving) {
                        byte[] data = Native.serializeState();
                        if (data == null || data.length == 0) {
                            msg = "El núcleo rechazó guardar estado en DSi "
                                    + "(serialize no soportado: no guarda RAM "
                                    + "DSi completa ni subsistemas). Tu .sav "
                                    + "quedó respaldado y tu partida intacta";
                        } else {
                            byte[] wrapped = wrapAutoState(data);
                            File tmp = new File(f.getAbsolutePath()
                                    + ".tmp-" + System.nanoTime());
                            try {
                                try (FileOutputStream os =
                                             new FileOutputStream(tmp)) {
                                    os.write(wrapped);
                                    os.getFD().sync();
                                }
                                if (tmp.length() != wrapped.length
                                        || !tmp.renameTo(f)
                                        || f.length() != wrapped.length)
                                    throw new Exception("no se pudo guardar");
                            } finally {
                                if (tmp.exists()) tmp.delete();
                            }
                            msg = "Estado DSi experimental " + slot
                                    + " guardado (" + formatSize(data.length)
                                    + "); puede no cargar en otro núcleo";
                        }
                    } else {
                        if (!f.exists()) {
                            msg = "No hay estado DSi experimental en el slot "
                                    + slot;
                        } else {
                            byte[] data = unwrapState(readAll(f));
                            int expected = Native.serializeSize();
                            if (data == null) {
                                msg = "Estado DSi dañado (CRC): no se cargó";
                            } else if (expected <= 0) {
                                msg = "El núcleo no acepta cargar estados "
                                        + "en DSi (serializeSize=0): no se "
                                        + "tocó tu partida";
                            } else if (data.length != expected) {
                                msg = "El estado DSi no coincide con este "
                                        + "núcleo (" + data.length + " vs "
                                        + expected + "): no se cargó";
                            } else if (Native.unserializeState(data)) {
                                msg = "Estado DSi experimental " + slot
                                        + " cargado";
                            } else {
                                msg = "El núcleo rechazó el estado DSi: "
                                        + "tu .sav sigue respaldado";
                            }
                        }
                    }
                } catch (Exception e) {
                    msg = "Intento de estado DSi falló sin tocar tu partida";
                }
            }
            final String m = msg;
            runOnUiThread(() -> toast(m));
        }, "dsi-state").start();
    }

    private Thread saveState(String suffix, String label) {
        if (statesDisabled()) {
            if (label != null) toast("Estados no disponibles en modo DSi");
            return null;
        }
        final Thread prev = lastSaveThread;
        Thread t = new Thread(() -> {
            if (prev != null && prev != Thread.currentThread()) {
                try { prev.join(); } catch (InterruptedException ignored) {}
            }
            String msg = null;
            boolean saved = false;
            synchronized (emuLock) {
                try {
                    if (!coreAlive) throw new Exception("núcleo descargado");
                    byte[] data = Native.serializeState();
                    if (data == null || data.length == 0) throw new Exception("sin datos");
                    if (!validMelonState(data))
                        throw new Exception("estado no válido del núcleo");
                    byte[] out = wrapAutoState(data);
                    File dest = stateFile(suffix);
                    File tmp = new File(dest.getAbsolutePath()
                            + ".tmp-" + System.nanoTime());
                    try {
                        try (FileOutputStream os = new FileOutputStream(tmp)) {
                            os.write(out);
                            os.getFD().sync();
                        }
                        if (tmp.length() != out.length)
                            throw new Exception("escritura incompleta");
                        if (!tmp.renameTo(dest))
                            throw new Exception("no se pudo guardar");
                        if (dest.length() != out.length)
                            throw new Exception("verificación falló");
                    } finally {
                        if (tmp.exists()) tmp.delete();
                    }
                    saved = true;
                    if (label != null)
                        msg = label + " guardado (" + formatSize(data.length) + ")";
                } catch (Exception ex) {
                    if (label != null) msg = "No se pudo guardar el estado";
                }
            }
            // v2.24: miniatura solo si el estado se guardó de verdad;
            // antes un fallo dejaba miniatura nueva sobre estado viejo.
            if (label != null && saved) saveStateThumbnail(suffix);
            if (msg != null) {
                final String m = msg;
                runOnUiThread(() -> toast(m));
            }
        }, "save-state");
        lastSaveThread = t;
        t.start();
        return t;
    }

    private void saveStateThumbnail(String suffix) {
        try {
            Bitmap copy;
            synchronized (bitmapLock) {
                int w = Math.min(frameW, bitmaps[frontBitmap].getWidth());
                int h = Math.min(frameH, bitmaps[frontBitmap].getHeight());
                copy = Bitmap.createBitmap(bitmaps[frontBitmap], 0, 0, w, h);
            }
            int tw = 128;
            int th = Math.max(1, copy.getHeight() * tw / Math.max(1, copy.getWidth()));
            Bitmap thumb = Bitmap.createScaledBitmap(copy, tw, th, true);
            copy.recycle();
            File out = stateFile(suffix + ".png");
            File tmp = new File(out.getAbsolutePath()
                    + ".tmp-" + System.nanoTime());
            boolean ok;
            try (FileOutputStream os = new FileOutputStream(tmp)) {
                ok = thumb.compress(Bitmap.CompressFormat.PNG, 90, os);
                os.getFD().sync();
            }
            thumb.recycle();
            if (!ok || tmp.length() <= 0 || !tmp.renameTo(out)) tmp.delete();
        } catch (Exception ignored) {}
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

    private boolean hasMagic(byte[] raw, byte[] magic) {
        if (raw == null || raw.length <= magic.length + 16) return false;
        for (int i = 0; i < magic.length; i++)
            if (raw[i] != magic[i]) return false;
        return true;
    }

    private boolean hasStateMagic(byte[] raw) {
        return hasMagic(raw, AUTO_MAGIC) || hasMagic(raw, AUTO_MAGIC_V1);
    }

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

    private boolean validMelonState(byte[] data) {
        // Cabecera melonDS: MELN + major/minor LE + longitud LE.
        if (data == null || data.length < 16) return false;
        if (data[0] != 'M' || data[1] != 'E' || data[2] != 'L'
                || data[3] != 'N') return false;
        int major = (data[4] & 0xff) | ((data[5] & 0xff) << 8);
        int minor = (data[6] & 0xff) | ((data[7] & 0xff) << 8);
        long len = (data[8] & 0xffL) | ((data[9] & 0xffL) << 8)
                | ((data[10] & 0xffL) << 16) | ((data[11] & 0xffL) << 24);
        return major == 9 && minor <= 0 && len == data.length;
    }

    private String stateFingerprint(byte[] raw) {
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        crc.update(raw);
        return raw.length + ":" + crc.getValue();
    }

    private File autoStateMarker() {
        return new File(stateFile(".autostate").getAbsolutePath() + ".loading");
    }

    private boolean writeAutoStateMarker(String fingerprint) {
        try {
            File marker = autoStateMarker();
            File tmp = new File(marker.getAbsolutePath() + ".tmp");
            try (FileOutputStream os = new FileOutputStream(tmp)) {
                os.write((fingerprint + "\n" + System.currentTimeMillis()
                        + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
                os.getFD().sync();
            }
            if (!tmp.renameTo(marker)) { tmp.delete(); return false; }
            return true;
        } catch (Exception e) {
            Log.w("OrangeDS", "No se pudo escribir marcador autostate", e);
            return false;
        }
    }

    private String readAutoStateMarker() {
        try {
            File marker = autoStateMarker();
            if (!marker.exists() || marker.length() <= 0
                    || marker.length() > 4096) return null;
            byte[] raw = readAll(marker);
            String text = new String(raw,
                    java.nio.charset.StandardCharsets.UTF_8).trim();
            int nl = text.indexOf('\n');
            return nl >= 0 ? text.substring(0, nl).trim() : text;
        } catch (Exception e) {
            return "";
        }
    }

    private void clearAutoStateMarker() {
        autoStateMarkerPending = false;
        autoStateSafeFrames = 0;
        try { autoStateMarker().delete(); } catch (Exception ignored) {}
    }

    private File quarantineAutoState(File f, String reason) {
        File quarantined = new File(f.getAbsolutePath()
                + ".crashed-" + System.currentTimeMillis());
        boolean moved = f.renameTo(quarantined);
        Log.w("OrangeDS", "Autostate en cuarentena (" + reason + "): "
                + (moved ? quarantined.getName() : "no se pudo mover"));
        return moved ? quarantined : null;
    }

    private boolean loadStateFile(File f) {
        if (!f.exists() || statesDisabled()) return false;
        synchronized (emuLock) {
            try {
                if (!coreAlive) return false;
                byte[] raw = readAll(f);
                byte[] data = hasStateMagic(raw) ? unwrapState(raw) : raw;
                if (data == null || !validMelonState(data)) return false;
                int expected = Native.serializeSize();
                if (expected > 0 && data.length != expected) return false;
                boolean ok = Native.unserializeState(data);
                if (ok) clearRewind();
                return ok;
            } catch (Exception e) { return false; }
        }
    }

    private int loadAutoState() {
        File f = stateFile(".autostate");
        if (!f.exists()) {
            clearAutoStateMarker();
            return 0;
        }
        if (statesDisabled()) return 0; // en DSi no se toca el autostate
        synchronized (emuLock) {
            try {
                if (!coreAlive) return 0;
                byte[] raw = readAll(f);
                String fingerprint = stateFingerprint(raw);
                String previousMarker = readAutoStateMarker();
                if (previousMarker != null
                        && previousMarker.equals(fingerprint)) {
                    // El arranque anterior murió cargando/ejecutando este
                    // mismo estado: no repetir el cierre. Se conserva en
                    // cuarentena y se entra limpio con el .sav intacto.
                    quarantineAutoState(f, "cierre anterior al cargarlo");
                    clearAutoStateMarker();
                    return -2;
                }
                if (previousMarker != null) clearAutoStateMarker();
                if (hasMagic(raw, AUTO_MAGIC_V1)) {
                    // Migración v2.23: un autostate anterior a esta versión
                    // puede ser el que cerraba Mario Kart DS. No se prueba
                    // otra vez: cuarentena y arranque limpio con el .sav.
                    // Los estados manuales antiguos sí siguen aceptándose.
                    quarantineAutoState(f, "autostate anterior a v2.23");
                    return -2;
                }
                if (!hasStateMagic(raw)) {
                    File bak = new File(f.getAbsolutePath() + ".bak");
                    if (bak.exists()) bak.delete();
                    f.renameTo(bak);
                    Log.w("OrangeDS", "Autostate sin cabecera OrangeDS1");
                    return -1;
                }
                byte[] data = unwrapState(raw);
                int expected = Native.serializeSize();
                if (data == null || !validMelonState(data)
                        || (expected > 0 && data.length != expected)) {
                    quarantineAutoState(f, "CRC/cabecera/tamaño inválido");
                    return -1;
                }
                // Marcador sincronizado ANTES de entregar bytes al núcleo.
                // Solo se borra tras ~3 s de frames correctos en emuLoop.
                if (!writeAutoStateMarker(fingerprint)) {
                    Log.w("OrangeDS", "Autostate no cargado: sin marcador seguro");
                    return -1;
                }
                autoStateMarkerPending = true;
                autoStateSafeFrames = 0;
                if (!Native.unserializeState(data)) {
                    clearAutoStateMarker();
                    quarantineAutoState(f, "núcleo rechazó el estado");
                    return -1;
                }
                Log.i("OrangeDS", "Autostate cargado, validando frames");
                return 1;
            } catch (Exception e) {
                Log.w("OrangeDS", "Fallo cargando autostate", e);
                // Si ya había marcador, conservarlo: el próximo arranque
                // pondrá ese mismo archivo en cuarentena.
                return -1;
            }
        }
    }

    private void refreshFrameOnce() {
        synchronized (emuLock) {
            if (!coreAlive) return;
            applyCheatsLocked();
            Native.runFrame();
            int back = 1 - frontBitmap;
            int wh = Native.copyFrameToBitmap(bitmaps[back]);
            int w = wh & 0xFFFF, h = (wh >> 16) & 0xFFFF;
            if (w > 0 && h > 0) {
                frameW = Math.min(w, bitmaps[back].getWidth());
                frameH = Math.min(h, bitmaps[back].getHeight());
                synchronized (bitmapLock) { frontBitmap = back; }
            }
        }
        short[] discard = new short[8192];
        while (Native.drainAudio(discard) > 0) { /* audio del estado anterior */ }
        if (gameView != null) gameView.postInvalidate();
    }

    // ---- Rebobinar ----
    private void clearRewind() {
        synchronized (rewindBuf) {
            rewindBuf.clear();
            rewindBytes = 0;
        }
        lastRewindCaptureMs = System.currentTimeMillis();
    }

    private void maybeCaptureRewind() {
        if (!rewindOn || statesDisabled() || !coreAlive || !rewindUsable) return;
        long now = System.currentTimeMillis();
        long interval = Math.max(500, Math.round(2000 / speedFactor));
        if (now - lastRewindCaptureMs < interval) return;
        // Un solo hilo comprimiendo: antes varios podían terminar fuera
        // de orden y el rewind saltaba a un estado más nuevo/viejo mal.
        if (rewindCompressBusy.get()) return;
        lastRewindCaptureMs = now;
        byte[] raw;
        synchronized (emuLock) {
            if (!coreAlive) return;
            if (!rewindSizeChecked) {
                rewindSizeChecked = true;
                if (Native.serializeSize() <= 0) { rewindUsable = false; return; }
            }
            raw = Native.serializeState();
        }
        if (raw == null || raw.length == 0) return;
        if (!rewindCompressBusy.compareAndSet(false, true)) return;
        final long stamp = now;
        new Thread(() -> {
            try {
                Deflater def = new Deflater(Deflater.BEST_SPEED);
                def.setInput(raw);
                def.finish();
                ByteArrayOutputStream bos = new ByteArrayOutputStream(raw.length / 2);
                byte[] chunk = new byte[65536];
                while (!def.finished()) {
                    int n = def.deflate(chunk);
                    if (n > 0) bos.write(chunk, 0, n);
                }
                def.end();
                RewindEntry entry = new RewindEntry();
                entry.timeMs = stamp;
                entry.compressed = bos.toByteArray();
                entry.rawLen = raw.length;
                synchronized (rewindBuf) {
                    rewindBuf.addLast(entry);
                    rewindBytes += entry.compressed.length;
                    // Hasta 30 s de juego (15 entradas) y 64 MB comprimidos.
                    while (rewindBuf.size() > 15
                            || rewindBytes > 64L * 1024 * 1024) {
                        RewindEntry old = rewindBuf.pollFirst();
                        if (old == null) break;
                        rewindBytes -= old.compressed.length;
                    }
                }
            } catch (Exception ignored) {
            } finally { rewindCompressBusy.set(false); }
        }, "rewind-compress").start();
    }

    private void rewindSeconds(int seconds) {
        if (statesDisabled()) { toast("Rebobinar no disponible en modo DSi"); return; }
        if (!rewindOn) { toast("Activa Rebobinar en Ajustes primero"); return; }
        RewindEntry target = null;
        synchronized (rewindBuf) {
            if (rewindBuf.isEmpty()) {
                toast("Aún no hay nada que rebobinar (espera unos segundos)");
                return;
            }
            int stepsBack = Math.max(1, seconds / 2);
            int idx = Math.max(0, rewindBuf.size() - 1 - stepsBack);
            int i = 0;
            for (RewindEntry e : rewindBuf) {
                if (i++ == idx) { target = e; break; }
            }
            // Lo posterior al destino ya no vale: se descarta.
            while (!rewindBuf.isEmpty() && rewindBuf.peekLast() != target) {
                rewindBytes -= rewindBuf.pollLast().compressed.length;
            }
            if (!rewindBuf.isEmpty()) {
                rewindBytes -= rewindBuf.pollLast().compressed.length;
            }
        }
        if (target == null) return;
        try {
            Inflater inf = new Inflater();
            inf.setInput(target.compressed);
            byte[] raw = new byte[target.rawLen];
            int off = 0;
            while (off < raw.length && !inf.finished()) {
                int n = inf.inflate(raw, off, raw.length - off);
                if (n <= 0) break;
                off += n;
            }
            inf.end();
            if (off != raw.length) throw new Exception("inflate");
            boolean ok;
            synchronized (emuLock) {
                ok = coreAlive && Native.unserializeState(raw);
            }
            if (ok) {
                clearInputs();
                audioFlushRequested = true;
                lastRewindCaptureMs = System.currentTimeMillis();
                refreshFrameOnce();
                toast("Rebobinado " + seconds + " s");
            } else {
                toast("No se pudo rebobinar");
            }
        } catch (Exception e) {
            toast("No se pudo rebobinar");
        }
    }

    // ---- Trucos: líneas enabled|nombre|código ----
    // Devuelve los códigos activos ya validados; invalidCount[0] = líneas malas.
    private List<String> parseCheats(String text, int[] invalidCount) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        for (String line : text.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) continue;
            String[] parts = trimmed.split("\\|", 3);
            if (parts.length < 3) {
                if (invalidCount != null) invalidCount[0]++;
                continue;
            }
            boolean enabled = parts[0].trim().equals("1")
                    || parts[0].trim().equalsIgnoreCase("true")
                    || parts[0].trim().equalsIgnoreCase("sí")
                    || parts[0].trim().equalsIgnoreCase("si");
            String code = parts[2].trim();
            if (!isValidCheatCode(code)) {
                if (invalidCount != null) invalidCount[0]++;
                continue;
            }
            if (enabled && out.size() < 32) out.add(code);
        }
        return out;
    }

    private boolean isValidCheatCode(String code) {
        String[] tokens = code.trim().split("[\\s+]+");
        if (tokens.length == 0 || tokens.length > 128 || (tokens.length & 1) != 0)
            return false;
        for (String t : tokens) {
            if (t.isEmpty() || t.length() > 8) return false;
            for (int i = 0; i < t.length(); i++) {
                char c = t.charAt(i);
                boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f')
                        || (c >= 'A' && c <= 'F');
                if (!hex) return false;
            }
        }
        return true;
    }

    // El núcleo ejecuta el truco al instante (cheat_reset es no-op allí):
    // hay que reaplicar cada frame. Desactivar deja de escribir, pero lo
    // ya escrito en RAM se queda hasta reiniciar/cargar estado.
    private void applyCheatsLocked() {
        List<String> cheats = activeCheats;
        if (cheats == null || cheats.isEmpty() || !coreAlive) return;
        Native.cheatReset();
        for (int i = 0; i < cheats.size(); i++)
            Native.cheatSet(i, true, cheats.get(i));
    }

    // ---- Captura PNG / GIF / portada ----
    private Bitmap cropFrontBitmap() {
        synchronized (bitmapLock) {
            int w = Math.min(frameW, bitmaps[frontBitmap].getWidth());
            int h = Math.min(frameH, bitmaps[frontBitmap].getHeight());
            return Bitmap.createBitmap(bitmaps[frontBitmap], 0, 0, w, h);
        }
    }

    private boolean saveToGallery(byte[] data, String name, String mime) {
        return saveToGalleryUri(data, name, mime) != null;
    }

    private Uri saveToGalleryUri(byte[] data, String name, String mime) {
        try {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Images.Media.DISPLAY_NAME, name);
            values.put(MediaStore.Images.Media.MIME_TYPE, mime);
            Uri collection;
            if (Build.VERSION.SDK_INT >= 29) {
                values.put(MediaStore.Images.Media.RELATIVE_PATH,
                        Environment.DIRECTORY_PICTURES + "/Orange DS");
                values.put(MediaStore.Images.Media.IS_PENDING, 1);
                collection = MediaStore.Images.Media.getContentUri(
                        MediaStore.VOLUME_EXTERNAL_PRIMARY);
            } else {
                File dir = new File(Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_PICTURES), "Orange DS");
                dir.mkdirs();
                values.put(MediaStore.Images.Media.DATA,
                        new File(dir, name).getAbsolutePath());
                collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
            }
            Uri uri = getContentResolver().insert(collection, values);
            if (uri == null) return null;
            try {
                try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                    if (os == null) throw new java.io.IOException("sin destino");
                    os.write(data);
                    os.flush();
                }
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues done = new ContentValues();
                    done.put(MediaStore.Images.Media.IS_PENDING, 0);
                    if (getContentResolver().update(uri, done, null, null) <= 0)
                        throw new java.io.IOException("no se publicó");
                }
                return uri;
            } catch (Exception e) {
                // v2.24: no dejar entradas pendientes/huérfanas en galería.
                try { getContentResolver().delete(uri, null, null); }
                catch (Exception ignored) {}
                return null;
            }
        } catch (Exception e) {
            return null;
        }
    }

    private String stampName(String ext) {
        String base = romName.replaceAll("(?i)\\.(nds|dsi|ids)$", "");
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)
                .format(new Date());
        return "OrangeDS-" + base + "-" + stamp + ext;
    }

    private void captureScreenshot() { captureScreenshot(false); }

    /** Captura y, si se pide, abre compartir con la imagen ya guardada
     *  en galería (permiso de lectura solo para esa imagen). */
    private void captureScreenshot(boolean share) {
        new Thread(() -> {
            Uri uri = null;
            String msg;
            try {
                Bitmap copy = cropFrontBitmap();
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                boolean compressed =
                        copy.compress(Bitmap.CompressFormat.PNG, 100, bos);
                copy.recycle();
                if (!compressed) throw new Exception("compress");
                uri = saveToGalleryUri(bos.toByteArray(), stampName(".png"),
                        "image/png");
                msg = uri != null
                        ? "Captura guardada en Imágenes/Orange DS"
                        : "No se pudo guardar la captura";
            } catch (Exception ex) {
                msg = "No se pudo guardar la captura";
            }
            final Uri shareUri = uri;
            final String m = msg;
            runOnUiThread(() -> {
                if (share && shareUri != null) {
                    Intent send = new Intent(Intent.ACTION_SEND);
                    send.setType("image/png");
                    send.putExtra(Intent.EXTRA_STREAM, shareUri);
                    send.putExtra(Intent.EXTRA_TEXT,
                            "Orange DS · " + romName);
                    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    try {
                        startActivity(Intent.createChooser(send,
                                "Compartir captura de Orange DS"));
                        return;
                    } catch (Exception ex) {
                        toast(m + " (no se pudo abrir compartir)");
                        return;
                    }
                }
                toast(m);
            });
        }, "screenshot").start();
    }

    private void startGif() {
        if (gifRecording) { toast("Ya se está grabando un GIF"); return; }
        synchronized (gifFrames) { gifFrames.clear(); }
        gifRecording = true;
        gifStartMs = 0; // arranca con el primer frame capturado
        lastGifCaptureMs = 0;
        toast("Grabando GIF de 5 s…");
    }

    // Lo llama el hilo de emulación: una miniatura cada 100 ms.
    private void maybeCaptureGifFrame() {
        if (!gifRecording) return;
        long now = System.currentTimeMillis();
        if (gifStartMs == 0) gifStartMs = now;
        if (now - gifStartMs >= 5000) { finishGif(); return; }
        if (now - lastGifCaptureMs < 100) return;
        lastGifCaptureMs = now;
        try {
            Bitmap crop = cropFrontBitmap();
            int tw = 256;
            int th = Math.max(1, crop.getHeight() * tw / Math.max(1, crop.getWidth()));
            Bitmap small = Bitmap.createScaledBitmap(crop, tw, th, true);
            crop.recycle();
            synchronized (gifFrames) {
                if (gifFrames.size() < 50) gifFrames.add(small);
                else small.recycle();
            }
        } catch (Exception ignored) {}
    }

    private void finishGif() {
        if (!gifRecording) return;
        gifRecording = false;
        List<Bitmap> frames;
        synchronized (gifFrames) {
            frames = new ArrayList<>(gifFrames);
            gifFrames.clear();
        }
        if (frames.size() < 2) {
            for (Bitmap b : frames) b.recycle();
            runOnUiThread(() -> toast("GIF cancelado (muy corto)"));
            return;
        }
        new Thread(() -> {
            String msg;
            try {
                byte[] gif = GifEncoder.encode(frames, 10); // 10 cs por frame
                boolean ok = saveToGallery(gif, stampName(".gif"), "image/gif");
                msg = ok ? "GIF guardado en Imágenes/Orange DS"
                        : "No se pudo guardar el GIF";
            } catch (Exception e) {
                msg = "No se pudo guardar el GIF";
            } finally {
                for (Bitmap b : frames) b.recycle();
            }
            final String m = msg;
            runOnUiThread(() -> toast(m));
        }, "gif-encode").start();
    }


    // ---- MP4 10 s (video H.264, sin audio) ----
    private void startMp4() {
        if (mp4Recording) { toast("Ya se está grabando un MP4"); return; }
        synchronized (mp4Frames) { mp4Frames.clear(); }
        mp4Recording = true; mp4StartMs = 0; lastMp4CaptureMs = 0;
        toast("Grabando MP4 de 10 s…");
    }
    private void maybeCaptureMp4Frame() {
        if (!mp4Recording) return;
        long now = System.currentTimeMillis();
        if (mp4StartMs == 0) mp4StartMs = now;
        if (now - mp4StartMs >= 10000) { finishMp4(); return; }
        if (now - lastMp4CaptureMs < 66) return;
        lastMp4CaptureMs = now;
        try {
            Bitmap crop = cropFrontBitmap();
            Bitmap scaled = Bitmap.createScaledBitmap(crop, 512, 384, true);
            crop.recycle();
            synchronized (mp4Frames) {
                if (mp4Frames.size() < 150) mp4Frames.add(scaled); else scaled.recycle();
            }
        } catch (Exception ignored) {}
    }
    private void finishMp4() {
        if (!mp4Recording) return;
        mp4Recording = false;
        List<Bitmap> frames;
        synchronized (mp4Frames) { frames = new ArrayList<>(mp4Frames); mp4Frames.clear(); }
        if (frames.size() < 2) {
            for (Bitmap b : frames) b.recycle();
            runOnUiThread(() -> toast("MP4 cancelado (muy corto)"));
            return;
        }
        new Thread(() -> {
            String msg;
            File tmp = new File(getCacheDir(), "orange-ds-" + System.currentTimeMillis() + ".mp4");
            try {
                encodeMp4(frames, tmp);
                if (tmp.length() <= 0 || tmp.length() > 64L * 1024 * 1024)
                    throw new Exception("MP4 fuera de tamaño válido");
                byte[] data = new byte[(int) tmp.length()];
                try (FileInputStream in = new FileInputStream(tmp)) {
                    int off = 0;
                    while (off < data.length) {
                        int n = in.read(data, off, data.length - off);
                        if (n < 0) break;
                        if (n == 0) continue;
                        off += n;
                    }
                    if (off != data.length)
                        throw new Exception("lectura MP4 incompleta");
                }
                msg = saveVideoToGallery(data, stampName(".mp4"))
                        ? "MP4 guardado en Películas/Orange DS" : "No se pudo guardar el MP4";
            } catch (Exception e) {
                msg = "No se pudo grabar el MP4: " + e.getMessage();
            } finally {
                tmp.delete();
                for (Bitmap b : frames) b.recycle();
            }
            final String m = msg;
            runOnUiThread(() -> toast(m));
        }, "mp4-encode").start();
    }
    private boolean saveVideoToGallery(byte[] data, String name) {
        try {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Video.Media.DISPLAY_NAME, name);
            values.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
            Uri collection;
            if (Build.VERSION.SDK_INT >= 29) {
                values.put(MediaStore.Video.Media.RELATIVE_PATH,
                        Environment.DIRECTORY_MOVIES + "/Orange DS");
                values.put(MediaStore.Video.Media.IS_PENDING, 1);
                collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            } else {
                File dir = new File(Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_MOVIES), "Orange DS");
                dir.mkdirs();
                values.put(MediaStore.Video.Media.DATA, new File(dir, name).getAbsolutePath());
                collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
            }
            Uri uri = getContentResolver().insert(collection, values);
            if (uri == null) return false;
            try {
                try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                    if (os == null) throw new java.io.IOException("sin destino");
                    os.write(data);
                    os.flush();
                }
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues done = new ContentValues();
                    done.put(MediaStore.Video.Media.IS_PENDING, 0);
                    if (getContentResolver().update(uri, done, null, null) <= 0)
                        throw new java.io.IOException("no se publicó");
                }
                return true;
            } catch (Exception e) {
                try { getContentResolver().delete(uri, null, null); }
                catch (Exception ignored) {}
                return false;
            }
        } catch (Exception e) { return false; }
    }
    private void encodeMp4(List<Bitmap> frames, File out) throws Exception {
        final int w = 512, h = 384, fps = 15;
        MediaFormat format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h);
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar);
        format.setInteger(MediaFormat.KEY_BIT_RATE, 2500000);
        format.setInteger(MediaFormat.KEY_FRAME_RATE, fps);
        format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
        MediaCodec codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
        MediaMuxer muxer = null;
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            codec.start();
            muxer = new MediaMuxer(out.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int track = -1; boolean muxerStarted = false;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            int[] pixels = new int[w * h];
            byte[] yuv = new byte[w * h * 3 / 2];
            for (int i = 0; i <= frames.size(); i++) {
                boolean eos = i == frames.size();
                int inIdx = codec.dequeueInputBuffer(10000);
                if (inIdx >= 0) {
                    java.nio.ByteBuffer in = codec.getInputBuffer(inIdx);
                    if (in != null) {
                        in.clear();
                        if (!eos) {
                            frames.get(i).getPixels(pixels, 0, w, 0, 0, w, h);
                            argbToNv12(pixels, yuv, w, h);
                            in.put(yuv);
                        }
                    }
                    codec.queueInputBuffer(inIdx, 0, eos ? 0 : yuv.length,
                            i * 1000000L / fps,
                            eos ? MediaCodec.BUFFER_FLAG_END_OF_STREAM : 0);
                }
                while (true) {
                    int outIdx = codec.dequeueOutputBuffer(info, eos ? 10000 : 0);
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        track = muxer.addTrack(codec.getOutputFormat());
                        muxer.start(); muxerStarted = true;
                    } else if (outIdx >= 0) {
                        java.nio.ByteBuffer encoded = codec.getOutputBuffer(outIdx);
                        if (encoded != null && info.size > 0 && muxerStarted
                                && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            encoded.position(info.offset);
                            encoded.limit(info.offset + info.size);
                            muxer.writeSampleData(track, encoded, info);
                        }
                        boolean done = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                        codec.releaseOutputBuffer(outIdx, false);
                        if (done) break;
                    } else break;
                }
                if (eos) break;
            }
            if (!muxerStarted) throw new Exception("codificador sin salida");
        } finally {
            try { codec.stop(); } catch (Exception ignored) {}
            codec.release();
            if (muxer != null) {
                try { muxer.stop(); } catch (Exception ignored) {}
                muxer.release();
            }
        }
    }
    private static void argbToNv12(int[] argb, byte[] yuv, int w, int h) {
        int frameSize = w * h, yIndex = 0, uvIndex = frameSize;
        for (int j = 0; j < h; j++) for (int i = 0; i < w; i++) {
            int c = argb[j * w + i];
            int r = (c >> 16) & 0xff, g = (c >> 8) & 0xff, b = c & 0xff;
            int y = ((66 * r + 129 * g + 25 * b + 128) >> 8) + 16;
            yuv[yIndex++] = (byte) Math.max(0, Math.min(255, y));
            if ((j & 1) == 0 && (i & 1) == 0) {
                int u = ((-38 * r - 74 * g + 112 * b + 128) >> 8) + 128;
                int v = ((112 * r - 94 * g - 18 * b + 128) >> 8) + 128;
                yuv[uvIndex++] = (byte) Math.max(0, Math.min(255, u));
                yuv[uvIndex++] = (byte) Math.max(0, Math.min(255, v));
            }
        }
    }
    // ---- Pantalla externa / TV ----
    private class TvPresentation extends Presentation {
        private final ImageView image;
        private Bitmap shown;
        TvPresentation(Context context, Display display) {
            super(context, display);
            image = new ImageView(context);
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            image.setBackgroundColor(Color.BLACK);
            image.setContentDescription("Orange DS en pantalla externa");
            setContentView(image);
        }
        void showFrame(Bitmap bmp) {
            Bitmap old = shown; shown = bmp; image.setImageBitmap(bmp);
            if (old != null && old != bmp) old.recycle();
        }
        @Override public void onStop() {
            if (shown != null) { shown.recycle(); shown = null; }
            super.onStop();
        }
    }
    private void updateTvPresentation() {
        runOnUiThread(() -> {
            if (tvMode == 0) { stopTvPresentation(); return; }
            try {
                DisplayManager dm = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
                Display[] displays = dm == null ? new Display[0]
                        : dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION);
                if (displays.length == 0) {
                    stopTvPresentation(); toast("Sin pantalla externa/TV detectada"); return;
                }
                if (tvPresentation != null && tvPresentation.getDisplay().getDisplayId()
                        == displays[0].getDisplayId()) return;
                stopTvPresentation();
                tvPresentation = new TvPresentation(this, displays[0]);
                tvPresentation.show();
                toast("Orange DS en pantalla externa");
            } catch (Exception e) {
                stopTvPresentation(); toast("No se pudo usar la pantalla externa");
            }
        });
    }
    private void stopTvPresentation() {
        if (tvPresentation != null) {
            try { tvPresentation.dismiss(); } catch (Exception ignored) {}
            tvPresentation = null;
        }
    }
    private void maybeUpdateTvFrame() {
        if (tvMode == 0 || tvPresentation == null) return;
        long now = System.currentTimeMillis();
        if (now - lastTvFrameMs < 100) return;
        lastTvFrameMs = now;
        try {
            Bitmap crop = cropFrontBitmap();
            Bitmap out = crop;
            if (tvMode == 1 && screenMode == 0) {
                int half = 1 - bottomHalfIndex();
                out = Bitmap.createBitmap(crop, 0, half * crop.getHeight() / 2,
                        crop.getWidth(), crop.getHeight() / 2);
                crop.recycle();
            }
            final Bitmap frame = out;
            runOnUiThread(() -> {
                if (tvPresentation != null) tvPresentation.showFrame(frame);
                else frame.recycle();
            });
        } catch (Exception ignored) {}
    }
    private void maybeCheckThermal() {
        long now = System.currentTimeMillis();
        if (now - lastThermalCheckMs < 10000) return;
        lastThermalCheckMs = now;
        updateBattery();
        boolean hot = thermalStatus >= 3 || batteryTempTenths >= 450;
        boolean lowBattery = batteryPct >= 0 && batteryPct <= 15 && !batteryCharging;
        boolean limited = thermalGuard && (hot || lowBattery);
        if (limited != thermalLimited) {
            thermalLimited = limited;
            if (limited) runOnUiThread(() -> toast(
                    "Protección por calor/batería: salto automático más agresivo"));
        }
    }
    private void notesDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), dp(8));
        EditText notes = new EditText(this);
        notes.setText(prefs.getString("notes_" + romName, ""));
        notes.setTextColor(Color.WHITE);
        notes.setTextSize(15);
        notes.setMinHeight(dp(180));
        notes.setGravity(Gravity.TOP | Gravity.START);
        notes.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(theme.surface);
        bg.setCornerRadius(dp(10));
        bg.setStroke(dp(1), theme.accentArgb(120));
        notes.setBackground(bg);
        box.addView(notes);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        new AlertDialog.Builder(this)
                .setTitle("📝 Notas y guía offline")
                .setView(scroll)
                .setPositiveButton("Guardar", (d, w) -> {
                    prefs.edit().putString("notes_" + romName,
                            notes.getText().toString()).apply();
                    toast("Notas guardadas");
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }
    // ---- RetroAchievements local en juego (v2.11) ----
    // Evalúa MemAddr contra MainRAM en vivo y desbloquea SOLO en local:
    // sin rcheevos no hay envío oficial a retroachievements.org.
    private void startRaPoller() {
        if (raThreadRun) return;
        raThreadRun = true;
        raThread = new Thread(() -> {
            while (raThreadRun) {
                try {
                    Thread.sleep(250);
                } catch (InterruptedException e) {
                    break;
                }
                if (!raEnabled || !coreAlive || paused || !running)
                    continue;
                List<RetroLocal.Achievement> list = raList;
                if (list == null || list.isEmpty()) continue;
                // RAM por páginas de 4 KB bajo demanda: no se copian
                // 4 MB cada 250 ms, solo las páginas que miran los logros.
                java.util.Map<Integer, byte[]> pages = new HashMap<>();
                RetroLocal.Ram ram = address -> {
                    if (address < 0 || address >= RetroLocal.RAM_SIZE)
                        return -1;
                    int page = address / 4096;
                    byte[] data = pages.get(page);
                    if (data == null) {
                        data = Native.readSystemRam(page * 4096, 4096);
                        if (data == null) data = new byte[0];
                        pages.put(page, data);
                    }
                    int off = address - page * 4096;
                    return off < data.length ? data[off] & 0xFF : -1;
                };
                boolean changed = false;
                for (RetroLocal.Achievement a : list) {
                    if (a.unlocked || a.compiled == null) continue;
                    boolean hit;
                    try {
                        hit = a.compiled.evaluate(ram);
                    } catch (Exception e) {
                        hit = false;
                    }
                    if (hit) {
                        a.unlocked = true;
                        a.unlockedAt = System.currentTimeMillis();
                        changed = true;
                        final String title = a.title;
                        final int points = a.points;
                        runOnUiThread(() -> toast("🏆 Logro local: " + title
                                + (points > 0 ? " (+" + points + ")" : "")));
                    }
                }
                if (changed) saveRaList();
            }
        }, "ra-local");
        raThread.setDaemon(true);
        raThread.start();
    }

    private void saveRaList() {
        prefs.edit().putString(gamePrefix + "ra_local_list",
                RetroLocal.serialize(raList)).apply();
    }

    private String raStatusText() {
        int total = raList.size(), unlocked = 0, points = 0, unsupported = 0;
        for (RetroLocal.Achievement a : raList) {
            if (a.unlocked) { unlocked++; points += a.points; }
            if (a.compiled == null) unsupported++;
        }
        int pct = total > 0 ? unlocked * 100 / total : 0;
        return (raEnabled ? "Activado" : "Desactivado") + " · " + unlocked
                + "/" + total + " logros locales (" + pct + "%) · "
                + points + " puntos"
                + (unsupported > 0
                ? " · " + unsupported + " con lógica no soportada" : "");
    }


    // ---- v2.13: cámara DSi con foto, textura/marco, compartir sala ----
    private File textureFile() {
        return new File(getFilesDir(),
                "texture_" + romName.replaceAll("[^A-Za-z0-9._-]", "_") + ".png");
    }

    private volatile Bitmap textureBmp;
    private volatile boolean textureTried;

    Bitmap textureBitmap() {
        if (!textureTried) {
            textureTried = true;
            try {
                File f = textureFile();
                if (f.exists() && f.length() > 0
                        && f.length() <= 16L * 1024 * 1024) {
                    BitmapFactory.Options bounds = new BitmapFactory.Options();
                    bounds.inJustDecodeBounds = true;
                    BitmapFactory.decodeFile(f.getPath(), bounds);
                    if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                        int sample = 1;
                        while (bounds.outWidth / (sample * 2) >= 1024
                                || bounds.outHeight / (sample * 2) >= 1024)
                            sample *= 2;
                        BitmapFactory.Options opts = new BitmapFactory.Options();
                        opts.inSampleSize = sample;
                        textureBmp = BitmapFactory.decodeFile(f.getPath(), opts);
                    }
                }
            } catch (Throwable ignored) { textureBmp = null; }
        }
        return textureBmp;
    }

    private void pickImage(int req) {
        try {
            Intent i = new Intent(Intent.ACTION_GET_CONTENT);
            i.setType("image/*");
            startActivityForResult(i, req);
        } catch (Throwable t) {
            toast("No hay selector de imágenes en este equipo");
        }
    }

    private void pickDsiCameraPhoto() { pickImage(REQ_DSI_CAM); }
    private void pickTexture() { pickImage(REQ_TEXTURE); }

    private void shareRoomInvite() {
        if (multiplayerRoom == null || !multiplayerRoom.isActive()) {
            toast("Primero crea o únete a una sala");
            return;
        }
        String text = multiplayerRoom.inviteText();
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_TEXT, text);
        try {
            startActivity(Intent.createChooser(send, "Compartir sala Orange DS"));
        } catch (Throwable t) { toast(text); }
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        new Thread(() -> {
            Bitmap bmp = null;
            try {
                // v2.24: decodificar acotado (una foto enorme no debe
                // agotar memoria) y escribir atómico con verificación;
                // antes se truncaba el archivo anterior y el éxito se
                // anunciaba aunque compress() hubiera fallado.
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                try (java.io.InputStream in =
                             getContentResolver().openInputStream(uri)) {
                    if (in == null) throw new java.io.IOException("sin imagen");
                    BitmapFactory.decodeStream(in, null, bounds);
                }
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0)
                    throw new java.io.IOException("imagen no válida");
                int maxPx = req == REQ_DSI_CAM ? 512 : 1024;
                int sample = 1;
                while (bounds.outWidth / (sample * 2) >= maxPx
                        || bounds.outHeight / (sample * 2) >= maxPx)
                    sample *= 2;
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inSampleSize = sample;
                try (java.io.InputStream in =
                             getContentResolver().openInputStream(uri)) {
                    if (in == null) throw new java.io.IOException("sin imagen");
                    bmp = BitmapFactory.decodeStream(in, null, opts);
                }
                if (bmp == null) throw new java.io.IOException("imagen no válida");
                if (req == REQ_DSI_CAM) {
                    Bitmap scaled = Bitmap.createScaledBitmap(bmp, 256, 192, true);
                    byte[] raw = new byte[256 * 192 * 2];
                    int[] px = new int[256 * 192];
                    scaled.getPixels(px, 0, 256, 0, 0, 256, 192);
                    if (scaled != bmp) scaled.recycle();
                    for (int i = 0; i < px.length; i++) {
                        int c = px[i];
                        int v = ((c >> 8) & 0xF800) | ((c >> 5) & 0x07E0)
                                | ((c >> 3) & 0x001F);
                        raw[i * 2] = (byte) v;
                        raw[i * 2 + 1] = (byte) (v >> 8);
                    }
                    File dst = new File(getFilesDir(), "dsi_camera.rgb565");
                    File tmp = new File(dst.getAbsolutePath()
                            + ".tmp-" + System.nanoTime());
                    try {
                        try (FileOutputStream out = new FileOutputStream(tmp)) {
                            out.write(raw);
                            out.getFD().sync();
                        }
                        if (tmp.length() != raw.length || !tmp.renameTo(dst)
                                || dst.length() != raw.length)
                            throw new java.io.IOException("no se pudo guardar");
                    } finally {
                        if (tmp.exists()) tmp.delete();
                    }
                    runOnUiThread(() -> toast(
                            "Foto puesta para la cámara DSi (modo DSi)"));
                } else if (req == REQ_TEXTURE) {
                    File dst = textureFile();
                    File tmp = new File(dst.getAbsolutePath()
                            + ".tmp-" + System.nanoTime());
                    try {
                        boolean ok;
                        try (FileOutputStream out = new FileOutputStream(tmp)) {
                            ok = bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
                            out.getFD().sync();
                        }
                        if (!ok || tmp.length() <= 0 || !tmp.renameTo(dst)
                                || dst.length() <= 0)
                            throw new java.io.IOException("no se pudo guardar");
                    } finally {
                        if (tmp.exists()) tmp.delete();
                    }
                    Bitmap old = textureBmp;
                    textureBmp = bmp;
                    bmp = null; // queda vivo como textura
                    textureTried = true;
                    if (old != null && old != textureBmp) old.recycle();
                    runOnUiThread(() -> {
                        toast("Textura/marco puesto en este juego");
                        gameView.postInvalidate();
                    });
                }
            } catch (Throwable t) {
                runOnUiThread(() -> toast("No se pudo usar la imagen: "
                        + t.getMessage()));
            } finally {
                if (bmp != null) bmp.recycle();
            }
        }).start();
    }

    private void raDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), dp(8));
        TextView intro = new TextView(this);
        intro.setText("Logros evaluados en vivo contra la memoria del "
                + "juego y desbloqueados SOLO en este teléfono. Sin "
                + "rcheevos en el núcleo no se envían a "
                + "retroachievements.org ni cuentan oficiales.\n\n"
                + raStatusText());
        intro.setTextColor(theme.textMuted);
        intro.setTextSize(14);
        intro.setLineSpacing(0, 1.2f);
        box.addView(intro);
        EditText gameId = roomField(box, "ID del juego en RetroAchievements",
                prefs.getString(gamePrefix + "ra_game_id", ""), false);
        gameId.setHint("Ej. 1234 (sale en la URL del juego en RA)");
        gameId.setInputType(InputType.TYPE_CLASS_NUMBER);
        TextView listView = new TextView(this);
        listView.setTextColor(Color.rgb(200, 255, 200));
        listView.setTextSize(13);
        listView.setLineSpacing(0, 1.25f);
        listView.setPadding(dp(4), dp(10), dp(4), dp(4));
        StringBuilder sb = new StringBuilder();
        for (RetroLocal.Achievement a : raList) {
            sb.append(a.unlocked ? "🏆 " : "⬜ ").append(a.title);
            if (a.points > 0) sb.append(" (").append(a.points).append(")");
            if (a.compiled == null)
                sb.append(" — no soportado: ").append(a.unsupported);
            sb.append('\n');
            if (!a.description.isEmpty())
                sb.append("   ").append(a.description).append('\n');
        }
        listView.setText(sb.length() == 0
                ? "Sin logros cargados: descarga la lista oficial con el "
                        + "ID del juego o agrega uno propio."
                : sb.toString());
        box.addView(listView);
        // v2.16: compartir/exportar el progreso RA local como texto.
        Button shareRa = new Button(this);
        shareRa.setText("📤 Compartir mi progreso RA (texto)");
        shareRa.setOnClickListener(v -> {
            StringBuilder t = new StringBuilder();
            t.append("Orange DS · ").append(romName).append("\n")
                    .append(raStatusText()).append("\n");
            for (RetroLocal.Achievement a : raList)
                t.append(a.unlocked ? "🏆 " : "⬜ ").append(a.title)
                        .append(a.points > 0 ? " (" + a.points + ")" : "")
                        .append("\n");
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_TEXT, t.toString());
            try {
                startActivity(Intent.createChooser(send,
                        "Compartir progreso RetroAchievements"));
            } catch (Throwable ignored) { toast(t.toString()); }
        });
        box.addView(shareRa);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        new AlertDialog.Builder(this)
                .setTitle("🏆 RetroAchievements en juego (local)")
                .setView(scroll)
                .setPositiveButton("Descargar logros del juego", (d, w) -> {
                    String id = gameId.getText().toString().trim();
                    prefs.edit().putString(gamePrefix + "ra_game_id", id)
                            .apply();
                    downloadRaAchievements(id);
                })
                .setNeutralButton(raEnabled ? "Desactivar" : "Activar",
                        (d, w) -> {
                            raEnabled = !raEnabled;
                            prefs.edit().putBoolean(
                                    gamePrefix + "ra_local_on", raEnabled)
                                    .apply();
                            if (raEnabled) {
                                for (RetroLocal.Achievement a : raList)
                                    if (a.compiled != null)
                                        a.compiled.resetState();
                                startRaPoller();
                            }
                            toast("RetroAchievements local "
                                    + (raEnabled ? "activado" : "desactivado"));
                        })
                .setNegativeButton("Cerrar", null)
                .show();
    }

    private void downloadRaAchievements(String gameId) {
        String user = prefs.getString("ra_user", "");
        String key = prefs.getString("ra_key", "");
        if (gameId == null || gameId.isEmpty()) {
            toast("Pon el ID del juego en RetroAchievements");
            return;
        }
        if (user == null || user.isEmpty() || key == null || key.isEmpty()) {
            toast("Primero guarda tu usuario y clave API de RA en la "
                    + "biblioteca (menú del juego → RetroAchievements)");
            return;
        }
        toast("Descargando logros de RetroAchievements…");
        new Thread(() -> {
            String msg;
            try {
                String api = "https://retroachievements.org/API/"
                        + "API_GetGameExtended.php?z="
                        + java.net.URLEncoder.encode(user, "UTF-8")
                        + "&y=" + java.net.URLEncoder.encode(key, "UTF-8")
                        + "&i=" + java.net.URLEncoder.encode(gameId, "UTF-8");
                java.net.HttpURLConnection conn = (java.net.HttpURLConnection)
                        new java.net.URL(api).openConnection();
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(15000);
                int code = conn.getResponseCode();
                if (code != 200) throw new java.io.IOException("HTTP " + code);
                StringBuilder body = new StringBuilder();
                try (java.io.BufferedReader br = new java.io.BufferedReader(
                        new java.io.InputStreamReader(
                                conn.getInputStream(), "UTF-8"))) {
                    char[] buf = new char[8192];
                    int n;
                    while ((n = br.read(buf)) >= 0) {
                        if (n == 0) continue;
                        if (body.length() + n > 4 * 1024 * 1024)
                            throw new java.io.IOException(
                                    "respuesta RA demasiado grande");
                        body.append(buf, 0, n);
                    }
                } finally {
                    conn.disconnect();
                }
                org.json.JSONObject root =
                        new org.json.JSONObject(body.toString());
                List<RetroLocal.Achievement> fresh = new ArrayList<>();
                // Achievements llega como objeto {id: {...}} o arreglo.
                Object ach = root.opt("Achievements");
                List<org.json.JSONObject> items = new ArrayList<>();
                if (ach instanceof org.json.JSONObject) {
                    org.json.JSONObject obj = (org.json.JSONObject) ach;
                    java.util.Iterator<String> keys = obj.keys();
                    while (keys.hasNext())
                        items.add(obj.getJSONObject(keys.next()));
                } else if (ach instanceof org.json.JSONArray) {
                    org.json.JSONArray arr = (org.json.JSONArray) ach;
                    for (int i = 0; i < arr.length(); i++)
                        items.add(arr.getJSONObject(i));
                }
                java.util.Map<Long, RetroLocal.Achievement> old =
                        new HashMap<>();
                for (RetroLocal.Achievement a : raList) old.put(a.id, a);
                int unsupported = 0;
                int officialCount = 0;
                for (org.json.JSONObject o : items) {
                    String type = o.optString("Type", "official");
                    if (!type.isEmpty() && !"official".equals(type)) continue;
                    RetroLocal.Achievement a = new RetroLocal.Achievement();
                    a.id = o.optLong("ID", 0);
                    a.title = o.optString("Title", "Logro " + a.id);
                    a.description = o.optString("Description", "");
                    a.points = o.optInt("Points", 0);
                    a.memAddr = o.optString("MemAddr", "");
                    String[] err = new String[1];
                    a.compiled = RetroLocal.compile(a.memAddr, err);
                    a.unsupported = a.compiled == null ? err[0] : null;
                    if (a.compiled == null) unsupported++;
                    RetroLocal.Achievement prev = old.get(a.id);
                    if (prev != null && prev.unlocked) {
                        a.unlocked = true;
                        a.unlockedAt = prev.unlockedAt;
                    }
                    fresh.add(a);
                    officialCount++;
                }
                // Logros propios (id negativo) se conservan.
                for (RetroLocal.Achievement a : raList)
                    if (a.id < 0) fresh.add(a);
                if (officialCount == 0)
                    throw new java.io.IOException(
                            "sin logros oficiales para ese ID; se conserva tu lista");
                raList = fresh;
                saveRaList();
                String title = root.optString("Title", "juego " + gameId);
                msg = fresh.size() + " logros de " + title + " cargados"
                        + (unsupported > 0 ? " (" + unsupported
                        + " con lógica no soportada aquí)" : "")
                        + ". Activa RA local para evaluarlos en juego";
            } catch (Exception e) {
                msg = "No se pudieron descargar los logros: "
                        + e.getMessage();
            }
            final String m = msg;
            runOnUiThread(() -> toast(m));
        }, "ra-download").start();
    }

    // Diagnóstico online STUN/NAT (v2.11): solo al tocar, sin fondo.
    private void netDiagDialog() {
        toast("Consultando tu NAT por STUN (2 servidores públicos)…");
        new Thread(() -> {
            String result = NetDiag.run();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                new AlertDialog.Builder(this)
                    .setTitle("🩺 Diagnóstico online")
                    .setMessage(result)
                    .setPositiveButton("Entendido", null)
                    .show();
            });
        }, "net-diag").start();
    }

    private void onlineInfoDialog() {
        new AlertDialog.Builder(this)
                .setTitle("🌐 Multijugador / online")
                .setMessage("Sí: sala con código y contraseña en el mismo Wi-Fi, "
                        + "sin escribir IP. El juego usa NiFi UDP " + MultiplayerRoom.GAME_PORT
                        + " filtrado por sala.\n\n"
                        + "Sí, por internet/VPN: el invitado entra con la IP pública "
                        + "o VPN (Tailscale) del anfitrión y el anfitrión actúa de "
                        + "relay gratis entre invitados y su Wi-Fi. Sin VPN, el router "
                        + "del anfitrión debe reenviar UDP " + MultiplayerRoom.GAME_PORT
                        + " y " + MultiplayerRoom.CONTROL_PORT + ".\n\n"
                        + "No: Nintendo WFC oficial ni servidores de Nintendo; eso ya "
                        + "no existe y melonAP/libslirp no va en esta ruta. La sala es "
                        + "entre teléfonos Orange DS con el mismo juego/modo del juego.\n\n"
                        + "Si un invitado de internet no entra, usa el "
                        + "diagnóstico STUN/NAT en Ajustes: dice si es "
                        + "CGNAT, NAT simétrico o si basta reenviar puertos.")
                .setPositiveButton("Entendido", null)
                .show();
    }

    private EditText roomField(LinearLayout box, String label, String value,
                               boolean password) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(theme.accentSoft);
        t.setTextSize(13);
        t.setPadding(dp(4), dp(10), dp(4), dp(2));
        box.addView(t);
        EditText e = new EditText(this);
        e.setText(value == null ? "" : value);
        e.setTextColor(Color.WHITE);
        e.setHintTextColor(theme.textFaint);
        e.setTextSize(16);
        e.setSingleLine(true);
        e.setMinHeight(dp(52));
        e.setPadding(dp(12), dp(8), dp(12), dp(8));
        if (password)
            e.setInputType(InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(theme.surface);
        bg.setCornerRadius(dp(10));
        bg.setStroke(dp(1), theme.accentArgb(120));
        e.setBackground(bg);
        box.addView(e);
        return e;
    }

    private void multiplayerDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), dp(8));
        TextView intro = new TextView(this);
        intro.setText("Mismo Wi-Fi: uno crea la sala y el otro se une con el código, "
                + "sin IP. Internet/VPN: el invitado pone la IP pública o VPN "
                + "del anfitrión. ¿Te mandaron una invitación? Pégala completa "
                + "en el campo de código y se rellena sola. Luego entren al "
                + "multijugador dentro del juego. Espectador: solo ve quién "
                + "está en la sala y su ping; no ve la partida ni entra al "
                + "juego (NiFi no trae video).");
        intro.setTextColor(theme.textMuted);
        intro.setTextSize(14);
        intro.setLineSpacing(0, 1.2f);
        box.addView(intro);
        String savedCode = prefs.getString("mp_code", "");
        if (savedCode == null || savedCode.isEmpty())
            savedCode = MultiplayerRoom.generateCode();
        EditText name = roomField(box, "Tu nombre",
                prefs.getString("mp_name", "Brandon"), false);
        EditText code = roomField(box, "Código de sala", savedCode, false);
        code.setHint("ODS-XXXXXX");
        EditText pass = roomField(box, "Contraseña (opcional, igual en ambos)", "", true);
        EditText peer = roomField(box, "IP del anfitrión / invitado (solo internet/VPN)",
                prefs.getString("mp_peer", ""), false);
        peer.setHint("Ej. 100.64.1.2 (Tailscale) o IP pública");
        TextView status = new TextView(this);
        status.setTextColor(Color.rgb(180, 255, 180));
        status.setTextSize(14);
        status.setLineSpacing(0, 1.2f);
        status.setPadding(dp(4), dp(12), dp(4), dp(4));
        status.setText(multiplayerRoom.statusText());
        Handler handler = new Handler(Looper.getMainLooper());
        Runnable ticker = new Runnable() {
            @Override public void run() {
                status.setText(multiplayerRoom.statusText());
                handler.postDelayed(this, 1000);
            }
        };
        multiplayerRoom.setListener(() ->
                runOnUiThread(() -> status.setText(multiplayerRoom.statusText())));
        Button newCode = settingsBtn(box, v -> code.setText(MultiplayerRoom.generateCode()));
        newCode.setText("🎲 Generar código nuevo");
        Button hostLan = settingsBtn(box, v -> startRoom(
                MultiplayerRoom.Role.HOST_LAN, name, code, pass, peer, status));
        hostLan.setText("👑 Crear sala en este Wi-Fi");
        Button guestLan = settingsBtn(box, v -> startRoom(
                MultiplayerRoom.Role.GUEST_LAN, name, code, pass, peer, status));
        guestLan.setText("🎮 Unirme en este Wi-Fi con el código");
        Button hostNet = settingsBtn(box, v -> startRoom(
                MultiplayerRoom.Role.HOST_NET, name, code, pass, peer, status));
        hostNet.setText("🌐 Crear sala internet/VPN (yo soy relay)");
        Button guestNet = settingsBtn(box, v -> startRoom(
                MultiplayerRoom.Role.GUEST_NET, name, code, pass, peer, status));
        guestNet.setText("🌐 Unirme por IP internet/VPN");
        Button spectatorLan = settingsBtn(box, v -> startRoom(
                MultiplayerRoom.Role.SPECTATOR_LAN, name, code, pass, peer, status));
        spectatorLan.setText("👁 Espectador en este Wi-Fi (solo estado de sala)");
        Button spectatorNet = settingsBtn(box, v -> startRoom(
                MultiplayerRoom.Role.SPECTATOR_NET, name, code, pass, peer, status));
        spectatorNet.setText("👁 Espectador por IP (solo estado de sala)");
        Button leave = settingsBtn(box, v -> {
            stopRoom();
            status.setText(multiplayerRoom.statusText());
        });
        leave.setText("🚪 Salir de la sala");
        Button shareInvite = settingsBtn(box, v -> shareRoomInvite());
        shareInvite.setText("📤 Compartir invitación (código + IP)");
        Button copyInvite = settingsBtn(box, v -> {
            if (!multiplayerRoom.isActive()) {
                toast("Primero crea o únete a una sala"); return;
            }
            android.content.ClipboardManager cm = (android.content.ClipboardManager)
                    getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(android.content.ClipData
                    .newPlainText("Orange DS", multiplayerRoom.inviteText()));
            toast("Invitación copiada: pégala donde quieras");
        });
        copyInvite.setText("📋 Copiar invitación");
        Button diag = settingsBtn(box, v -> netDiagDialog());
        diag.setText("🩺 Diagnóstico NAT/CGNAT/VPN");
        box.addView(status);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("👥 Multijugador con código de sala")
                .setView(scroll)
                .setPositiveButton("Seguir jugando", null)
                .create();
        dialog.setOnDismissListener(d -> {
            handler.removeCallbacks(ticker);
            multiplayerRoom.setListener(null);
        });
        dialog.show();
        handler.post(ticker);
    }

    private void startRoom(MultiplayerRoom.Role role, EditText name, EditText code,
                           EditText pass, EditText peer, TextView status) {
        String codeRaw = code.getText().toString();
        String pastedCode = MultiplayerRoom.extractCode(codeRaw);
        String roomCode = pastedCode.isEmpty()
                ? MultiplayerRoom.normalizeCode(codeRaw) : pastedCode;
        String password = pass.getText().toString();
        String peerText = peer.getText().toString().trim();
        if (peerText.isEmpty()) {
            String pastedIp = MultiplayerRoom.extractIp(codeRaw);
            if (!pastedIp.isEmpty()) { peerText = pastedIp; peer.setText(pastedIp); }
        }
        if (password.isEmpty()) {
            java.util.regex.Matcher pm = java.util.regex.Pattern
                    .compile("Contraseña\\s*:\\s*(\\S+)").matcher(codeRaw);
            if (pm.find()) { password = pm.group(1); pass.setText(password); }
        }
        String player = name.getText().toString().trim();
        if (!MultiplayerRoom.validCode(roomCode)) {
            status.setText("⚠ Código inválido: usa ODS-XXXXXX.");
            return;
        }
        if ((role == MultiplayerRoom.Role.GUEST_NET
                || role == MultiplayerRoom.Role.SPECTATOR_NET)
                && peerText.isEmpty()) {
            status.setText("⚠ Pon la IP pública o VPN del anfitrión.");
            return;
        }
        code.setText(roomCode);
        final String passwordF = password;
        final String peerTextF = peerText;
        status.setText("Preparando sala " + roomCode + "…");
        new Thread(() -> {
            String peerIp = "";
            if (!peerTextF.isEmpty()
                    && (role == MultiplayerRoom.Role.GUEST_NET
                    || role == MultiplayerRoom.Role.SPECTATOR_NET
                    || role == MultiplayerRoom.Role.HOST_NET)) {
                try {
                    peerIp = java.net.InetAddress.getByName(peerTextF).getHostAddress();
                } catch (Exception e) {
                    runOnUiThread(() -> status.setText(
                            "⚠ IP/host no válido: " + peerTextF));
                    return;
                }
            }
            final String resolvedPeer = peerIp;
            runOnUiThread(() -> {
                String err = multiplayerRoom.start(role, roomCode, passwordF,
                        peerTextF, player);
                if (err != null) {
                    status.setText("⚠ " + err);
                    return;
                }
                boolean spectator =
                        role == MultiplayerRoom.Role.SPECTATOR_LAN
                        || role == MultiplayerRoom.Role.SPECTATOR_NET;
                if (spectator) {
                    // Espectador honesto: canal de control sí, NiFi no.
                    // No se toca el Wi-Fi local del juego ni se entra a
                    // la partida; solo estado/jugadores/ping.
                    Native.setMultiplayerRoom("", "", 0, "");
                } else {
                    int nativeMode = role == MultiplayerRoom.Role.GUEST_LAN ? 1
                            : role == MultiplayerRoom.Role.GUEST_NET ? 3 : 2;
                    Native.setMultiplayerRoom(
                            MultiplayerRoom.roomHashHex(roomCode),
                            MultiplayerRoom.passHashHex(roomCode, passwordF),
                            nativeMode, resolvedPeer);
                    wifiLocal = true;
                }
                prefs.edit().putBoolean(gamePrefix + "wifi_local", !spectator)
                        .putString("mp_code", roomCode)
                        .putString("mp_name", player.isEmpty() ? "Brandon" : player)
                        .putString("mp_peer", peerTextF)
                        .apply();
                applyWifiLock();
                status.setText(multiplayerRoom.statusText());
                toast(spectator
                        ? "Espectador en sala " + roomCode
                                + ": ves estado y jugadores, no la partida"
                        : "Sala " + roomCode
                                + ": ahora entra al multijugador dentro del juego");
            });
        }, "orange-ds-room-start").start();
    }

    private void stopRoom() {
        if (multiplayerRoom != null) multiplayerRoom.stop();
        try { Native.setMultiplayerRoom("", "", 0, ""); } catch (Exception ignored) {}
        toast("Saliste de la sala multijugador");
    }

    // Codificador GIF89a propio: paleta uniforme 3-3-2 + LZW.
    private static class GifEncoder {
        static byte[] encode(List<Bitmap> frames, int delayCs) throws Exception {
            int w = frames.get(0).getWidth();
            int h = frames.get(0).getHeight();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            out.write(new byte[]{'G', 'I', 'F', '8', '9', 'a'});
            writeShort(out, w);
            writeShort(out, h);
            out.write(0xF7); // paleta global 256 colores
            out.write(0);
            out.write(0);
            for (int i = 0; i < 256; i++) {
                int r = ((i >> 5) & 7) * 255 / 7;
                int g = ((i >> 2) & 7) * 255 / 7;
                int b = (i & 3) * 255 / 3;
                out.write(r); out.write(g); out.write(b);
            }
            // NETSCAPE2.0: repetir siempre
            out.write(0x21); out.write(0xFF); out.write(11);
            out.write("NETSCAPE2.0".getBytes("US-ASCII"));
            out.write(3); out.write(1); writeShort(out, 0); out.write(0);
            int[] pixels = new int[w * h];
            byte[] indexed = new byte[w * h];
            for (Bitmap frame : frames) {
                // Graphic Control Extension
                out.write(0x21); out.write(0xF9); out.write(4);
                out.write(0);
                writeShort(out, delayCs);
                out.write(0); out.write(0);
                // Image Descriptor
                out.write(0x2C);
                writeShort(out, 0); writeShort(out, 0);
                writeShort(out, w); writeShort(out, h);
                out.write(0);
                frame.getPixels(pixels, 0, w, 0, 0, w, h);
                for (int i = 0; i < pixels.length; i++) {
                    int p = pixels[i];
                    int r = (p >> 16) & 0xFF, g = (p >> 8) & 0xFF, b = p & 0xFF;
                    indexed[i] = (byte) (((r >> 5) << 5) | ((g >> 5) << 2) | (b >> 6));
                }
                out.write(8); // tamaño mínimo de código LZW
                writeLzw(out, indexed);
                out.write(0); // fin de bloques
            }
            out.write(0x3B);
            return out.toByteArray();
        }

        private static void writeShort(ByteArrayOutputStream out, int v) {
            out.write(v & 0xFF);
            out.write((v >> 8) & 0xFF);
        }

        private static void writeLzw(ByteArrayOutputStream out, byte[] data)
                throws Exception {
            final int clear = 256, eoi = 257;
            HashMap<Integer, Integer> dict = new HashMap<>();
            int nextCode = 258;
            int codeSize = 9;
            BitWriter bw = new BitWriter(out);
            bw.write(clear, codeSize);
            int prefix = data[0] & 0xFF;
            for (int i = 1; i < data.length; i++) {
                int k = data[i] & 0xFF;
                int key = (prefix << 8) | k;
                Integer existing = dict.get(key);
                if (existing != null) {
                    prefix = existing;
                } else {
                    bw.write(prefix, codeSize);
                    if (nextCode < 4096) {
                        dict.put(key, nextCode++);
                        if (nextCode > (1 << codeSize) && codeSize < 12) codeSize++;
                    } else {
                        bw.write(clear, codeSize);
                        dict.clear();
                        nextCode = 258;
                        codeSize = 9;
                    }
                    prefix = k;
                }
            }
            bw.write(prefix, codeSize);
            bw.write(eoi, codeSize);
            bw.flush();
        }

        private static class BitWriter {
            private final ByteArrayOutputStream out;
            private final ByteArrayOutputStream block = new ByteArrayOutputStream();
            private int buffer = 0, bits = 0;

            BitWriter(ByteArrayOutputStream out) { this.out = out; }

            void write(int code, int size) throws Exception {
                buffer |= code << bits;
                bits += size;
                while (bits >= 8) {
                    block.write(buffer & 0xFF);
                    buffer >>= 8;
                    bits -= 8;
                    if (block.size() == 255) flushBlock();
                }
            }

            void flush() throws Exception {
                if (bits > 0) block.write(buffer & 0xFF);
                buffer = 0; bits = 0;
                flushBlock();
            }

            private void flushBlock() throws Exception {
                if (block.size() == 0) return;
                out.write(block.size());
                out.write(block.toByteArray());
                block.reset();
            }
        }
    }

    private void captureCover() {
        new Thread(() -> {
            String msg;
            try {
                Bitmap copy = cropFrontBitmap();
                File dir = new File(getFilesDir(), "covers"); dir.mkdirs();
                File out = new File(dir, romName.replaceAll("(?i)\\.(nds|dsi|ids)$", "") + ".png");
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

    /**
     * v2.27 ZIP sin duplicar: si el juego es una referencia a tu archivo
     * original, se materializa UN temporal en caché en segundo plano
     * (el núcleo carga por ruta) y se borra al salir. La copia interna
     * antigua se usa tal cual.
     */
    private void prepareRomThenStart() {
        File rom = new File(romPath);
        if (!RomRef.isRef(rom)) { startEmu(); return; }
        toast("Preparando juego desde tu archivo original, sin duplicar…");
        new Thread(() -> {
            try {
                File prepared = RomLoader.materializeTemp(this, rom);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        RomLoader.releaseTemp(prepared);
                        return;
                    }
                    tempRomFile = prepared;
                    romPath = prepared.getAbsolutePath();
                    startEmu();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    toast("No se pudo abrir el juego desde su archivo original: "
                            + e.getMessage());
                    finish();
                });
            }
        }, "orange-ds-prepare-rom").start();
    }

    private void startEmu() {
        try { Native.setMultiplayerRoom("", "", 0, ""); } catch (Exception ignored) {}
        String libDir = getApplicationInfo().nativeLibraryDir;
        File sys = new File(getFilesDir(), "system"); sys.mkdirs();
        File sav = new File(getFilesDir(), "saves"); sav.mkdirs();

        // Precheck DSi: sin BIOS/firmware/NAND en system/ se entra en DS
        // con aviso, en vez de fallar o colgarse dentro del núcleo.
        effectiveConsole = consoleMode;
        if (consoleMode == 1) {
            String[] needed = {"dsi_bios7.bin", "dsi_bios9.bin",
                    "dsi_firmware.bin", "dsi_nand.bin"};
            StringBuilder missing = new StringBuilder();
            for (String name : needed) {
                File f = new File(sys, name);
                if (!f.isFile() || f.length() <= 0) {
                    if (missing.length() > 0) missing.append(", ");
                    missing.append(name);
                }
            }
            if (missing.length() > 0) {
                effectiveConsole = 0;
                dsiFallback = true;
                toast("Modo DSi: faltan " + missing + " en system/. "
                        + "Entras en modo DS esta vez");
            }
        }
        if (!bootDirect) {
            boolean hasBios = new File(sys, "bios7.bin").length() > 0
                    && new File(sys, "bios9.bin").length() > 0
                    && new File(sys, "firmware.bin").length() > 0;
            if (!hasBios)
                toast("Arranque al menú DS sin BIOS/firmware: puede no pasar "
                        + "del menú (FreeBIOS). Activa arranque directo si falla");
        }

        applyCoreOptionsBeforeLoad();
        if (!Native.loadCore(libDir + "/libmelonds.so", sys.getAbsolutePath(), sav.getAbsolutePath())) {
            toast("No se pudo cargar el núcleo melonDS");
            finish(); return;
        }
        boolean loaded = false;
        boolean gbaTried = false;
        if (!gbaPath.isEmpty() && new File(gbaPath).isFile()) {
            gbaTried = true;
            loaded = Native.loadGameSpecial(romPath, gbaPath);
            if (!loaded) {
                // El núcleo ya se desinicializó al fallar el slot 2:
                // se reintenta solo DS para no perder la partida.
                loaded = Native.loadGame(romPath);
                if (loaded)
                    toast("La GBA del slot 2 no cargó: sigues solo con el juego DS");
            } else {
                toast("Slot 2 GBA: " + (gbaName.isEmpty()
                        ? new File(gbaPath).getName() : gbaName));
            }
        }
        if (!gbaPath.isEmpty() && !gbaTried)
            toast("La GBA del slot 2 no se encontró: sigues solo con el juego DS");
        if (!gbaTried) loaded = Native.loadGame(romPath);
        if (!loaded) {
            toast("No se pudo cargar la ROM (¿es .nds válida?)");
            Native.unload();
            finish(); return;
        }
        coreAlive = true;
        inputRate = Native.getSampleRate();
        if (inputRate <= 0) inputRate = 32768;
        coreFps = Native.getFps();
        if (coreFps <= 0) coreFps = 59.826;
        if (statesDisabled()) rewindUsable = false;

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

        synchronized (emuLock) {
            for (int i = 0; i < 3; i++) Native.runFrame();
        }
        if (autoState && !statesDisabled()) {
            int r = loadAutoState();
            if (r == 1) toast("Estado automático cargado: sigues donde ibas");
            else if (r == -2) toast("El estado automático anterior cerraba "
                    + "el juego: quedó en cuarentena y entras limpio "
                    + "con tu partida guardada");
            else if (r == -1) toast("Estado automático anterior dañado descartado: "
                    + "entras con tu partida guardada");
        } else if (statesDisabled() && stateFile(".autostate").exists()) {
            toast("Modo DSi: estados y rebobinar no disponibles");
        }
        synchronized (emuLock) {
            applyCheatsLocked();
            Native.runFrame();
            int wh = Native.copyFrameToBitmap(bitmaps[frontBitmap]);
            int w = wh & 0xFFFF, h = (wh >> 16) & 0xFFFF;
            if (w > 0 && h > 0) {
                frameW = Math.min(w, bitmaps[frontBitmap].getWidth());
                frameH = Math.min(h, bitmaps[frontBitmap].getHeight());
            }
        }
        short[] discard = new short[8192];
        while (Native.drainAudio(discard) > 0) { /* descartar audio de arranque */ }

        requestAudioFocus();
        if (!createAudioTrack())
            toast("Audio no disponible en este momento: el juego sigue en silencio");
        if (!audioOn)
            toast("🔇 Audio silenciado en este juego: actívalo en ⚙ Ajustes → Audio");
        else if (streamVolumePct() == 0)
            toast("🔇 Volumen multimedia en 0: sube con los botones del teléfono");

        running = true;
        updateKeepScreenOn();
        updateBattery();
        applyWifiLock();
        if (wifiLocal)
            toast("WiFi local activado: multijugador local en tu red "
                    + "(no es Nintendo WFC)");
        if (micReal) startMic();
        startRaPoller();
        inputManager = (android.hardware.input.InputManager)
                getSystemService(INPUT_SERVICE);
        if (inputManager != null)
            inputManager.registerInputDeviceListener(padListener, null);
        emuThread = new Thread(this::emuLoop, "orange-ds-emu");
        emuThread.setPriority(Thread.MAX_PRIORITY - 1);
        emuThread.start();
    }


    // Foco de audio + ruta real (altavoz/auriculares/Bluetooth). Sin foco,
    // Android puede dejar el AudioTrack en pausa o inaudible.
    private void requestAudioFocus() {
        if (audioManager == null)
            audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (audioManager == null) return;
        try {
            if (audioFocusRequest == null) {
                AudioAttributes attrs = new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build();
                audioFocusRequest = new AudioFocusRequest.Builder(
                        AudioManager.AUDIOFOCUS_GAIN)
                        .setAudioAttributes(attrs)
                        .setOnAudioFocusChangeListener(change -> {
                            // v2.24: el foco manda. Antes flush/ensure
                            // volvían a dar play() tras perder el foco
                            // (llamada/otra app) y el juego sonaba encima.
                            synchronized (audioLock) {
                                if (change == AudioManager.AUDIOFOCUS_GAIN) {
                                    audioFocusHeld = true;
                                    audioDucked = false;
                                    audioFlushRequested = true;
                                    if (audio != null && audioOn && !paused) {
                                        try { audio.setVolume(1f); audio.play(); }
                                        catch (Exception ignored) {}
                                    }
                                } else if (change
                                        == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
                                    audioDucked = true;
                                    if (audio != null) {
                                        try { audio.setVolume(0.3f); }
                                        catch (Exception ignored) {}
                                    }
                                } else {
                                    audioFocusHeld = false;
                                    audioDucked = false;
                                    if (audio != null) {
                                        try { audio.pause(); audio.flush(); }
                                        catch (Exception ignored) {}
                                    }
                                }
                            }
                        })
                        .build();
            }
            int r = audioManager.requestAudioFocus(audioFocusRequest);
            audioFocusHeld = r == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        } catch (Exception ignored) {}
    }

    private void abandonAudioFocus() {
        audioFocusHeld = false;
        audioDucked = false;
        if (audioManager != null && audioFocusRequest != null) {
            try { audioManager.abandonAudioFocusRequest(audioFocusRequest); }
            catch (Exception ignored) {}
        }
    }

    private String audioRouteLabel() {
        try {
            if (audioManager == null) return "salida del sistema";
            boolean speaker = false;
            for (AudioDeviceInfo d : audioManager.getDevices(
                    AudioManager.GET_DEVICES_OUTPUTS)) {
                int t = d.getType();
                if (t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                        || t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                        || t == AudioDeviceInfo.TYPE_BLE_HEADSET
                        || t == AudioDeviceInfo.TYPE_BLE_SPEAKER)
                    return "Bluetooth";
                if (t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                        || t == AudioDeviceInfo.TYPE_WIRED_HEADSET
                        || t == AudioDeviceInfo.TYPE_USB_HEADSET
                        || t == AudioDeviceInfo.TYPE_USB_DEVICE)
                    return "auriculares";
                if (t == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) speaker = true;
            }
            return speaker ? "altavoz" : "salida del sistema";
        } catch (Exception e) {
            return "salida del sistema";
        }
    }

    private int streamVolumePct() {
        try {
            if (audioManager == null) return -1;
            int max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            int cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC);
            return max > 0 ? Math.round(cur * 100f / max) : -1;
        } catch (Exception e) { return -1; }
    }

    private String audioDiag() {
        AudioTrack track = audio;
        String state = track == null ? "sin pista"
                : track.getPlayState() == AudioTrack.PLAYSTATE_PLAYING
                ? "sonando" : "pausada";
        return audioConfigLabel + " · " + state + " · foco "
                + (audioFocusHeld ? "sí" : "no") + " · " + audioRouteLabel()
                + " · vol. tel. " + streamVolumePct() + "% · pico "
                + audioPeak + (audioPeak == 0 && audioSamplesIn > 32768
                ? " (el núcleo entrega silencio)" : "");
    }

    private boolean createAudioTrack() {
        synchronized (audioLock) { return createAudioTrackLocked(); }
    }

    private boolean createAudioTrackLocked() {
        try {
            if (audio != null) {
                try { audio.stop(); } catch (Exception ignored) {}
                try { audio.release(); } catch (Exception ignored) {}
                audio = null;
            }
            // v2.22: configuraciones en cascada. La anterior (48 kHz +
            // LOW_LATENCY + buffer 64 KB) en algunos equipos crea la
            // pista pero no suena; el watchdog rota a la siguiente.
            int nativeRate = OUTPUT_RATE;
            try {
                String prop = audioManager != null ? audioManager.getProperty(
                        AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE) : null;
                if (prop != null) nativeRate = Integer.parseInt(prop);
            } catch (Exception ignored) {}
            int rate; int perf; int bufMult; String label;
            switch (audioConfigIdx % 3) {
                case 1: rate = 48000; perf = AudioTrack.PERFORMANCE_MODE_NONE;
                    bufMult = 4; label = "48 kHz normal"; break;
                case 2: rate = 44100; perf = AudioTrack.PERFORMANCE_MODE_LOW_LATENCY;
                    bufMult = 2; label = "44,1 kHz baja latencia"; break;
                default: rate = nativeRate > 0 ? nativeRate : OUTPUT_RATE;
                    perf = AudioTrack.PERFORMANCE_MODE_NONE;
                    bufMult = 4; label = rate + " Hz nativo"; break;
            }
            outputRate = rate;
            audioConfigLabel = label;
            int minBuf = AudioTrack.getMinBufferSize(rate,
                    AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
            if (minBuf <= 0) minBuf = 8192;
            audio = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setSampleRate(rate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                    .setBufferSizeInBytes(Math.max(minBuf * bufMult, 65536))
                    .setPerformanceMode(perf)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build();
            if (audio.getState() != AudioTrack.STATE_INITIALIZED)
                throw new IllegalStateException("AudioTrack no inicializado");
            audio.setVolume(audioDucked ? 0.3f : 1f);
            // v2.24: crear la pista en pausa/sin foco no la deja sonando;
            // al volver, onResume/foco/ensure la arrancan.
            if (audioOn && !paused && audioFocusHeld) audio.play();
            else if (!audioFocusHeld && !paused && audioOn) {
                // Arranque: el foco se pidió justo antes; si Android lo
                // concede con retraso, el listener da play. Si ya lo
                // concedió, audioFocusHeld sería true.
                try { audio.pause(); } catch (Exception ignored) {}
            }
            if (paused || !audioOn) {
                try { audio.pause(); } catch (Exception ignored) {}
            }
            audioFramesWritten = Integer.toUnsignedLong(
                    audio.getPlaybackHeadPosition());
            audioHeadLast = audioFramesWritten;
            audioStuckChecks = 0;
            pendingFrames = 0;
            pendingOutFrames = 0;
            resamplePos = 0;
            smoothedRatio = -1;
            audioBroken = false;
            audioSamplesLastCheck = audioSamplesIn;
            return audio.getState() == AudioTrack.STATE_INITIALIZED;
        } catch (Exception e) {
            if (audio != null) {
                try { audio.release(); } catch (Exception ignored) {}
                audio = null;
            }
            return false;
        }
    }

    // Cada ~1 s: si la pista murió, quedó en pausa o perdió el foco, se
    // recrea/reanuda en vez de quedarse en silencio para siempre.
    private void ensureAudioPlaying() {
        if (!audioOn || paused) return;
        if (!audioFocusHeld && !audioDucked) {
            requestAudioFocus();
            // v2.24: sin foco no se fuerza play(): sería sonar encima de
            // una llamada u otra app. El listener reanuda al recuperarlo.
            if (!audioFocusHeld) return;
        }
        synchronized (audioLock) {
            if (audio == null || audioBroken
                    || audio.getState() != AudioTrack.STATE_INITIALIZED) {
                if (!createAudioTrackLocked()) {
                    audioConfigIdx++;
                    createAudioTrackLocked();
                }
                return;
            }
            if (audio.getPlayState() != AudioTrack.PLAYSTATE_PLAYING) {
                try {
                    audio.flush();
                    audio.setVolume(audioDucked ? 0.3f : 1f);
                    audio.play();
                    audioFramesWritten = Integer.toUnsignedLong(
                            audio.getPlaybackHeadPosition());
                    audioHeadLast = audioFramesWritten;
                    audioStuckChecks = 0;
                    audioSamplesLastCheck = audioSamplesIn;
                } catch (Exception e) {
                    audioConfigIdx++;
                    createAudioTrackLocked();
                }
                return;
            }
            // Watchdog v2.22, acotado en v2.24: solo si el núcleo entregó
            // muestras nuevas desde la última revisión y estamos en una
            // velocidad con audio. A 4x/8x o con el juego en silencio la
            // cabeza se para legítimamente y recrear la pista en bucle
            // solo rotaba configuraciones.
            long head = Integer.toUnsignedLong(audio.getPlaybackHeadPosition());
            boolean newSamples = audioSamplesIn > audioSamplesLastCheck;
            audioSamplesLastCheck = audioSamplesIn;
            if (speedFactor <= 2 && newSamples && head == audioHeadLast) {
                if (++audioStuckChecks >= 2) {
                    audioStuckChecks = 0;
                    audioConfigIdx++;
                    if (createAudioTrackLocked() && !audioRecoveredToast) {
                        audioRecoveredToast = true;
                        runOnUiThread(() -> toast("🔊 Audio recuperado: "
                                + audioConfigLabel + " · " + audioRouteLabel()));
                    }
                }
            } else {
                audioStuckChecks = 0;
            }
            audioHeadLast = head;
        }
    }

    private int maxAutoSkip() {
        if (thermalGuard && thermalLimited) return 3;
        switch (profile) {
            case 0: return 3;  // rendimiento
            case 1: return 2;  // equilibrado
            case 2: return 1;  // calidad
            case 3: return 2;  // batería
            default:           // auto: según velocidad real sostenida
                return fpsRatio < 0.85 ? 3 : fpsRatio < 0.95 ? 2 : 1;
        }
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
        long lastPlaytimeTick = System.currentTimeMillis();
        int hudTicks = 0;

        while (running) {
            if (paused) {
                if (audioGateWasOpen) { flushAudioQueue(); audioGateWasOpen = false; }
                try { Thread.sleep(180); } catch (InterruptedException ignored) {}
                next = System.nanoTime();
                fpsStart = next;
                coreFrames = 0;
                displayedFrames = 0;
                // v2.24: no arrastrar fpsRatio/skip de antes de la pausa;
                // al volver no debe saltar frames por una medición vieja.
                fpsRatio = 1;
                skipCountdown = 0;
                currentSkip = 0;
                lastPlaytimeTick = System.currentTimeMillis();
                continue;
            }
            boolean audioGateOpen = audioOn && speedFactor <= 2;
            if (audioFlushRequested || audioGateOpen != audioGateWasOpen) {
                flushAudioQueue();
                audioFlushRequested = false;
                audioGateWasOpen = audioGateOpen;
            }
            // v2.18: relojes solo cada ~1 s de frames, no cada frame:
            // en acción pesada cada llamada cuenta y batería/thermal
            // no cambian a 60 Hz. El guardado .sav sigue cada 20 s.
            if ((frameIndex & 63) == 0) {
                long nowSav = System.nanoTime();
                if (nowSav - lastSavCheck >= 20_000_000_000L) {
                    lastSavCheck = nowSav;
                    maybeAutoSaveRam();
                }
                long nowMs = System.currentTimeMillis();
                if (nowMs - lastPlaytimeTick >= 1000) {
                    playtimeSec += (nowMs - lastPlaytimeTick) / 1000;
                    lastPlaytimeTick = nowMs;
                    if (playtimeSec % 10 == 0) persistPlaytime();
                }
            }

            // Turbo A/B: alterna cada 2 frames mientras se mantiene.
            if (turboA || turboB) {
                boolean phase = ((frameIndex / 2) % 2) == 0;
                if (phase != turboPhase) {
                    turboPhase = phase;
                    if (turboA) applyButton(A);
                    if (turboB) applyButton(B);
                }
            }
            // Stylus virtual con analógico derecho + botón touch (R3).
            if (analogRx != 0 || analogRy != 0) {
                stylusFx = Math.max(0f, Math.min(1f, stylusFx + analogRx * 0.02f));
                stylusFy = Math.max(0f, Math.min(1f, stylusFy + analogRy * 0.02f));
                // Solo repintar si el cursor se ve; si no, el frame del
                // juego ya repinta y esto era un invalidate extra/frame.
                if (gameView != null
                        && (padStylusVisible || effectiveBtn[TOUCHBTN]))
                    gameView.postInvalidate();
            }
            if (effectiveBtn[TOUCHBTN]
                    && (gameView == null || gameView.touchPointer < 0)) {
                int[] c = touchFrameCoords(stylusFx, stylusFy);
                Native.setTouch(true, c[0], c[1]);
                padTouching = true;
            } else if (padTouching
                    && (gameView == null || gameView.touchPointer < 0)) {
                Native.setTouch(false, 0, 0);
                padTouching = false;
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
            // A 4x/8x no hace falta pintar cada frame.
            if (!skip && speedFactor >= 8 && frameIndex % 4 != 0) skip = true;
            else if (!skip && speedFactor >= 4 && frameIndex % 2 != 0) skip = true;
            // v2.17 frameskip real: el render 3D de este frame se ve en
            // el siguiente; solo se salta si ese también se salta, así
            // el frame mostrado nunca trae el 3D viejo. En automático,
            // skipCountdown ya quedó decrementado: >0 = el siguiente
            // también se salta. En fijo, patrón por índice.
            boolean nextSkip;
            if (frameskipMode > 0)
                nextSkip = ((frameIndex + 1) % (frameskipMode + 1)) != 0;
            else if (frameskipMode < 0)
                nextSkip = skipCountdown > 0;
            else
                nextSkip = speedFactor >= 4;
            Native.setSkipRender(skip, skip && nextSkip);

            long frameStart = System.nanoTime();
            synchronized (emuLock) {
                applyCheatsLocked();
                Native.runFrame();
            }
            long coreNs = System.nanoTime() - frameStart;

            int n;
            while ((n = Native.drainAudio(audioIn)) > 0) {
                if (audioOn && audio != null && speedFactor <= 2)
                    writeAudio(audioIn, n, audioOut);
            }

            if (!skip) {
                int back = 1 - frontBitmap;
                int wh = Native.copyFrameToBitmap(bitmaps[back]);
                int w = wh & 0xFFFF, h = (wh >> 16) & 0xFFFF;
                if (w > 0 && h > 0) {
                    frameW = Math.min(w, bitmaps[back].getWidth());
                    frameH = Math.min(h, bitmaps[back].getHeight());
                    synchronized (bitmapLock) { frontBitmap = back; }
                    displayedFrames++;
                    gameView.postInvalidate();
                }
            }

            coreFrames++;
            frameIndex++;
            if (autoStateMarkerPending
                    && ++autoStateSafeFrames >= 180) {
                clearAutoStateMarker();
                Log.i("OrangeDS", "Autostate validado tras 180 frames");
            }
            if (frameIndex % 120 == 0) ensureAudioPlaying();
            // v2.18: capturas solo si están activas; thermal/batería
            // cada ~10 s de frames (antes: reloj cada frame).
            if (rewindOn) maybeCaptureRewind();
            if (gifRecording) maybeCaptureGifFrame();
            if (mp4Recording) maybeCaptureMp4Frame();
            if (tvMode != 0) maybeUpdateTvFrame();
            if (frameIndex % 600 == 0) maybeCheckThermal();

            // EMA solo con frames pintados (los saltados miden menos).
            // v2.17: el salto ya es real en el núcleo, así que reacciona
            // antes y más decidido: en acción pesada (Metal Slug bajaba
            // a 24 FPS con salto 2 que no saltaba render) se llega al
            // máximo sin esperar a que el audio se corte, y se baja en
            // cuanto el frame pintado vuelve a caber en el presupuesto.
            if (!skip) coreNsEma += (coreNs - coreNsEma) * 0.35;
            if (frameskipMode < 0 && !skip && speedFactor == 1) {
                int max = maxAutoSkip();
                if (coreNsEma > targetNs * 1.35 || fpsRatio < 0.72)
                    skipCountdown = max;
                else if (coreNsEma > targetNs * 1.05 || fpsRatio < 0.86)
                    skipCountdown = Math.min(2, max);
                else if (coreNsEma > targetNs * 0.88)
                    skipCountdown = Math.min(1, max);
                else if (coreNsEma < targetNs * 0.80 && fpsRatio > 0.97)
                    // v2.18: si la escena se aligera (fin de una
                    // explosión en Metal Slug), deja de saltar ya en
                    // vez de agotar el countdown: más frames visibles
                    // sin tocar el ritmo del núcleo ni el audio.
                    skipCountdown = 0;
            }

            long now = System.nanoTime();
            if (now - fpsStart >= 500_000_000L) {
                double fps = coreFrames * 1e9 / (now - fpsStart);
                double shown = displayedFrames * 1e9 / (now - fpsStart);
                fpsRatio = fps / coreFps / speedFactor;
                // v2.12: sin HUD visible ni grabación no se formatea
                // texto cada 500 ms; fpsRatio sí se sigue calculando
                // porque lo usa el frameskip automático.
                if (!showFps && !batteryHud && !gifRecording && !mp4Recording) {
                    coreFrames = 0;
                    displayedFrames = 0;
                    fpsStart = now;
                } else {
                double speedPct = fps / coreFps * 100.0;
                String skipLabel = frameskipMode < 0
                        ? "auto " + currentSkip
                        : String.valueOf(frameskipMode);
                StringBuilder hud = new StringBuilder(String.format(Locale.US,
                        "FPS %.1f/%.1f · %.0f%% · ver %.0f · salto %s · x%s",
                        fps, coreFps, speedPct, shown, skipLabel, speedLabel()));
                if (batteryHud && batteryPct >= 0)
                    hud.append(" · 🔋").append(batteryPct).append('%');
                if (gifRecording) hud.append(" · ●GIF");
                if (mp4Recording) hud.append(" · ●MP4");
                if (batteryTempTenths > 0)
                    hud.append(String.format(Locale.US, " · %.1f°C", batteryTempTenths / 10.0));
                if (thermalLimited) hud.append(" · calor: salto auto");
                if (!audioOn) hud.append(" · 🔇 silencio en ajustes");
                else if (streamVolumePct() == 0) hud.append(" · 🔇 vol. 0");
                String nextHud = hud.toString();
                boolean hudChanged = !nextHud.equals(hudText);
                hudText = nextHud;
                coreFrames = 0;
                displayedFrames = 0;
                fpsStart = now;
                // La batería la refresca maybeCheckThermal cada 10 s;
                // aquí se duplicaba la misma consulta.
                hudTicks++;
                if (hudChanged)
                    gameView.postInvalidate();
                }
            }

            next += Math.round(targetNs / speedFactor);
            long sleep = next - System.nanoTime();
            if (sleep > 0) {
                // v2.24: parkNanos puede despertar antes de tiempo; sin
                // re-esperar hasta el deadline el núcleo corría por
                // encima de 59,826 fps en ráfagas (ritmo/audio irregular).
                while (running && !paused) {
                    long remain = next - System.nanoTime();
                    if (remain <= 0) break;
                    java.util.concurrent.locks.LockSupport.parkNanos(remain);
                }
            } else if (sleep < -targetNs) {
                next = System.nanoTime();
                if (frameskipMode < 0 && skipCountdown == 0)
                    skipCountdown = 1;
            }
        }
    }

    private void flushAudioQueue() {
        synchronized (audioLock) {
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
                    // v2.24: sin foco no se reanuda (ver listener).
                    if (audioOn && !paused && (audioFocusHeld || audioDucked)) {
                        audio.setVolume(audioDucked ? 0.3f : 1f);
                        audio.play();
                    }
                    audioFramesWritten = Integer.toUnsignedLong(audio.getPlaybackHeadPosition());
                    audioHeadLast = audioFramesWritten;
                    audioStuckChecks = 0;
                    audioSamplesLastCheck = audioSamplesIn;
                } catch (Exception ignored) {}
            }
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
            if (blank) return;
        }
        int hash = java.util.Arrays.hashCode(ram);
        if (saveRamHashKnown && hash == lastSaveRamHash) return;
        savWriteBusy = true;
        new Thread(() -> {
            try {
                // v2.24: el hash solo se marca si la escritura se
                // verificó; si falló, el siguiente chequeo reintenta.
                if (writeSaveRamAtomic(ram)) {
                    lastSaveRamHash = hash;
                    saveRamHashKnown = true;
                }
            } finally { savWriteBusy = false; }
        }, "sav-autosave").start();
    }

    private boolean writeSaveRamAtomic(byte[] ram) {
        File tmp = new File(saveFile.getAbsolutePath()
                + ".tmp-" + System.nanoTime());
        try {
            try (FileOutputStream os = new FileOutputStream(tmp)) {
                os.write(ram);
                os.getFD().sync();
            }
            return tmp.length() == ram.length && tmp.renameTo(saveFile)
                    && saveFile.length() == ram.length;
        } catch (Exception ignored) {
            return false;
        } finally {
            if (tmp.exists()) tmp.delete();
        }
    }

    private void writeAudio(short[] in, int count, short[] out) {
        synchronized (audioLock) { writeAudioLocked(in, count, out); }
    }

    private void writeAudioLocked(short[] in, int count, short[] out) {
        if (audio == null) return;
        int inFrames = count / 2;
        if (inFrames <= 0) return;
        audioSamplesIn += inFrames;
        for (int i = 0; i < count; i += 16) {
            int v = Math.abs((int) in[i]);
            if (v > audioPeak) audioPeak = v;
        }
        flushPendingOut();
        long queued = audioFramesWritten
                - Integer.toUnsignedLong(audio.getPlaybackHeadPosition());
        if (queued < 0) queued = 0;
        if (queued > 24000) {
            // Cola atorada (p. ej. pista pausada por el sistema): se vacía
            // y se sigue con el audio actual, no se descarta en silencio.
            flushAudioQueue();
            if (audio == null) return;
        }
        if (pendingFrames + inFrames > pendingAudio.length / 2) {
            pendingFrames = 0;
            resamplePos = 0;
        }
        System.arraycopy(in, 0, pendingAudio, pendingFrames * 2, inFrames * 2);
        pendingFrames += inFrames;

        double base = (double) inputRate / outputRate * speedFactor;
        // Ajuste fino de reloj v2.17: cola objetivo ~150 ms (antes
        // 100) y estiramiento asimétrico: si la cola se está vaciando
        // porque el núcleo va lento, se consume hasta 2% más despacio
        // (tono apenas perceptible) en vez de quedarse sin muestras y
        // distorsionar por underrun; si sobra cola, máximo +0,6% para
        // no deformar el tono como el viejo -16%/+6%.
        double target = outputRate * 0.15; // ~150 ms de cola
        double err = (queued - target) / target;
        double adj = err < 0
                ? Math.max(-0.02, err * 0.03)
                : Math.min(0.006, err * 0.01);
        double desired = base * (1.0 + adj);
        if (smoothedRatio < 0) smoothedRatio = desired;
        smoothedRatio += (desired - smoothedRatio) * 0.05;
        double ratio = smoothedRatio;

        // v2.18: remuestreo en float con volumen/limitador en línea
        // (antes: double + llamada limit() por muestra, ~96k/s).
        // Mismo algoritmo lineal y mismo soft-clip que v2.17.
        int outFrames = 0;
        int maxOut = out.length / 2;
        float vol = audioVolume;
        float ratioF = (float) ratio;
        float pos = (float) resamplePos;
        int limitFrames = pendingFrames - 1;
        while (outFrames < maxOut) {
            int i = (int) pos;
            if (i >= limitFrames) break;
            float frac = pos - i;
            int idx = i * 2;
            int a = pendingAudio[idx], b = pendingAudio[idx + 2];
            int c = pendingAudio[idx + 1], d = pendingAudio[idx + 3];
            float l = (a + (b - a) * frac) * vol;
            float r = (c + (d - c) * frac) * vol;
            if (l > 30000f) l = 30000f + (l - 30000f) * 0.25f;
            else if (l < -30000f) l = -30000f + (l + 30000f) * 0.25f;
            if (r > 30000f) r = 30000f + (r - 30000f) * 0.25f;
            else if (r < -30000f) r = -30000f + (r + 30000f) * 0.25f;
            out[outFrames * 2] = (short) Math.max(-32768f, Math.min(32767f, l));
            out[outFrames * 2 + 1] = (short) Math.max(-32768f, Math.min(32767f, r));
            outFrames++;
            pos += ratioF;
        }
        resamplePos = pos;

        int consumed = Math.min((int) resamplePos, pendingFrames);
        if (consumed > 1) consumed--;
        if (consumed > 0) {
            int remain = pendingFrames - consumed;
            System.arraycopy(pendingAudio, consumed * 2, pendingAudio, 0, remain * 2);
            pendingFrames = remain;
            resamplePos -= consumed;
        }

        if (outFrames > 0) {
            int written = audio.write(out, 0, outFrames * 2, AudioTrack.WRITE_NON_BLOCKING);
            if (written < 0) { audioBroken = true; written = 0; }
            written &= ~1;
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
        if (written < 0) { audioBroken = true; pendingOutFrames = 0; return; }
        if (written == 0) return;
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
        if (v > 30000) v = 30000 + (v - 30000) * 0.25;
        else if (v < -30000) v = -30000 + (v + 30000) * 0.25;
        if (v > 32767) v = 32767;
        else if (v < -32768) v = -32768;
        return (short) v;
    }

    private TextView sectionLabel(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(theme.accent);
        t.setTextSize(14);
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
        b.setLineSpacing(0, 1.12f);
        // Texto completo: con letra grande la etiqueta crece en alto
        // en vez de cortarse con puntos suspensivos.
        b.setMinHeight(dp(52));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(theme.settingsBtn);
        bg.setCornerRadius(dp(10));
        bg.setStroke(dp(1), theme.accentArgb(140));
        b.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(3), 0, dp(3));
        b.setLayoutParams(lp);
    }

    private Button settingsBtn(LinearLayout box, View.OnClickListener listener) {
        Button b = new Button(this);
        styleSettingsButton(b);
        if (listener != null) b.setOnClickListener(listener);
        box.addView(b);
        return b;
    }

    private String onOff(boolean v) { return v ? "Sí" : "No"; }

    private String presetName() {
        switch (screenMode) {
            case 1: return "Lado a lado (llenar)";
            case 4: return "Grande superior + pequeña inferior";
            case 5: return "Grande inferior + pequeña superior";
            case 2: return "Solo superior (llenar)";
            case 3: return "Solo inferior táctil (llenar)";
            default: return "Doble movable (100% = media pantalla en horizontal)";
        }
    }

    /** Perfil C75 en juego: aplica y guarda por juego sin tocar
     *  controles/pantallas/trucos. Interno sigue 1x honesto. */
    private void applyC75ProfileInGame() {
        profile = 0;
        frameskipMode = -1;
        jitOn = DeviceCompat.jitAvailable();
        jitBlock = 32;
        threadedOn = true;
        audioOn = true;
        audioVolume = 1f;
        presentationScale = 1;
        presentationMode = 0;
        thermalGuard = true;
        rewindOn = false;
        clearRewind();
        prefs.edit()
                .putInt(gamePrefix + "profile", profile)
                .putInt(gamePrefix + "frameskip", frameskipMode)
                .putBoolean(gamePrefix + "jit", jitOn)
                .putInt(gamePrefix + "jit_block", jitBlock)
                .putBoolean(gamePrefix + "threaded", threadedOn)
                .putBoolean(gamePrefix + "audio", audioOn)
                .putFloat(gamePrefix + "volume", audioVolume)
                .putFloat(gamePrefix + "audio_volume", audioVolume)
                .putInt(gamePrefix + "presentation_scale", presentationScale)
                .putInt(gamePrefix + PresentationMode.PREF_KEY, presentationMode)
                .putBoolean(gamePrefix + "thermal_guard", thermalGuard)
                .putBoolean(gamePrefix + "rewind", rewindOn)
                .apply();
        applyLiveCoreOptions();
        audioFlushRequested = true;
        toast("Perfil C75 aplicado: Rendimiento, frameskip auto, JIT 32, "
                + "hilos, audio 100%, presentación 1x, protección por calor "
                + "(JIT/bloque aplican al reabrir el juego)");
    }

    private void showSettings() {
        // v2.31: doble toque en ⚙/Atrás no apila dos Ajustes.
        if (settingsOpen) return;
        updateBattery();
        paused = true;
        settingsOpen = true;
        clearInputs();
        updateKeepScreenOn();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), dp(8));

        // Se crean en orden de secciones; refresh() pone las etiquetas.
        box.addView(sectionLabel("PARTIDA"));
        Button restartBtn = settingsBtn(box, null);
        Button saveStateBtn = settingsBtn(box, v -> stateDialog(true));
        Button loadStateBtn = settingsBtn(box, v -> stateDialog(false));
        Button autoStateBtn = settingsBtn(box, null);
        Button speedBtn = settingsBtn(box, null);
        Button rewindBtn = settingsBtn(box, null);
        Button rewind2Btn = settingsBtn(box, v -> rewindSeconds(2));
        Button rewind10Btn = settingsBtn(box, v -> rewindSeconds(10));
        Button shotBtn = settingsBtn(box, v -> captureScreenshot());
        Button shareShotBtn = settingsBtn(box, v -> captureScreenshot(true));
        Button gifBtn = settingsBtn(box, v -> startGif());
        Button mp4Btn = settingsBtn(box, v -> startMp4());
        Button notesBtn = settingsBtn(box, v -> notesDialog());
        Button coverBtn = settingsBtn(box, v -> captureCover());
        Button playtimeBtn = settingsBtn(box, null);
        Button cheatsBtn = settingsBtn(box, v -> cheatsDialog());
        Button raBtn = settingsBtn(box, v -> raDialog());
        Button macroRunBtn = settingsBtn(box, v -> runMacro());
        Button macroRecordBtn = settingsBtn(box, null);
        Button macroEditBtn = settingsBtn(box, v -> macroDialog());

        box.addView(sectionLabel("PANTALLAS"));
        Button screenModeBtn = settingsBtn(box, null);
        Button presetBtn = settingsBtn(box, null);
        Button layoutBtn = settingsBtn(box, null);
        Button filterBtn = settingsBtn(box, null);
        Button moveTopBtn = settingsBtn(box, null);
        Button moveBottomBtn = settingsBtn(box, null);
        Button topSizeBtn = settingsBtn(box, null);
        Button bottomSizeBtn = settingsBtn(box, null);
        Button resetScreenBtn = settingsBtn(box, null);
        Button stylusZoomBtn = settingsBtn(box, null);
        Button fpsBtn = settingsBtn(box, null);
        Button batteryBtn = settingsBtn(box, null);
        Button presentationBtn = settingsBtn(box, null);
        Button internalResBtn = settingsBtn(box, null);
        Button glBtn = settingsBtn(box, null);
        Button tvBtn = settingsBtn(box, null);
        Button thermalBtn = settingsBtn(box, null);
        Button textureBtn = settingsBtn(box, v -> pickTexture());

        box.addView(sectionLabel("CONTROLES"));
        Button moveBtn = settingsBtn(box, null);
        Button hideShowBtn = settingsBtn(box, null);
        Button ctrlProfileBtn = settingsBtn(box, null);
        Button ctrlStyleBtn = settingsBtn(box, null);
        Button ctrlColorBtn = settingsBtn(box, null);
        Button ctrlShapeBtn = settingsBtn(box, null);
        Button analogBtn = settingsBtn(box, null);
        Button sizeBtn = settingsBtn(box, null);
        Button alphaBtn = settingsBtn(box, null);
        Button resetCtrlBtn = settingsBtn(box, null);
        Button vibrationBtn = settingsBtn(box, null);
        Button turboABtn = settingsBtn(box, null);
        Button turboBBtn = settingsBtn(box, null);
        Button padSwapBtn = settingsBtn(box, null);
        Button remapBtn = settingsBtn(box, v -> remapDialog());
        Button micRealBtn = settingsBtn(box, null);
        Button micTypeBtn = settingsBtn(box, null);
        Button micVoiceBtn = settingsBtn(box, null);

        box.addView(sectionLabel("RENDIMIENTO Y AUDIO"));
        Button profileBtn = settingsBtn(box, null);
        Button c75Btn = settingsBtn(box, v -> applyC75ProfileInGame());
        Button skipBtn = settingsBtn(box, null);
        Button audioBtn = settingsBtn(box, null);
        Button volumeBtn = settingsBtn(box, null);
        Button audioTestBtn = settingsBtn(box, null);
        Button jitBtn = settingsBtn(box, null);
        Button jitBlockBtn = settingsBtn(box, null);
        Button threadedBtn = settingsBtn(box, null);
        TextView rendererNote = new TextView(this);
        rendererNote.setText("Renderer software 1x (256x192 por pantalla). "
                + "El OpenGL interno del núcleo pide GL core 3.1/GLSL 140 "
                + "de escritorio y Android trae OpenGL ES: sin resolución "
                + "interna 3D. La presentación OpenGL ES 3.0 escala y "
                + "filtra en GPU el frame 1x.\n"
                + "Este equipo: " + DeviceCompat.summary(this) + ".\n"
                + "Orange DS por zakponeck · vargvikernes05@gmail.com\n"
                + "Núcleo melonDS de Arisotura y colaboradores (GPL-3.0). "
                + "Sin juegos ni BIOS incluidos.\n"
                + "Tema de la interfaz: " + theme.name()
                + " (se cambia en Ajustes de la biblioteca).");
        rendererNote.setTextColor(theme.textMuted);
        rendererNote.setTextSize(13);
        rendererNote.setLineSpacing(0, 1.2f);
        rendererNote.setPadding(dp(4), dp(6), dp(4), dp(2));
        box.addView(rendererNote);

        box.addView(sectionLabel("CONSOLA (aplica al reabrir el juego)"));
        Button consoleBtn = settingsBtn(box, null);
        Button dsiSdBtn = settingsBtn(box, null);
        Button bootBtn = settingsBtn(box, null);
        Button fwBtn = settingsBtn(box, null);
        Button languageBtn = settingsBtn(box, null);
        Button macBtn = settingsBtn(box, null);
        Button wifiBtn = settingsBtn(box, null);
        Button roomBtn = settingsBtn(box, v -> multiplayerDialog());
        Button onlineBtn = settingsBtn(box, v -> onlineInfoDialog());
        Button diagBtn = settingsBtn(box, v -> netDiagDialog());
        Button gbaBtn = settingsBtn(box, null);
        Button dsiCamBtn = settingsBtn(box, v -> pickDsiCameraPhoto());
        Button dsiLiveBtn = settingsBtn(box, v -> toggleDsiLiveCamera());
        Button shareRoomBtn = settingsBtn(box, v -> shareRoomInvite());

        box.addView(sectionLabel("JUEGO"));
        Button exitBtn = settingsBtn(box, null);

        saveStateBtn.setText(statesDisabled()
                ? "💾 Estado DSi experimental… (intento con respaldo)"
                : "💾 Guardar estado… (10 slots)");
        loadStateBtn.setText("📂 Cargar estado… (10 slots)");
        rewind2Btn.setText("⏪ Rebobinar 2 s");
        rewind10Btn.setText("⏪⏪ Rebobinar 10 s");
        shotBtn.setText("📸 Captura PNG (Imágenes/Orange DS)");
        shareShotBtn.setText("📤 Captura y compartir…");
        gifBtn.setText("🎞 Grabar GIF de 5 s");
        mp4Btn.setText("🎬 Grabar MP4 de 10 s (video, sin audio)");
        notesBtn.setText("📝 Notas y guía offline");
        onlineBtn.setText("🌐 Multijugador / online: qué sí y qué no");
        diagBtn.setText("🩺 Diagnóstico online (NAT/CGNAT por STUN)");
        raBtn.setText("🏆 RetroAchievements en juego (local)…");
        coverBtn.setText("🖼 Usar esta pantalla como portada");
        macroRunBtn.setText("▶ Ejecutar macro (botón M▶)");
        macroEditBtn.setText("✏ Editar macro…");
        moveTopBtn.setText("🖥 Mover pantalla superior (arrastrar · pellizcar · ⚙ terminar)");
        moveBottomBtn.setText("🖥 Mover pantalla inferior (arrastrar · pellizcar · ⚙ terminar)");
        resetScreenBtn.setText("↩ Restablecer pantallas");
        moveBtn.setText("✋ Editar controles (mover a cualquier punto · pellizcar tamaño · 👁 ocultar/mostrar)");
        resetCtrlBtn.setText("↩ Restablecer acomodo y mostrar ocultos " + ("port".equals(orientKey()) ? "vertical" : "horizontal") + " (perfil " + ctrlProfile + ")");
        remapBtn.setText("🎮 Remapear mando físico…");
        textureBtn.setOnLongClickListener(v -> {
            if (textureFile().delete()) {
                textureBmp = null;
                toast("Textura/marco quitado");
                gameView.postInvalidate();
            }
            return true;
        });
        restartBtn.setText("↻ Reiniciar juego");
        exitBtn.setText("Salir");

        Runnable refresh = () -> {
            autoStateBtn.setText("Estado automático al salir/volver: " + onOff(autoState)
                    + (statesDisabled() ? " (no en DSi)" : ""));
            speedBtn.setText("Velocidad: x" + speedLabel()
                    + (speedFactor > 2 ? " (sin audio a 4x/8x)"
                    : speedFactor != 1 ? " (audio con tono cambiado)" : ""));
            rewindBtn.setText("Rebobinar (cada 2 s, hasta 30 s): " + onOff(rewindOn)
                    + (statesDisabled() ? " (no en DSi)" : ""));
            playtimeBtn.setText("⏱ Tiempo jugado: " + formatPlaytime(playtimeSec));
            int active = activeCheats == null ? 0 : activeCheats.size();
            cheatsBtn.setText("🃏 Trucos Action Replay… (" + active + " activos)");
            macroRecordBtn.setText(macroRecording
                    ? "⏹ Terminar grabación de macro"
                    : "⏺ Grabar macro con los botones táctiles");
            screenModeBtn.setText("Modo de pantallas: " + SCREEN_MODE_NAMES[screenMode]);
            presetBtn.setText("Preset pantallas: " + presetName()
                    + " (tocar cambia: doble, lado a lado, grande+pequeña, solo una)");
            layoutBtn.setText("Doble movable: "
                    + (layoutMode == 0 ? "Arriba / Abajo" : "Abajo / Arriba"));
            filterBtn.setText("Filtro de pantalla: " + FILTER_NAMES[filter]);
            topSizeBtn.setText("Tamaño pantalla superior: "
                    + Math.round(screenScale[0] * 100) + "% (hasta 400%, pellizca también)");
            bottomSizeBtn.setText("Tamaño pantalla inferior: "
                    + Math.round(screenScale[1] * 100) + "% (hasta 400%, pellizca también)");
            stylusZoomBtn.setText("Lupa stylus al tocar: " + onOff(stylusZoom));
            fpsBtn.setText("Contador FPS: " + (showFps ? "Visible" : "Oculto"));
            batteryBtn.setText("Batería en pantalla: " + onOff(batteryHud)
                    + (batteryPct >= 0 ? " (" + batteryPct + "%)" : ""));
            presentationBtn.setText("🖥 Resolución de presentación: "
                    + PresentationMode.NAMES[presentationMode]
                    + " (interno 1x, no HD)");
            internalResBtn.setText("Resolución interna 3D: 1x (256x192) · 2x/3x no disponible en Android");
            glBtn.setText("Presentación OpenGL ES 3.0 (GPU): " + onOff(glEnabled)
                    + " (escala/filtra en GPU; no sube resolución interna)");
            tvBtn.setText("Pantalla externa / TV: "
                    + new String[]{"Apagada", "Solo superior", "Ambas pantallas"}[tvMode]);
            thermalBtn.setText("Protección por calor/batería: " + onOff(thermalGuard)
                    + (batteryTempTenths > 0
                        ? String.format(Locale.US, " (%.1f°C)", batteryTempTenths / 10.0) : "")
                    + (thermalLimited ? " · limitando salto" : ""));
            int hiddenN = hiddenControlCount();
            hideShowBtn.setText("👁 Ocultar / mostrar botón por botón"
                    + (hiddenN > 0 ? " (" + hiddenN
                            + (hiddenN == 1 ? " oculto" : " ocultos") + ")" : "")
                    + " · perfil " + ctrlProfile + " "
                    + (orientKey().equals("land") ? "horizontal" : "vertical")
                    + " · ⚙ nunca se oculta");
            ctrlProfileBtn.setText("Perfil de controles: " + ctrlProfile + " de 3 · "
                    + (orientKey().equals("land") ? "horizontal" : "vertical")
                    + " (cada perfil/orientación guarda lo suyo)");
            ctrlStyleBtn.setText("🎨 Estilo de controles: "
                    + CTRL_STYLE_NAMES[ctrlStyle]
                    + " (Orange · DS original · GBA · Neón · Cristal)");
            ctrlColorBtn.setText("🌈 Color de controles: "
                    + CTRL_COLOR_NAMES[ctrlColor]);
            ctrlShapeBtn.setText("⬢ Forma de botones: "
                    + CTRL_SHAPE_NAMES[ctrlShape]);
            analogBtn.setText("🕹 Palanca analógica: "
                    + ANALOG_MODE_NAMES[analogMode]
                    + " (la DS no tiene analógico: mueve la cruceta en 8 direcciones)");
            sizeBtn.setText("Tamaño general de botones: "
                    + Math.round(globalCtrlScale() * 100) + "% (sin recortes)");
            alphaBtn.setText("Opacidad general de botones: "
                    + Math.round(globalCtrlAlpha() * 100) + "%");
            vibrationBtn.setText("Vibración al pulsar: " + onOff(vibrationOn));
            turboABtn.setText("Turbo A (mantener = repetir): " + onOff(turboA));
            turboBBtn.setText("Turbo B (mantener = repetir): " + onOff(turboB));
            padSwapBtn.setText("Mando: intercambiar A/B y X/Y: " + onOff(gamepadSwap));
            micRealBtn.setText("Micrófono del teléfono: " + onOff(micReal)
                    + (micVoice ? " (modo voz real)" : " (modo soplido)"));
            micVoiceBtn.setText("Modo micrófono: "
                    + (micVoice ? "Voz real PCM al juego"
                            : "Soplido (ruido generado)"));
            micTypeBtn.setText("Ruido de micrófono: "
                    + (micType == 1 ? "Ruido blanco" : "Soplido"));
            profileBtn.setText("Perfil: " + PROFILE_NAMES[profile]
                    + " (salto auto máx. " + maxAutoSkip() + ")");
            c75Btn.setText("📱 Aplicar perfil recomendado C75");
            skipBtn.setText("Frameskip: " + (frameskipMode < 0
                    ? "Automático" : frameskipMode == 0 ? "Sin saltos"
                    : String.valueOf(frameskipMode)));
            audioBtn.setText("Audio: " + (audioOn ? "Activado · " + audioRouteLabel() : "Silencio")
                    + " (volumen con botones del teléfono)");
            volumeBtn.setText("🔊 Volumen: " + Math.round(audioVolume * 100) + "%");
            audioTestBtn.setText("🔊 Probar sonido y diagnóstico: " + audioDiag());
            jitBtn.setText(DeviceCompat.jitAvailable()
                    ? "JIT: " + onOff(jitOn) + " (aplica al reabrir)"
                    : "JIT: no disponible en " + DeviceCompat.primaryAbi()
                            + " (intérprete, más lento)");
            jitBlockBtn.setText("Bloque JIT: " + jitBlock + " (aplica al reabrir)");
            threadedBtn.setText("Renderer por hilos: " + onOff(threadedOn));
            consoleBtn.setText("Consola: " + (consoleMode == 1 ? "DSi" : "DS")
                    + (consoleMode == 1 && dsiFallback
                    ? " (entró en DS: faltan archivos)" : ""));
            dsiSdBtn.setText("Tarjeta SD DSi: " + onOff(dsiSd));
            bootBtn.setText("Arranque directo al juego: " + onOff(bootDirect)
                    + (bootDirect ? "" : " (menú DS, necesita BIOS)"));
            fwBtn.setText("Ajustes del firmware (idioma/nombre): " + onOff(fwSettings));
            languageBtn.setText("Idioma de la consola: " + LANGUAGE_NAMES[language]);
            macBtn.setText("MAC aleatoria (WiFi): " + onOff(randomMac));
            wifiBtn.setText("WiFi local (multijugador en tu red): " + onOff(wifiLocal));
            textureBtn.setText("🖼 Textura/marco HD por juego: "
                    + (textureFile().exists() ? "puesto (tocar cambia, "
                    + "mantener quita)" : "ninguno (tocar elige imagen)"));
            dsiCamBtn.setText("📷 Cámara DSi: foto del teléfono… "
                    + (new File(getFilesDir(), "dsi_camera.rgb565").exists()
                    ? "(foto puesta)" : "(sin foto: patrón del núcleo)"));
            dsiLiveBtn.setText("🎥 Cámara DSi en vivo: "
                    + (dsiLiveCamera != null && dsiLiveCamera.isRunning()
                    ? "encendida (tocar apaga)" : "apagada (tocar enciende)"));
            shareRoomBtn.setText("📤 Compartir invitación de sala WiFi");
            roomBtn.setText(multiplayerRoom != null && multiplayerRoom.isActive()
                    ? "👥 Sala activa " + multiplayerRoom.code() + " (jugadores/ping…)"
                    : "👥 Multijugador con código de sala…");
            gbaBtn.setText(gbaPath.isEmpty()
                    ? "Slot 2 GBA: ninguno (se elige desde la biblioteca)"
                    : "Slot 2 GBA: " + (gbaName.isEmpty()
                    ? new File(gbaPath).getName() : gbaName) + " (tocar para quitar)");
        };
        refresh.run();

        autoStateBtn.setOnClickListener(v -> {
            autoState = !autoState;
            prefs.edit().putBoolean("autostate", autoState).apply(); refresh.run();
        });
        speedBtn.setOnClickListener(v -> { cycleSpeed(); refresh.run(); });
        rewindBtn.setOnClickListener(v -> {
            rewindOn = !rewindOn;
            prefs.edit().putBoolean(gamePrefix + "rewind", rewindOn).apply();
            if (!rewindOn) clearRewind();
            else lastRewindCaptureMs = System.currentTimeMillis();
            refresh.run();
        });
        playtimeBtn.setOnClickListener(v ->
                toast("Tiempo jugado en " + romName + ": " + formatPlaytime(playtimeSec)));
        macroRecordBtn.setOnClickListener(v -> {
            if (macroRecording) stopMacroRecord(); else startMacroRecord();
            refresh.run();
        });
        screenModeBtn.setOnClickListener(v -> {
            screenMode = (screenMode + 1) % 6;
            prefs.edit().putInt(gamePrefix + "screen_mode", screenMode).apply();
            swappedScreens = false;
            applyLiveCoreOptions();
            refresh.run();
            gameView.postInvalidate();
        });
        presetBtn.setOnClickListener(v -> {
            int[] order = {0, 1, 4, 5, 2, 3};
            int cur = 0;
            for (int i = 0; i < order.length; i++)
                if (order[i] == screenMode) cur = i;
            screenMode = order[(cur + 1) % order.length];
            prefs.edit().putInt(gamePrefix + "screen_mode", screenMode).apply();
            if (screenMode == 0) {
                for (int i = 0; i < 2; i++) {
                    screenOffX[i] = 0f; screenOffY[i] = 0f; screenScale[i] = 1f;
                }
                saveScreenLayout();
            }
            swappedScreens = false;
            applyLiveCoreOptions();
            refresh.run();
            gameView.postInvalidate();
            toast("Preset: " + presetName());
        });
        layoutBtn.setOnClickListener(v -> {
            layoutMode = layoutMode == 0 ? 1 : 0;
            prefs.edit().putInt(gamePrefix + "layout", layoutMode).apply();
            if (screenMode == 0) applyLiveCoreOptions();
            refresh.run();
            gameView.postInvalidate();
        });
        filterBtn.setOnClickListener(v -> {
            filter = (filter + 1) % 7;
            if (filter == 6 && !glEnabled) {
                glEnabled = true; glFailNotified = false;
                if (glView != null) { glView.setVisibility(View.VISIBLE); glView.requestRender(); }
                gameView.setBackgroundColor(Color.TRANSPARENT);
                toast("HD Bordes: presentación GPU activada (interno sigue 1x)");
            }
            prefs.edit().putInt(gamePrefix + "filter", filter)
                    .putBoolean(gamePrefix + "smooth", filter == 1)
                    .putBoolean(gamePrefix + "gl_presentation", glEnabled).apply();
            refresh.run();
            gameView.postInvalidate();
        });
        java.util.function.IntConsumer cycleSize = idx -> {
            float[] sizes = {0.55f, 0.7f, 0.85f, 1f, 1.15f, 1.3f, 1.5f, 1.75f, 2f, 2.5f, 3f, 3.5f, 4f};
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
        stylusZoomBtn.setOnClickListener(v -> {
            stylusZoom = !stylusZoom;
            prefs.edit().putBoolean(gamePrefix + "stylus_zoom", stylusZoom).apply();
            refresh.run();
        });
        fpsBtn.setOnClickListener(v -> {
            showFps = !showFps;
            prefs.edit().putBoolean("show_fps", showFps).apply();
            refresh.run(); gameView.postInvalidate();
        });
        batteryBtn.setOnClickListener(v -> {
            batteryHud = !batteryHud;
            prefs.edit().putBoolean(gamePrefix + "battery_hud", batteryHud)
                    .putBoolean("battery_hud", batteryHud).apply();
            updateBattery();
            refresh.run(); gameView.postInvalidate();
        });
        glBtn.setOnClickListener(v -> {
            glEnabled = !glEnabled;
            glFailNotified = false;
            prefs.edit().putBoolean(gamePrefix + "gl_presentation", glEnabled)
                    .apply();
            if (glView != null) {
                glView.setVisibility(glEnabled ? View.VISIBLE : View.GONE);
                if (glEnabled) glView.requestRender();
            }
            gameView.setBackgroundColor(glEnabled ? Color.TRANSPARENT
                    : theme.gameBg);
            refresh.run(); gameView.postInvalidate();
            toast(glEnabled
                    ? "Presentación GPU OpenGL ES 3.0 activada"
                    : "Presentación Canvas (la de siempre)");
        });
        internalResBtn.setOnClickListener(v -> toast(
                "Interno 3D 1x: melonDS pide OpenGL de escritorio; usa HD Bordes (GPU)"));
        presentationBtn.setOnClickListener(v ->
                new AlertDialog.Builder(this)
                        .setTitle("🖥 Resolución de presentación")
                        .setMessage(PresentationMode.NOTE
                                + " Se guarda para este juego y se aplica"
                                + " al momento.")
                        .setSingleChoiceItems(PresentationMode.LABELS,
                                presentationMode, (d, which) -> {
                                    presentationMode = which;
                                    prefs.edit().putInt(
                                            gamePrefix
                                                    + PresentationMode.PREF_KEY,
                                            which).apply();
                                    refresh.run();
                                    gameView.postInvalidate();
                                    if (glView != null)
                                        glView.requestRender();
                                    toast("Presentación: "
                                            + PresentationMode.NAMES[which]
                                            + " (interno sigue 1x)");
                                    d.dismiss();
                                })
                        .setNegativeButton("Cancelar", null)
                        .show());
        tvBtn.setOnClickListener(v -> {
            tvMode = (tvMode + 1) % 3;
            prefs.edit().putInt(gamePrefix + "tv_mode", tvMode).apply();
            updateTvPresentation(); refresh.run();
        });
        thermalBtn.setOnClickListener(v -> {
            thermalGuard = !thermalGuard;
            prefs.edit().putBoolean(gamePrefix + "thermal_guard", thermalGuard).apply();
            if (!thermalGuard) thermalLimited = false;
            updateBattery(); refresh.run();
        });
        ctrlProfileBtn.setOnClickListener(v -> {
            ctrlProfile = ctrlProfile >= 3 ? 1 : ctrlProfile + 1;
            prefs.edit().putInt("ctrl_profile", ctrlProfile).apply();
            applyControlLayout(); refresh.run();
        });
        ctrlStyleBtn.setOnClickListener(v -> {
            ctrlStyle = (ctrlStyle + 1) % CTRL_STYLE_NAMES.length;
            prefs.edit().putInt("ctrl_style", ctrlStyle).apply();
            restyleControls(); refresh.run();
            toast("Controles: " + CTRL_STYLE_NAMES[ctrlStyle]);
        });
        ctrlColorBtn.setOnClickListener(v -> {
            ctrlColor = (ctrlColor + 1) % CTRL_COLOR_NAMES.length;
            prefs.edit().putInt("ctrl_color", ctrlColor).apply();
            restyleControls(); refresh.run();
            toast("Color: " + CTRL_COLOR_NAMES[ctrlColor]);
        });
        ctrlShapeBtn.setOnClickListener(v -> {
            ctrlShape = (ctrlShape + 1) % CTRL_SHAPE_NAMES.length;
            prefs.edit().putInt("ctrl_shape", ctrlShape).apply();
            restyleControls(); refresh.run();
            toast("Forma: " + CTRL_SHAPE_NAMES[ctrlShape]);
        });
        analogBtn.setOnClickListener(v -> {
            analogMode = (analogMode + 1) % ANALOG_MODE_NAMES.length;
            prefs.edit().putInt("analog_mode", analogMode).apply();
            applyAnalogMode(); applyControlLayout(); refresh.run();
            toast(analogMode == 0 ? "Palanca apagada: cruceta normal"
                    : "Palanca: " + ANALOG_MODE_NAMES[analogMode]
                    + " · en Editar controles la mueves/pellizcas");
        });
        sizeBtn.setOnClickListener(v -> {
            float[] sizes = {0.7f, 0.85f, 1f, 1.15f, 1.3f, 1.5f, 1.75f, 2f};
            float current = globalCtrlScale();
            float next = sizes[0];
            for (float size : sizes)
                if (current >= size - 0.01f)
                    next = size == sizes[sizes.length - 1] ? sizes[0]
                            : sizes[java.util.Arrays.binarySearch(sizes, size) + 1];
            prefs.edit().putFloat(ctrlPrefix() + "global_s", next).apply();
            applyControlLayout(); refresh.run();
        });
        alphaBtn.setOnClickListener(v -> {
            float current = globalCtrlAlpha();
            float next = current > 0.9f ? 0.85f
                    : current > 0.75f ? 0.7f
                    : current > 0.6f ? 0.55f
                    : current > 0.45f ? 0.4f : 1f;
            prefs.edit().putFloat(ctrlPrefix() + "global_a", next).apply();
            applyControlLayout(); refresh.run();
        });
        resetCtrlBtn.setOnClickListener(v -> {
            resetCurrentControlProfile();
            refresh.run();
            toast("Controles restablecidos (perfil " + ctrlProfile + ")");
        });
        vibrationBtn.setOnClickListener(v -> {
            vibrationOn = !vibrationOn;
            prefs.edit().putBoolean(gamePrefix + "vibration", vibrationOn).apply();
            if (vibrationOn) vibratePress();
            refresh.run();
        });
        turboABtn.setOnClickListener(v -> {
            turboA = !turboA;
            prefs.edit().putBoolean(gamePrefix + "turbo_a", turboA).apply();
            applyButton(A); refresh.run();
        });
        turboBBtn.setOnClickListener(v -> {
            turboB = !turboB;
            prefs.edit().putBoolean(gamePrefix + "turbo_b", turboB).apply();
            applyButton(B); refresh.run();
        });
        padSwapBtn.setOnClickListener(v -> {
            gamepadSwap = !gamepadSwap;
            prefs.edit().putBoolean(gamePrefix + "gamepad_swap", gamepadSwap).apply();
            refresh.run();
        });
        micRealBtn.setOnClickListener(v -> { setMicReal(!micReal); refresh.run(); });
        micVoiceBtn.setOnClickListener(v -> {
            micVoice = !micVoice;
            prefs.edit().putBoolean(gamePrefix + "mic_voice", micVoice).apply();
            if (micVoice && !Native.micPcmSupported())
                toast("Este núcleo no trae puente de voz: seguirá soplido");
            else
                toast(micVoice ? "Tu voz entrará al juego (PCM 44.1 kHz)"
                        : "Modo soplido: ruido generado al soplar");
            if (micReal) { stopMic(); startMic(); }
            else if (micVoice) setMicReal(true);
            refresh.run();
        });
        micTypeBtn.setOnClickListener(v -> {
            micType = micType == 0 ? 1 : 0;
            prefs.edit().putInt(gamePrefix + "mic_type", micType).apply();
            applyLiveCoreOptions(); refresh.run();
        });
        profileBtn.setOnClickListener(v -> {
            profile = (profile + 1) % 5;
            // El perfil manda sobre JIT/hilos/bloque: se borra lo explícito.
            prefs.edit().putInt(gamePrefix + "profile", profile)
                    .remove(gamePrefix + "jit")
                    .remove(gamePrefix + "jit_block")
                    .remove(gamePrefix + "threaded").apply();
            jitOn = DeviceCompat.jitAvailable();
            jitBlock = defaultJitBlock();
            threadedOn = defaultThreaded();
            applyLiveCoreOptions();
            refresh.run();
            toast("Perfil " + PROFILE_NAMES[profile]
                    + ": JIT/hilos según perfil (JIT aplica al reabrir)");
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
            audioFlushRequested = true;
            if (audioOn) requestAudioFocus();
            toast(audioOn ? "Audio activado · " + audioRouteLabel()
                    : "Audio en silencio");
            refresh.run();
        });
        audioTestBtn.setOnClickListener(v -> {
            audioOn = true;
            prefs.edit().putBoolean(gamePrefix + "audio", true).apply();
            requestAudioFocus();
            if (audio == null || audioBroken) createAudioTrack();
            final AudioTrack testTrack = audio;
            // Tono de prueba directo a la pista: separa "la salida no
            // suena" de "el juego entrega silencio".
            new Thread(() -> {
                try {
                    short[] tone = new short[outputRate / 2];
                    for (int i = 0; i < tone.length / 2; i++) {
                        short val = (short) (Math.sin(2 * Math.PI * 660
                                * i / (double) outputRate) * 12000);
                        tone[i * 2] = val; tone[i * 2 + 1] = val;
                    }
                    if (testTrack != null
                            && testTrack.getState() == AudioTrack.STATE_INITIALIZED) {
                        synchronized (audioLock) {
                            if (audio == testTrack) {
                                testTrack.setVolume(audioDucked ? 0.3f : 1f);
                                testTrack.play();
                            }
                        }
                        int written = testTrack.write(tone, 0, tone.length,
                                AudioTrack.WRITE_BLOCKING);
                        if (written < tone.length) audioBroken = true;
                    } else {
                        audioBroken = true;
                    }
                } catch (Exception ignored) {}
            }, "audio-test").start();
            toast("Tono de prueba: " + audioDiag());
            refresh.run();
        });
        volumeBtn.setOnClickListener(v -> {
            float[] vols = {0.7f, 0.85f, 1f, 1.15f, 1.3f};
            int next = 0;
            for (int i = 0; i < vols.length; i++)
                if (audioVolume >= vols[i] - 0.01f) next = (i + 1) % vols.length;
            audioVolume = vols[next];
            prefs.edit().putFloat(gamePrefix + "volume", audioVolume)
                    .putFloat(gamePrefix + "audio_volume", audioVolume).apply();
            refresh.run();
        });
        jitBtn.setOnClickListener(v -> {
            if (!DeviceCompat.jitAvailable()) {
                toast("Este celular es " + DeviceCompat.effectiveAbi()
                        + ": melonDS no tiene JIT de 32 bits, va con "
                        + "intérprete. Usa perfil Rendimiento y frameskip "
                        + "automático.");
                return;
            }
            jitOn = !jitOn;
            prefs.edit().putBoolean(gamePrefix + "jit", jitOn).apply();
            refresh.run();
        });
        jitBlockBtn.setOnClickListener(v -> {
            int[] blocks = {1, 2, 4, 8, 16, 32};
            int next = 0;
            for (int i = 0; i < blocks.length; i++)
                if (jitBlock >= blocks[i]) next = (i + 1) % blocks.length;
            jitBlock = blocks[next];
            prefs.edit().putInt(gamePrefix + "jit_block", jitBlock).apply();
            refresh.run();
        });
        threadedBtn.setOnClickListener(v -> {
            threadedOn = !threadedOn;
            prefs.edit().putBoolean(gamePrefix + "threaded", threadedOn).apply();
            applyLiveCoreOptions(); refresh.run();
        });
        consoleBtn.setOnClickListener(v -> {
            consoleMode = consoleMode == 0 ? 1 : 0;
            prefs.edit().putInt(gamePrefix + "console_mode", consoleMode).apply();
            refresh.run();
            if (consoleMode == 1)
                toast("DSi al reabrir: necesita dsi_bios7/9, dsi_firmware y "
                        + "dsi_nand en system/; sin ellos entra en DS. "
                        + "Estados y rebobinar no van en DSi");
        });
        dsiSdBtn.setOnClickListener(v -> {
            dsiSd = !dsiSd;
            prefs.edit().putBoolean(gamePrefix + "dsi_sd", dsiSd).apply();
            refresh.run();
        });
        bootBtn.setOnClickListener(v -> {
            bootDirect = !bootDirect;
            prefs.edit().putBoolean(gamePrefix + "boot_direct", bootDirect).apply();
            refresh.run();
        });
        fwBtn.setOnClickListener(v -> {
            fwSettings = !fwSettings;
            prefs.edit().putBoolean(gamePrefix + "fw_settings", fwSettings).apply();
            refresh.run();
        });
        languageBtn.setOnClickListener(v -> {
            language = (language + 1) % 6;
            prefs.edit().putInt(gamePrefix + "language", language).apply();
            refresh.run();
        });
        macBtn.setOnClickListener(v -> {
            randomMac = !randomMac;
            prefs.edit().putBoolean(gamePrefix + "random_mac", randomMac).apply();
            applyLiveCoreOptions(); refresh.run();
        });
        wifiBtn.setOnClickListener(v -> {
            wifiLocal = !wifiLocal;
            prefs.edit().putBoolean(gamePrefix + "wifi_local", wifiLocal).apply();
            applyWifiLock();
            refresh.run();
            if (wifiLocal)
                toast("WiFi local activado. Para código/contraseña usa "
                        + "Multijugador con código de sala");
        });
        gbaBtn.setOnClickListener(v -> {
            if (!gbaPath.isEmpty()) {
                gbaPath = "";
                gbaName = "";
                prefs.edit().remove(gamePrefix + "gba_path")
                        .remove(gamePrefix + "gba_name").apply();
                toast("Slot 2 GBA quitado (aplica al reabrir)");
                refresh.run();
            } else {
                toast("Elige la GBA desde la biblioteca (ajustes del juego)");
            }
        });

        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Orange DS — ajustes")
                .setView(scroll)
                .setPositiveButton("Seguir jugando", null)
                .create();
        moveBtn.setOnClickListener(v -> {
            startControlEdit();
            dialog.dismiss();
        });
        hideShowBtn.setOnClickListener(v -> showHideShowDialog(refresh));
        java.util.function.IntConsumer startScreenEdit = idx -> {
            if (screenMode != 0) {
                toast("Mover pantallas solo en modo Doble movable");
                return;
            }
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
        restartBtn.setOnClickListener(v -> {
            if (!gate("restart-confirm", 700)) return;
            new AlertDialog.Builder(this)
                    .setTitle("↻ Reiniciar juego")
                    .setMessage("¿Reiniciar el juego desde el principio? "
                            + "Se conserva tu partida guardada (.sav) y "
                            + "tus estados guardados; solo se pierde el "
                            + "avance no guardado de esta sesión.")
                    .setNegativeButton("Cancelar", null)
                    .setPositiveButton("Reiniciar", (d, w) -> {
                        // Guardar SRAM antes del reset: el .sav no se pierde.
                        saveRam();
                        synchronized (emuLock) {
                            if (coreAlive) Native.reset();
                        }
                        clearRewind();
                        clearInputs();
                        audioFlushRequested = true;
                        refreshFrameOnce();
                        toast("Juego reiniciado: .sav y estados conservados");
                        dialog.dismiss();
                    })
                    .show();
        });
        exitBtn.setOnClickListener(v -> {
            dialog.dismiss();
            finish();
        });
        dialog.setOnDismissListener(d -> {
            settingsOpen = false;
            paused = editMode || screenEditMode;
            if (!paused && audioOn) requestAudioFocus();
            audioFlushRequested = true;
            clearInputs();
            updateKeepScreenOn();
            hideSystemBars();
        });
        dialog.show();
    }

    // 10 slots con miniatura y fecha; mantener pulsado borra el slot.
    private void stateDialog(boolean saving) {
        if (!gate(saving ? "state-save" : "state-load", 700)) return;
        final boolean dsi = statesDisabled();
        if (dsi)
            toast("DSi experimental: se intenta con respaldo del .sav; "
                    + "el núcleo hoy rechaza estados DSi");
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(12), dp(8), dp(12), dp(8));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(saving ? "💾 Guardar estado" : "📂 Cargar estado")
                .setNegativeButton("Cancelar", null)
                .create();
        SimpleDateFormat fmt = new SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US);
        for (int i = 1; i <= 10; i++) {
            final int slot = i;
            File f = stateFile((dsi ? ".dsistate" : ".state") + slot);
            LinearLayout rowView = new LinearLayout(this);
            rowView.setOrientation(LinearLayout.HORIZONTAL);
            rowView.setGravity(Gravity.CENTER_VERTICAL);
            rowView.setPadding(dp(8), dp(8), dp(8), dp(8));
            rowView.setMinimumHeight(dp(64));
            rowView.setContentDescription((saving ? "Guardar en estado " : "Cargar estado ")
                    + slot + (f.exists() ? ", ocupado" : ", vacío"));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(theme.settingsBtn);
            bg.setCornerRadius(dp(10));
            bg.setStroke(dp(1), theme.accentArgb(140));
            rowView.setBackground(bg);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            rlp.setMargins(0, dp(3), 0, dp(3));
            rowView.setLayoutParams(rlp);

            ImageView thumb = new ImageView(this);
            thumb.setLayoutParams(new LinearLayout.LayoutParams(dp(64), dp(48)));
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumb.setBackgroundColor(theme.surfaceAlt);
            thumb.setContentDescription("Miniatura del estado " + slot);
            File thumbFile = stateFile(".state" + slot + ".png");
            if (f.exists() && thumbFile.exists()) {
                Bitmap bmp = BitmapFactory.decodeFile(thumbFile.getAbsolutePath());
                if (bmp != null) thumb.setImageBitmap(bmp);
            }
            rowView.addView(thumb);

            TextView label = new TextView(this);
            label.setTextColor(Color.WHITE);
            label.setTextSize(15);
            label.setLineSpacing(0, 1.15f);
            label.setPadding(dp(12), 0, 0, 0);
            label.setText("Estado " + slot + (f.exists()
                    ? "\n" + fmt.format(new Date(f.lastModified()))
                    + " · " + formatSize(f.length())
                    : "\n(vacío)"));
            rowView.addView(label);

            rowView.setOnClickListener(v -> {
                dialog.dismiss();
                if (dsi) {
                    dsiStateAttempt(saving, slot);
                } else if (saving) {
                    saveState(".state" + slot, "Estado " + slot);
                } else if (!f.exists()) {
                    toast("Ese estado está vacío");
                } else if (loadStateFile(f)) {
                    clearInputs();
                    audioFlushRequested = true;
                    refreshFrameOnce();
                    toast("Estado " + slot + " cargado");
                } else {
                    toast("No se pudo cargar el estado (vacío, dañado o de otro juego)");
                }
            });
            rowView.setOnLongClickListener(v -> {
                if (!f.exists()) return true;
                new AlertDialog.Builder(this)
                        .setTitle("Borrar estado " + (dsi ? "DSi " : "") + slot)
                        .setMessage("¿Borrar este estado guardado?")
                        .setPositiveButton("Borrar", (d, w) -> {
                            f.delete();
                            if (!dsi)
                                stateFile(".state" + slot + ".png").delete();
                            dialog.dismiss();
                            toast("Estado " + slot + " borrado");
                        })
                        .setNegativeButton("Cancelar", null)
                        .show();
                return true;
            });
            box.addView(rowView);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        dialog.setView(scroll);
        dialog.show();
    }

    private void cheatsDialog() {
        EditText edit = new EditText(this);
        edit.setText(cheatsPref);
        edit.setHint("1|Vidas infinitas|02000000 00000063\n"
                + "0|Otro truco|02000004 00000001");
        edit.setMinLines(6);
        edit.setGravity(Gravity.TOP | Gravity.START);
        edit.setTextSize(14);
        edit.setLineSpacing(0, 1.15f);
        edit.setTextColor(Color.WHITE);
        edit.setHintTextColor(theme.textFaint);
        edit.setPadding(dp(14), dp(12), dp(14), dp(12));
        new AlertDialog.Builder(this)
                .setTitle("🃏 Trucos Action Replay")
                .setMessage("Una línea por truco: activo|nombre|código\n"
                        + "activo = 1 o 0. Código en pares hex de 8 dígitos. "
                        + "Se reaplican cada frame; al desactivar dejan de "
                        + "escribir (lo ya escrito se queda hasta reiniciar).")
                .setView(edit)
                .setPositiveButton("Guardar y aplicar", (d, w) -> {
                    cheatsPref = edit.getText().toString();
                    prefs.edit().putString(gamePrefix + "cheats", cheatsPref).apply();
                    int[] invalid = {0};
                    activeCheats = parseCheats(cheatsPref, invalid);
                    toast(activeCheats.size() + " trucos activos"
                            + (invalid[0] > 0
                            ? " · " + invalid[0] + " líneas inválidas ignoradas" : ""));
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void macroDialog() {
        EditText edit = new EditText(this);
        edit.setText(macroPref);
        edit.setHint("A:100;UP+A:200;WAIT:500;B:100");
        edit.setMinLines(3);
        edit.setGravity(Gravity.TOP | Gravity.START);
        edit.setTextSize(14);
        edit.setLineSpacing(0, 1.15f);
        edit.setTextColor(Color.WHITE);
        edit.setHintTextColor(theme.textFaint);
        edit.setPadding(dp(14), dp(12), dp(14), dp(12));
        new AlertDialog.Builder(this)
                .setTitle("✏ Macro")
                .setMessage("Pasos separados por ; con formato BOTONES:ms\n"
                        + "Botones: A B X Y L R UP DOWN LEFT RIGHT START "
                        + "SELECT MIC SWAP LID, combinados con +. WAIT = espera.")
                .setView(edit)
                .setPositiveButton("Guardar", (d, w) -> {
                    macroPref = edit.getText().toString().trim();
                    prefs.edit().putString(gamePrefix + "macro", macroPref).apply();
                    toast(macroPref.isEmpty() ? "Macro borrada" : "Macro guardada");
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void remapDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), dp(8));
        TextView note = new TextView(this);
        note.setText("Toca una acción y pulsa el botón del mando. "
                + "Analógico izquierdo = cruceta, derecho = stylus "
                + "(con R3/touch para tocar), gatillos = mic/swap.");
        note.setTextColor(theme.textMuted);
        note.setTextSize(13);
        note.setLineSpacing(0, 1.2f);
        box.addView(note);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("🎮 Remapear mando")
                .setNegativeButton("Cerrar", null)
                .create();
        for (int i = 0; i < PAD_ACTIONS.length; i++) {
            final String action = PAD_ACTIONS[i];
            Button b = new Button(this);
            styleSettingsButton(b);
            int key = padKeyFor(action);
            b.setText(PAD_ACTION_LABELS[i] + ": "
                    + (key == 0 ? "(sin tecla)" : KeyEvent.keyCodeToString(key)));
            b.setOnClickListener(v -> {
                dialog.dismiss();
                remapCaptureAction = action;
                remapDialog = new AlertDialog.Builder(this)
                        .setTitle("Pulsa un botón del mando")
                        .setMessage("Para: " + action
                                + "\nAtrás = cancelar · Supr = borrar tecla")
                        .setNegativeButton("Cancelar", (d, w) -> remapCaptureAction = null)
                        .create();
                remapDialog.setOnDismissListener(d -> {
                    if (remapCaptureAction != null
                            && remapCaptureAction.equals(action))
                        remapCaptureAction = null;
                });
                remapDialog.show();
            });
            box.addView(b);
        }
        Button reset = new Button(this);
        styleSettingsButton(reset);
        reset.setText("↩ Restablecer mapeo del mando");
        reset.setOnClickListener(v -> {
            SharedPreferences.Editor e = prefs.edit();
            for (String action : PAD_ACTIONS)
                e.remove(gamePrefix + "keymap_" + action);
            e.apply();
            dialog.dismiss();
            toast("Mapeo del mando restablecido");
        });
        box.addView(reset);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        dialog.setView(scroll);
        dialog.show();
    }

    private void saveRam() {
        byte[] ram = null;
        synchronized (emuLock) {
            if (coreAlive) {
                try { ram = Native.getSaveRam(); } catch (Exception ignored) {}
            }
        }
        if (ram != null && ram.length > 0 && writeSaveRamAtomic(ram)) {
            lastSaveRamHash = java.util.Arrays.hashCode(ram);
            saveRamHashKnown = true;
        }
    }

    @Override protected void onPause() {
        super.onPause();
        if (glView != null && glEnabled) glView.onPause();
        paused = true;
        synchronized (audioLock) {
            if (audio != null) {
                try { audio.pause(); audio.flush(); } catch (Exception ignored) {}
            }
        }
        // v2.24: en segundo plano no se retiene el foco de audio.
        abandonAudioFocus();
        clearInputs();
        updateKeepScreenOn();
        persistPlaytime();
        stopMic();
        if (dsiLiveCamera != null) dsiLiveCamera.stop();
        if (multicastLock != null && multicastLock.isHeld()) {
            try { multicastLock.release(); } catch (Exception ignored) {}
        }
        if (gifRecording) finishGif();
        if (mp4Recording) finishMp4();
        stopTvPresentation();
        saveRam();
        if (autoState && running && coreAlive && !statesDisabled())
            saveState(".autostate", null);
    }

    @Override protected void onResume() {
        super.onResume();
        if (glView != null && glEnabled) {
            glView.onResume();
            glView.requestRender();
        }
        paused = editMode || screenEditMode || settingsOpen;
        if (!paused && audioOn) requestAudioFocus();
        audioFlushRequested = true;
        if (audio != null && audioOn && !paused) {
            try { audio.play(); } catch (Exception ignored) { audioBroken = true; }
        }
        updateKeepScreenOn();
        hideSystemBars();
        if (micReal && running) startMic();
        applyWifiLock();
        updateTvPresentation();
    }

    @Override protected void onDestroy() {
        if (inputManager != null) try {
            inputManager.unregisterInputDeviceListener(padListener);
        } catch (Exception ignored) {}
        running = false;
        paused = false;
        macroCancel = true;
        clearInputs();
        stopMic();
        if (dsiLiveCamera != null) dsiLiveCamera.stop();
        raThreadRun = false;
        if (gifRecording) {
            gifRecording = false;
            synchronized (gifFrames) {
                for (Bitmap b : gifFrames) b.recycle();
                gifFrames.clear();
            }
        }
        if (mp4Recording) {
            mp4Recording = false;
            synchronized (mp4Frames) {
                for (Bitmap b : mp4Frames) b.recycle();
                mp4Frames.clear();
            }
        }
        stopTvPresentation();
        if (multiplayerRoom != null) multiplayerRoom.stop();
        try { Native.setMultiplayerRoom("", "", 0, ""); } catch (Exception ignored) {}
        persistPlaytime();
        if (multicastLock != null && multicastLock.isHeld()) {
            try { multicastLock.release(); } catch (Exception ignored) {}
        }
        if (emuThread != null) {
            emuThread.interrupt();
            try { emuThread.join(3000); } catch (InterruptedException ignored) {}
        }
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
        synchronized (audioLock) {
            if (audio != null && (emuThread == null || !emuThread.isAlive())) {
                try { audio.stop(); } catch (Exception ignored) {}
                try { audio.release(); } catch (Exception ignored) {}
                audio = null;
            } else if (audio != null) {
                // El hilo de emulación no murió: pausar para que no siga
                // sonando tras cerrar, sin liberar bajo sus pies.
                try { audio.pause(); audio.flush(); } catch (Exception ignored) {}
            }
        }
        abandonAudioFocus();
        RomLoader.releaseTemp(tempRomFile);
        tempRomFile = null;
        super.onDestroy();
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private class GameView extends View {
        private final Paint paint = new Paint();
        private final Paint hudPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint hudBg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint overlayPaint = new Paint();
        private final Paint cursorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint vignettePaint = new Paint();
        private final Paint loupePaint = new Paint();
        private int vignetteW = -1, vignetteH = -1, vignetteX = -1, vignetteY = -1;
        private final Rect srcTop = new Rect(), srcBottom = new Rect();
        // v2.30: cuadro intermedio de presentación 480p/720p/1080p
        // suave, reutilizado (sin asignaciones por fotograma).
        private final Paint presentPaint =
                new Paint(Paint.FILTER_BITMAP_FLAG);
        private final RectF presentDst = new RectF();
        private Bitmap presentBmp;
        private Canvas presentCanvas;
        private int presentW, presentH;
        // v2.12: reutilizados por frame (antes Rect/RectF/float[] nuevos
        // en cada onDraw, justo en el camino caliente).
        private final RectF hudRect = new RectF();
        private final Rect loupeSrc = new Rect(), loupeDst = new Rect();
        private final float[] stylusPos = new float[2];
        private float density = getResources().getDisplayMetrics().density;
        private String hudMeasuredText = null;
        private float hudMeasuredWidth = 0, hudMeasuredSize = 0;
        private int hudMeasuredCw = -1;

        private int dpx(int v) { return Math.round(v * density); }

        @Override protected void onConfigurationChanged(
                android.content.res.Configuration c) {
            super.onConfigurationChanged(c);
            density = getResources().getDisplayMetrics().density;
            hudMeasuredText = null;
        }
        private int touchPointer = -1;
        private float fingerX = -1, fingerY = -1;
        private float lastEditX, lastEditY, lastPinchDist;
        private boolean editAnchorReset = false;

        GameView(Context context) {
            super(context);
            setContentDescription("Pantallas del juego; la inferior es táctil (stylus)");
            // Con presentación GL, fondo transparente para no taparla.
            setBackgroundColor(glEnabled ? Color.TRANSPARENT
                    : theme.gameBg);
            hudPaint.setColor(Color.rgb(140, 255, 140));
            hudPaint.setTextSize(dp(14));
            hudPaint.setFakeBoldText(true);
            hudBg.setColor(Color.argb(170, 0, 0, 0));
            borderPaint.setStyle(Paint.Style.STROKE);
        }

        private Rect panelRect(int idx, int cw, int ch, int w, int h,
                               Rect out) {
            boolean land = cw > ch;
            // Área segura v2.12: notch/barras fuera de las pantallas.
            int availW = Math.max(1, cw - safeLeft - safeRight);
            int reservedBottom = land ? safeBottom
                    : Math.max(dpx(150), safeBottom + dpx(8));
            int topReserve = Math.max(land ? dpx(4) : dpx(88),
                    safeTop + dpx(4));
            int availH = Math.max(1, ch - reservedBottom - topReserve);
            float scale;
            int baseCx, baseCy;
            if (land) {
                // Base horizontal: lado a lado. 100% = cada pantalla llena
                // media pantalla de ancho (o todo el alto útil).
                scale = Math.min((availW / 2f) / w, availH / (h / 2f));
                baseCx = safeLeft + availW * (idx == 0 ? 1 : 3) / 4;
                baseCy = topReserve + availH / 2;
            } else {
                scale = Math.min(availW / (float) w, availH / (float) h);
                baseCx = safeLeft + availW / 2;
                int baseDh = Math.max(1, (int) (h * scale));
                int baseDy = topReserve + Math.max(0, (availH - baseDh) / 2);
                baseCy = baseDy + (idx == 0 ? baseDh / 4 : baseDh * 3 / 4);
            }
            int dw = Math.max(1, (int) (w * scale * screenScale[idx]));
            int dh = Math.max(1, (int) ((h / 2f) * scale * screenScale[idx]));
            int cx = baseCx + Math.round(screenOffX[idx]);
            int cy = baseCy + Math.round(screenOffY[idx]);
            int dx = cx - dw / 2;
            int dy = cy - dh / 2;
            dx = Math.max(safeLeft - dw + dpx(48),
                    Math.min(cw - safeRight - dpx(48), dx));
            dy = Math.max(safeTop - dh + dpx(48),
                    Math.min(ch - safeBottom - dpx(48), dy));
            out.set(dx, dy, dx + dw, dy + dh);
            return out;
        }

        private Rect wholeFrameRect(int cw, int ch, int w, int h, Rect out) {
            boolean land = cw > ch;
            int availW = Math.max(1, cw - safeLeft - safeRight);
            int reservedBottom = land ? safeBottom
                    : Math.max(dpx(150), safeBottom + dpx(8));
            int topReserve = Math.max(land ? dpx(4) : dpx(88),
                    safeTop + dpx(4));
            int availH = Math.max(1, ch - reservedBottom - topReserve);
            float scale = Math.min(availW / (float) w, availH / (float) h);
            int dw = Math.max(1, (int) (w * scale));
            int dh = Math.max(1, (int) (h * scale));
            int dx = safeLeft + (availW - dw) / 2;
            int dy = topReserve + Math.max(0, (availH - dh) / 2);
            out.set(dx, dy, dx + dw, dy + dh);
            return out;
        }

        // Filtros de pantalla (no del renderer): LCD = rejilla suave,
        // CRT = scanlines + viñeta. Se dibujan sobre el rect destino.
        private void drawFilterOverlay(Canvas canvas, Rect dst) {
            Bitmap tex = textureBitmap();
            if (tex != null) {
                overlayPaint.setAlpha(90);
                canvas.drawBitmap(tex, null, dst, overlayPaint);
                overlayPaint.setAlpha(255);
            }
            if (filter == 2) {
                overlayPaint.setColor(Color.argb(36, 0, 0, 0));
                int step = Math.max(2, dp(3));
                for (int y = dst.top; y < dst.bottom; y += step)
                    canvas.drawRect(dst.left, y, dst.right, y + 1, overlayPaint);
                overlayPaint.setColor(Color.argb(22, 0, 0, 0));
                for (int x = dst.left; x < dst.right; x += step)
                    canvas.drawRect(x, dst.top, x + 1, dst.bottom, overlayPaint);
            } else if (filter == 3) {
                overlayPaint.setColor(Color.argb(70, 0, 0, 0));
                int step = Math.max(2, dp(3));
                for (int y = dst.top; y < dst.bottom; y += step)
                    canvas.drawRect(dst.left, y, dst.right, y + 1, overlayPaint);
                if (vignetteW != dst.width() || vignetteH != dst.height()
                        || vignetteX != dst.left || vignetteY != dst.top) {
                    vignetteW = dst.width();
                    vignetteH = dst.height();
                    vignetteX = dst.left;
                    vignetteY = dst.top;
                    float radius = Math.max(dst.width(), dst.height()) * 0.75f;
                    vignettePaint.setShader(new RadialGradient(
                            dst.exactCenterX(), dst.exactCenterY(), radius,
                            Color.TRANSPARENT, Color.argb(120, 0, 0, 0),
                            Shader.TileMode.CLAMP));
                }
                canvas.drawRect(dst, vignettePaint);
            }
        }

        private boolean glActive() {
            if (!glEnabled || glView == null) return false;
            if (glView.failed()) {
                if (!glFailNotified) {
                    glFailNotified = true;
                    glEnabled = false;
                    prefs.edit().putBoolean(
                            gamePrefix + "gl_presentation", false).apply();
                    glView.setVisibility(View.GONE);
                    setBackgroundColor(theme.gameBg);
                    toast("OpenGL ES 3.0 falló en este equipo: "
                            + "vuelves a presentación Canvas");
                }
                return false;
            }
            return true;
        }

        /** v2.30: bitmap a mostrar en Canvas. En 480p/720p/1080p
         *  reescala el cuadro 1x ya dibujado a un intermedio bilineal
         *  reutilizado (320x480 / 480x720 / 720x1080 para 256x384);
         *  en Original (o cuadro ya mayor) devuelve el nativo. No es
         *  render interno HD. Llamar con bitmapLock tomado. */
        private Bitmap presentedBitmap(Bitmap bmp, int w, int h) {
            long ss = PresentationMode.scaledSize(w, h, presentationMode);
            if (ss == 0) { presentW = w; presentH = h; return bmp; }
            int sw = PresentationMode.widthOf(ss);
            int sh = PresentationMode.heightOf(ss);
            presentW = sw; presentH = sh;
            if (presentBmp == null || presentBmp.getWidth() != sw
                    || presentBmp.getHeight() != sh) {
                presentBmp = Bitmap.createBitmap(
                        sw, sh, Bitmap.Config.ARGB_8888);
                presentBmp.setHasAlpha(false);
                presentCanvas = new Canvas(presentBmp);
            }
            srcTop.set(0, 0, w, h);
            presentDst.set(0, 0, sw, sh);
            presentCanvas.drawBitmap(bmp, srcTop, presentDst, presentPaint);
            return presentBmp;
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int cw = getWidth(), ch = getHeight();
            boolean gl = glActive();
            if (!gl) canvas.drawColor(theme.gameBg);
            int w = frameW, h = frameH;
            paint.setFilterBitmap(filter == 1 || filter == 4 || filter == 5
                    || filter == 6 || presentationMode > 0);
            paint.setAntiAlias(false);

            if (screenMode == 0) {
                // Rects reutilizados, objetos siempre distintos (nunca
                // alias: wholeRect no puede ser el mismo objeto que top).
                Rect top, bottom;
                synchronized (bitmapLock) {
                    top = panelRect(0, cw, ch, w, h, screenRectTop);
                    bottom = panelRect(1, cw, ch, w, h, screenRectBottom);
                    wholeRect.set(
                            Math.min(top.left, bottom.left),
                            Math.min(top.top, bottom.top),
                            Math.max(top.right, bottom.right),
                            Math.max(top.bottom, bottom.bottom));
                }
                int topHalf = 1 - bottomHalfIndex();
                if (!gl) synchronized (bitmapLock) {
                    Bitmap bmp = presentedBitmap(
                            bitmaps[frontBitmap], w, h);
                    int first = screenEditMode ? 1 - editScreen : 0;
                    for (int n = 0; n < 2; n++) {
                        int idx = n == 0 ? first : 1 - first;
                        Rect dst = idx == 0 ? top : bottom;
                        Rect src = idx == 0 ? srcTop : srcBottom;
                        int half = idx == 0 ? topHalf : 1 - topHalf;
                        src.set(0, half * presentH / 2, presentW,
                                half * presentH / 2 + presentH / 2);
                        canvas.drawBitmap(bmp, src, dst, paint);
                        drawFilterOverlay(canvas, dst);
                    }
                }
                if (screenEditMode) drawEditOverlay(canvas, top, bottom, cw);
            } else {
                Rect dst;
                synchronized (bitmapLock) {
                    dst = wholeFrameRect(cw, ch, w, h, wholeRect);
                    screenRectTop.set(dst);
                    screenRectBottom.set(dst);
                }
                if (!gl) {
                    synchronized (bitmapLock) {
                        Bitmap bmp = presentedBitmap(
                                bitmaps[frontBitmap], w, h);
                        srcTop.set(0, 0, presentW, presentH);
                        canvas.drawBitmap(bmp, srcTop, dst, paint);
                    }
                    drawFilterOverlay(canvas, dst);
                }
            }

            if (gl) glView.requestRender();
            drawStylusCursor(canvas);
            if (stylusZoom && touchPointer >= 0 && fingerX >= 0)
                drawLoupe(canvas, cw, ch);

            if ((showFps || batteryHud) && !screenEditMode) {
                String text = showFps ? hudText
                        : "🔋" + Math.max(0, batteryPct) + "%";
                // Medir solo cuando cambia el texto o el ancho: el HUD
                // se repinta con cada frame del juego.
                if (!text.equals(hudMeasuredText) || cw != hudMeasuredCw) {
                    float baseSize = dpx(14);
                    hudPaint.setTextSize(baseSize);
                    float tw = hudPaint.measureText(text);
                    float maxTw = Math.max(dpx(80),
                            cw - safeLeft - safeRight - dpx(40));
                    float size = baseSize;
                    if (tw > maxTw) {
                        size = baseSize * maxTw / tw;
                        hudPaint.setTextSize(size);
                        tw = hudPaint.measureText(text);
                    }
                    hudMeasuredText = text;
                    hudMeasuredCw = cw;
                    hudMeasuredWidth = tw;
                    hudMeasuredSize = size;
                }
                hudPaint.setTextSize(hudMeasuredSize);
                int hudX = safeLeft + dpx(8);
                int hudY = safeTop + dpx(54);
                hudRect.set(hudX, hudY, hudX + hudMeasuredWidth + dpx(16),
                        hudY + dpx(28));
                canvas.drawRoundRect(hudRect, dpx(8), dpx(8), hudBg);
                canvas.drawText(text, hudX + dpx(8), hudY + dpx(20), hudPaint);
            }
        }

        private void drawEditOverlay(Canvas canvas, Rect top, Rect bottom, int cw) {
            for (int idx = 0; idx < 2; idx++) {
                Rect r = idx == 0 ? top : bottom;
                boolean sel = idx == editScreen;
                borderPaint.setStrokeWidth(dp(sel ? 3 : 1));
                borderPaint.setColor(sel ? theme.accent
                        : theme.accentArgb(140));
                canvas.drawRect(r, borderPaint);
                String label = (idx == 0 ? "Superior " : "Inferior ")
                        + Math.round(screenScale[idx] * 100) + "%";
                float lw = hudPaint.measureText(label);
                hudRect.set(r.left, r.top, r.left + lw + dp(16),
                        r.top + dp(28));
                canvas.drawRoundRect(hudRect, dp(8), dp(8), hudBg);
                canvas.drawText(label, r.left + dp(8), r.top + dp(20), hudPaint);
            }
            String hint = "Arrastra · pellizca · toca la otra · ⚙ terminar";
            hudPaint.setTextSize(dp(14));
            float hw = hudPaint.measureText(hint);
            float maxHw = Math.max(dp(80), cw - dp(32));
            if (hw > maxHw) {
                hudPaint.setTextSize(dp(14) * maxHw / hw);
                hw = hudPaint.measureText(hint);
            }
            float hx = Math.max(safeLeft + dp(8), (cw - hw) / 2);
            int hintY = safeTop + dp(54);
            hudRect.set(hx - dp(8), hintY, hx + hw + dp(8), hintY + dp(28));
            canvas.drawRoundRect(hudRect, dp(8), dp(8), hudBg);
            canvas.drawText(hint, hx, hintY + dp(20), hudPaint);
            hudPaint.setTextSize(dp(14));
        }

        // Posición en pantalla del stylus virtual (mando) para la cruceta.
        private float[] stylusViewPos() {
            if (screenMode == 0) {
                Rect r = screenRectBottom;
                stylusPos[0] = r.left + stylusFx * r.width();
                stylusPos[1] = r.top + stylusFy * r.height();
                return stylusPos;
            }
            int[] c = touchFrameCoords(stylusFx, stylusFy);
            float fx = (c[0] + 32767) / 65534f;
            float fy = (c[1] + 32767) / 65534f;
            Rect r = wholeRect;
            stylusPos[0] = r.left + fx * r.width();
            stylusPos[1] = r.top + fy * r.height();
            return stylusPos;
        }

        private void drawStylusCursor(Canvas canvas) {
            if (!padStylusVisible && !effectiveBtn[TOUCHBTN]) return;
            float[] pos = stylusViewPos();
            Paint p = cursorPaint;
            p.setColor(effectiveBtn[TOUCHBTN]
                    ? theme.accent : Color.argb(200, 255, 255, 255));
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(dp(2));
            canvas.drawCircle(pos[0], pos[1], dp(10), p);
            canvas.drawLine(pos[0] - dp(14), pos[1], pos[0] + dp(14), pos[1], p);
            canvas.drawLine(pos[0], pos[1] - dp(14), pos[0], pos[1] + dp(14), p);
        }

        // Lupa: amplía 2.5x la zona bajo el dedo, encima de él.
        private void drawLoupe(Canvas canvas, int cw, int ch) {
            Rect dst = screenMode == 0 ? screenRectBottom : wholeRect;
            if (dst.width() == 0 || dst.height() == 0) return;
            float fx = (fingerX - dst.left) / (float) dst.width();
            float fy = (fingerY - dst.top) / (float) dst.height();
            if (fx < 0 || fx > 1 || fy < 0 || fy > 1) return;
            int w = frameW, h = frameH;
            // Región fuente en el frame (modo 0: solo la mitad táctil).
            float srcCx, srcCy, srcW, srcH;
            if (screenMode == 0) {
                int half = bottomHalfIndex();
                srcCx = fx * w;
                srcCy = half * h / 2f + fy * h / 2f;
                srcW = w * 0.36f;
                srcH = h / 2f * 0.36f;
            } else {
                srcCx = fx * w;
                srcCy = fy * h;
                srcW = w * 0.30f;
                srcH = h * 0.30f;
            }
            Rect src = loupeSrc;
            src.set(clampInt(Math.round(srcCx - srcW / 2), 0, w - 1),
                    clampInt(Math.round(srcCy - srcH / 2), 0, h - 1),
                    clampInt(Math.round(srcCx + srcW / 2), 1, w),
                    clampInt(Math.round(srcCy + srcH / 2), 1, h));
            int loupeW = dp(190);
            int loupeH = Math.max(1, loupeW * src.height() / Math.max(1, src.width()));
            int lx = clampInt(Math.round(fingerX) - loupeW / 2,
                    safeLeft + dp(4),
                    Math.max(safeLeft + dp(4), cw - safeRight - loupeW - dp(4)));
            int ly = Math.round(fingerY) - loupeH - dp(56);
            if (ly < safeTop + dp(56)) ly = Math.round(fingerY) + dp(56);
            ly = clampInt(ly, safeTop + dp(4),
                    Math.max(safeTop + dp(4), ch - safeBottom - loupeH - dp(4)));
            loupeDst.set(lx, ly, lx + loupeW, ly + loupeH);
            loupePaint.setFilterBitmap(false);
            synchronized (bitmapLock) {
                canvas.drawBitmap(bitmaps[frontBitmap], src, loupeDst, loupePaint);
            }
            borderPaint.setStrokeWidth(dp(2));
            borderPaint.setColor(theme.accent);
            canvas.drawRect(loupeDst, borderPaint);
            // Cruz en el centro de la lupa = punto exacto del stylus.
            float cx = loupeDst.exactCenterX(), cy = loupeDst.exactCenterY();
            canvas.drawLine(cx - dp(8), cy, cx + dp(8), cy, borderPaint);
            canvas.drawLine(cx, cy - dp(8), cx, cy + dp(8), borderPaint);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (screenEditMode) return screenEditTouch(e);
            if (editMode) return true; // editando controles: no mover el stylus
            Rect r = screenMode == 0 ? screenRectBottom : wholeRect;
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
                fingerX = fingerY = -1;
                return true;
            }
            boolean liftingTouch = action == MotionEvent.ACTION_UP
                    || action == MotionEvent.ACTION_CANCEL
                    || (action == MotionEvent.ACTION_POINTER_UP
                        && e.getPointerId(e.getActionIndex()) == touchPointer);
            boolean pressed = !liftingTouch;
            if (!pressed && action == MotionEvent.ACTION_POINTER_UP
                    && e.getPointerCount() > 1) {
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
            fingerX = e.getX(idx);
            fingerY = e.getY(idx);
            float fx = (fingerX - r.left) / (float) r.width();
            float fy = (fingerY - r.top) / (float) r.height();
            fx = Math.max(0f, Math.min(1f, fx));
            fy = Math.max(0f, Math.min(1f, fy));
            int px, py;
            if (screenMode == 0) {
                // Panel táctil movable: fx/fy son de la pantalla inferior.
                int[] c = touchFrameCoords(fx, fy);
                px = c[0]; py = c[1];
                stylusFx = fx;
                stylusFy = fy;
            } else {
                // Frame completo: coordenadas directas sobre todo el frame;
                // el núcleo sabe dónde está la pantalla táctil en cada
                // layout (incluido swap e híbridos).
                px = clampAxis((int) (fx * 65534 - 32767));
                py = clampAxis((int) (fy * 65534 - 32767));
            }
            Native.setTouch(pressed, px, py);
            if (!pressed) {
                touchPointer = -1;
                fingerX = fingerY = -1;
            }
            if (stylusZoom) postInvalidate();
            return true;
        }

        private int panelAt(float x, float y) {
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
                    screenScale[editScreen] = Math.max(0.4f, Math.min(4f,
                            screenScale[editScreen] * dist / lastPinchDist));
                    lastPinchDist = dist;
                    screenOffX[editScreen] += mx - lastEditX;
                    screenOffY[editScreen] += my - lastEditY;
                    postInvalidate();
                }
                lastEditX = mx;
                lastEditY = my;
                if (action == MotionEvent.ACTION_POINTER_UP) {
                    lastPinchDist = 0;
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
    }
}
