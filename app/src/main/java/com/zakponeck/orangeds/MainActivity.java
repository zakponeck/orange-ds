package com.zakponeck.orangeds;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.github.junrar.Archive;
import com.github.junrar.ArchiveOptions;
import com.github.junrar.rarfile.FileHeader;

import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry;
import org.apache.commons.compress.archivers.sevenz.SevenZFile;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.text.Normalizer;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

// Orange DS v2.15: ajuste de menú sobre v2.14 (biblioteca arriba de verdad: filtros/etiquetas/orden/vista solo en la barra lateral, sin fila de chips ni botones duplicados sobre las portadas; barra lateral más angosta con ✕, velo ligero y cierre al elegir, deslizar a la izquierda o tocar fuera; sin franja invisible de borde que trague toques: el gesto se detecta solo si es horizontal desde el borde, así portadas, ☰ y scroll vertical no estorban; compacto, sin cuadros naranjas). v2.14: diseño compacto premium (barra lateral deslizable con Continuar/accesos/ajustes, biblioteca arriba, botones chicos neutros sin cuadros naranjas; al importar o escanear ROMs se pasa a Todos, se limpia la búsqueda, se avisa el nombre y la ROM nueva queda resaltada arriba). Conserva v2.13 y sobre v2.12/v2.11: voz PCM real, presentación OpenGL ES 3.0, RA local en juego, diagnóstico STUN/NAT, intento estados DSi; sobre v2.10: ABI efectiva/página 16 KB, perfil Auto por gama, Commons 1.27.1/IO 2.22.0 y créditos en Ajustes; sobre v2.7: universal arm64-v8a/x86_64 con JIT y armeabi-v7a/x86 con intérprete, defaults gama baja; sobre v2.6: inicio Continuar/accesos, filtros DS/DSi/etiquetas, cuadrícula/lista, menú visible y escaneo de carpeta; sobre v2.5 rendimiento/audio y v2.4 sala multijugador; v2.3: sonido y pantallas; sobre v2.2: notas/guía, WebDAV, RetroAchievements (perfil), editor .sav; sobre v2.1: pulido de biblioteca/ajustes/diálogos sobre v2.0; biblioteca fluida sin refrescos repetidos, insets seguros y ajustes consistentes; buscador sin acentos, portadas en segundo plano, favoritos, recientes,
// ROM .nds/.dsi/.ids (sueltas o en .zip/.rar/.7z), sistema/DSi del usuario, trucos Action Replay,
// respaldo .sav/ZIP por juego, slot GBA y ajustes completos por juego.
// Núcleo melonDS GPL-3.0 (ver docs/LICENCIAS.md). Sin juegos ni archivos Nintendo incluidos.
public class MainActivity extends Activity {
    private GridLayout grid;
    private TextView countLabel;
    private LinearLayout continueBox;
    private LinearLayout settingsPanel;
    private TextView settingsNote;
    private ScrollView libraryScroll;
    private Button scanButton;
    private Button recentQuickButton;
    private Button favoriteQuickButton;
    private Button settingsQuickButton;
    private Button clearSearchButton;
    private Button allQuickButton;
    private Button dsQuickButton;
    private Button dsiQuickButton;
    private Button drawerSortButton;
    private Button drawerViewButton;
    private FrameLayout rootFrame;
    private LinearLayout drawer;
    private View drawerScrim;
    private LinearLayout drawerTagBox;
    private float gestureDownX, gestureDownY;
    private boolean gestureTracking;
    private EditText searchEdit;
    private TextView importNotice;
    private boolean drawerOpen = false;
    // v2.31: guarda anti doble-toque (jugar, selector y menús).
    private final TapGate tapGate = new TapGate();
    private boolean gate(String key, long windowMs) {
        return tapGate.tryAcquire(key,
                android.os.SystemClock.elapsedRealtime(), windowMs);
    }
    // v2.32: los diálogos/avisos que llegan tarde (red, lote, importación)
    // no se muestran si ya saliste: antes podían cerrar la app con
    // BadToken al mostrar un diálogo sobre una actividad terminada.
    private boolean uiAlive() {
        return !destroyed && !isFinishing() && !isDestroyed();
    }
    // ROM recién importada/escaneada: se resalta y se pone arriba un rato
    // para que Brandon la vea sí o sí tras importar, aunque hubiera filtro.
    private final java.util.Set<String> highlightedRoms = new java.util.HashSet<>();
    private long highlightUntil = 0;
    private volatile java.util.List<String> pendingRevealNames = null;
    private File romsDir, coversDir, savesDir, statesDir, systemDir, gbaDir;
    // v2.27 ZIP sin duplicar: conteo de la última importación/escaneo.
    private volatile int lastImportNew, lastImportExisting, lastImportConverted;
    private volatile long lastImportFreed;
    private SharedPreferences prefs;
    private UiTheme theme = UiTheme.of(0);
    private LinearLayout rootView;
    // Cachés de biblioteca: normalizar nombres/etiquetas y contar estados
    // por tarjeta en cada refresco era el costo escondido al buscar.
    private final java.util.Map<String, String> normalizedCache =
            new java.util.HashMap<>();
    private final java.util.Map<String, List<String>> tagsCache =
            new java.util.HashMap<>();
    private java.util.Set<String> stateFileNames = null;
    // v2.18: tamaños .sav/estados de una sola lectura de carpeta por
    // refresco; antes cada tarjeta y la firma hacían exists()/length()
    // por juego (10 estados + .sav) en el hilo de la interfaz.
    private java.util.Map<String, Long> saveFileSizes = null;
    private java.util.Map<String, Long> stateFileSizes = null;
    private static final java.text.SimpleDateFormat LAST_PLAYED_FMT =
            new java.text.SimpleDateFormat("d MMM yyyy", new Locale("es"));
    private String query = "";
    private int sortMode = 0; // 0 recientes, 1 nombre, 2 tamaño, 3 favoritos, 4 tiempo jugado
    private String filterMode = "all"; // all, recent, fav, ds, dsi
    private String tagFilter = "";
    private int viewMode = 0; // 0 cuadrícula, 1 lista
    private int refreshGeneration = 0;
    private String pendingCoverRom = null;
    private String pendingRomName = null; // juego destino de los SAF 3..7
    // v2.24: trabajos únicos con cancelación/estado visible (portadas en
    // lote, respaldo automático y búsqueda de actualización).
    private final java.util.concurrent.atomic.AtomicBoolean coversBatchRunning =
            new java.util.concurrent.atomic.AtomicBoolean(false);
    private volatile boolean coversBatchCancel = false;
    private final java.util.concurrent.atomic.AtomicBoolean autoBackupRunning =
            new java.util.concurrent.atomic.AtomicBoolean(false);
    private final java.util.concurrent.atomic.AtomicBoolean updateCheckRunning =
            new java.util.concurrent.atomic.AtomicBoolean(false);
    private static final long MAX_ROM_BYTES = 1024L * 1024 * 1024;
    private static final long MAX_TOTAL_BYTES = 1536L * 1024 * 1024;
    private static final long MAX_SAV_BYTES = 16L * 1024 * 1024;
    private static final long MAX_STATE_BYTES = 64L * 1024 * 1024;
    private static final long MAX_GBA_BYTES = 64L * 1024 * 1024;
    private static final long MAX_BACKUP_TOTAL_BYTES = 512L * 1024 * 1024;
    // Códigos SAF: 1 importar ROM y 2 portada son los históricos; no reutilizar.
    private static final int REQ_IMPORT_ROM = 1;
    private static final int REQ_COVER = 2;
    private static final int REQ_EXPORT_SAV = 3;
    private static final int REQ_IMPORT_SAV = 4;
    private static final int REQ_EXPORT_BACKUP = 5;
    private static final int REQ_IMPORT_BACKUP = 6;
    private static final int REQ_GBA_SLOT = 7;
    private static final int REQ_SYSTEM_FILES = 8;
    private static final int REQ_GUIDE = 9;
    private static final int REQ_SCAN_TREE = 10;
    // Únicos nombres aceptados en files/system (los aporta el usuario).
    private static final String[] SYSTEM_FILES = {
            "bios7.bin", "bios9.bin", "firmware.bin",
            "dsi_bios7.bin", "dsi_bios9.bin", "dsi_firmware.bin",
            "dsi_nand.bin", "dsi_sd_card.bin"};
    // Todas las claves de ajustes por juego (prefijo game_<romName>_).
    // «smooth» y «audio_volume» son heredadas del emulador y también se borran;
    // los trucos (cheats) y el slot GBA (gba_path/gba_name) van aparte y se conservan.
    private static final String[] GAME_SETTING_KEYS = {
            "profile", "frameskip", "screen_mode", "layout", "audio", "filter",
            "jit", "jit_block", "threaded", "console_mode", "dsi_sd",
            "boot_direct", "fw_settings", "language", "mic_type", "random_mac",
            "wifi_local", "vibration", "turbo_a", "turbo_b", "stylus_zoom",
            "rewind", "smooth", "audio_volume", "volume", "presentation_scale",
            "presentation_mode", "thermal_guard", "tv_mode",
            "gl_presentation"};
    // Portadas cacheadas: refrescar/buscar ya no redecodifica cada imagen
    // ni relee el banner de cada ROM en el hilo de la interfaz.
    private final android.util.LruCache<String, Bitmap> coverCache =
            new android.util.LruCache<String, Bitmap>(12 * 1024) {
                @Override protected int sizeOf(String key, Bitmap value) {
                    return Math.max(1, value.getByteCount() / 1024);
                }
            };
    private final ExecutorService coverExecutor = Executors.newFixedThreadPool(2);
    private final java.util.Set<String> coverPending =
            java.util.Collections.synchronizedSet(new java.util.HashSet<>());
    private final Handler searchHandler = new Handler(Looper.getMainLooper());
    private Runnable pendingSearch;
    private Runnable pendingCoverRefresh;
    private Button addButton;
    private boolean importing = false;
    // volatile: lo leen hilos de fondo (portadas/actualización).
    private volatile boolean destroyed = false;
    private String lastRefreshSignature = null;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("orange_ds", MODE_PRIVATE);
        theme = UiTheme.load(prefs);
        if (Build.VERSION.SDK_INT >= 28) {
            android.view.WindowManager.LayoutParams lp =
                    getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = android.view.WindowManager
                    .LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }
        sortMode = Math.max(0, Math.min(4, prefs.getInt("sort", 0)));
        viewMode = prefs.getInt("library_view", 0) == 1 ? 1 : 0;
        filterMode = prefs.getString("library_filter", "all");
        if (filterMode == null) filterMode = "all";
        tagFilter = prefs.getString("library_tag", "");
        if (tagFilter == null) tagFilter = "";
        romsDir = new File(getFilesDir(), "roms"); romsDir.mkdirs();
        coversDir = new File(getFilesDir(), "covers"); coversDir.mkdirs();
        savesDir = new File(getFilesDir(), "saves"); savesDir.mkdirs();
        statesDir = new File(getFilesDir(), "states"); statesDir.mkdirs();
        systemDir = new File(getFilesDir(), "system"); systemDir.mkdirs();
        gbaDir = new File(getFilesDir(), "gba"); gbaDir.mkdirs();
        // v2.27: temporales de sesiones anteriores fuera de datos/caché.
        new Thread(() -> RomLoader.cleanupTemps(this)).start();

        // v2.15: biblioteca arriba de verdad. Solo barra superior
        // compacta (☰/título/+ROM) y buscador; TODO el menú (Continuar,
        // filtros, etiquetas, orden, vista, accesos y ajustes) vive en
        // la barra lateral deslizable que se cierra al elegir, tocar
        // fuera, deslizarla o con ✕. Sin cuadros naranjas.
        // Gesto de barra lateral sin franja invisible que trague toques:
        // solo se intercepta un deslizamiento claramente horizontal
        // (desde el borde izquierdo para abrir; hacia la izquierda con
        // la barra abierta para cerrar). Tocar portadas/☰ y hacer
        // scroll vertical desde el borde funciona normal.
        FrameLayout frame = new FrameLayout(this) {
            @Override public boolean onInterceptTouchEvent(
                    android.view.MotionEvent e) {
                switch (e.getActionMasked()) {
                    case android.view.MotionEvent.ACTION_DOWN:
                        gestureDownX = e.getX();
                        gestureDownY = e.getY();
                        gestureTracking = drawerOpen
                                || e.getX() <= dp(28);
                        break;
                    case android.view.MotionEvent.ACTION_MOVE:
                        if (gestureTracking) {
                            float dx = e.getX() - gestureDownX;
                            float dy = e.getY() - gestureDownY;
                            if (!drawerOpen && dx > dp(32)
                                    && dx > Math.abs(dy) * 1.4f) {
                                gestureTracking = false;
                                setDrawerOpen(true, true);
                                return true;
                            }
                            if (drawerOpen && dx < -dp(32)
                                    && -dx > Math.abs(dy) * 1.4f) {
                                gestureTracking = false;
                                setDrawerOpen(false, true);
                                return true;
                            }
                            if (Math.abs(dy) > dp(24)
                                    && Math.abs(dy) > Math.abs(dx))
                                gestureTracking = false;
                        }
                        break;
                    case android.view.MotionEvent.ACTION_UP:
                    case android.view.MotionEvent.ACTION_CANCEL:
                        gestureTracking = false;
                        break;
                }
                return false;
            }
            @Override public boolean onTouchEvent(
                    android.view.MotionEvent e) {
                return true; // consume el resto del gesto ya interceptado
            }
        };
        rootFrame = frame;
        frame.setBackgroundColor(theme.bg);
        LinearLayout root = new LinearLayout(this);
        rootView = root;
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(theme.bg);
        root.setPadding(dp(12), dp(8), dp(12), dp(8));
        frame.addView(root, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        // Insets reales: con navegación por botones o gestos, la
        // biblioteca y la barra lateral nunca quedan tapadas.
        frame.setOnApplyWindowInsetsListener((v, insets) -> {
            int left, top, right, bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout());
                int ime = insets.getInsets(WindowInsets.Type.ime()).bottom;
                left = bars.left; top = bars.top; right = bars.right;
                bottom = Math.max(bars.bottom, ime);
            } else {
                left = insets.getSystemWindowInsetLeft();
                top = insets.getSystemWindowInsetTop();
                right = insets.getSystemWindowInsetRight();
                bottom = insets.getSystemWindowInsetBottom();
            }
            root.setPadding(dp(12) + left, dp(8) + top, dp(12) + right, dp(8) + bottom);
            if (drawer != null)
                // v2.18: también el inset derecho (notch en horizontal
                // del otro lado) y el inferior de gestos/botones.
                drawer.setPadding(dp(14) + left, dp(12) + top,
                        dp(14) + right, dp(12) + bottom);
            return insets;
        });

        // Barra superior compacta: ☰ | título/conteo | + ROM
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        Button menuButton = new Button(this);
        menuButton.setText("☰");
        menuButton.setContentDescription("Abrir barra lateral: continuar, accesos y ajustes");
        styleMainButton(menuButton);
        menuButton.setTextSize(18);
        menuButton.setOnClickListener(v -> setDrawerOpen(true, true));
        topBar.addView(menuButton, new LinearLayout.LayoutParams(dp(48), dp(48)));

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        titleBox.setPadding(dp(10), 0, dp(8), 0);
        TextView title = new TextView(this);
        title.setText("Orange DS  v" + appVersionName());
        title.setTextColor(Color.WHITE);
        title.setTextSize(19);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setMaxLines(1);
        titleBox.addView(title);
        countLabel = new TextView(this);
        countLabel.setTextColor(theme.textMuted);
        countLabel.setTextSize(12);
        countLabel.setMaxLines(2);
        countLabel.setLineSpacing(0, 1.1f);
        countLabel.setText("Cargando biblioteca…");
        titleBox.addView(countLabel);
        topBar.addView(titleBox, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1));

        Button add = new Button(this);
        addButton = add;
        add.setText("+ ROM");
        add.setContentDescription("Agregar ROM .nds, .dsi o .ids, o un .zip, .rar o .7z que las contenga");
        styleMainButton(add);
        add.setTextColor(theme.accentSoft);
        add.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        add.setOnClickListener(v -> {
            if (!gate("pick-rom", 900)) return;
            if (importing) { toast("Ya hay una importación en curso…"); return; }
            setDrawerOpen(false, false);
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            // v2.27: referencia persistente al original, sin copiarlo.
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            startActivityForResult(i, REQ_IMPORT_ROM);
        });
        topBar.addView(add, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(48)));
        root.addView(topBar);

        // Buscador compacto; orden y vista están solo en la barra lateral.
        LinearLayout searchRow = new LinearLayout(this);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        searchRow.setPadding(0, dp(6), 0, 0);
        EditText search = new EditText(this);
        searchEdit = search;
        search.setHint("Buscar juego o etiqueta…");
        search.setTextColor(Color.WHITE);
        search.setHintTextColor(theme.textFaint);
        search.setSingleLine(true);
        search.setMinHeight(dp(48));
        search.setTextSize(15);
        search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        search.setPadding(dp(12), dp(8), dp(12), dp(8));
        GradientDrawable searchBg = new GradientDrawable();
        searchBg.setColor(theme.surface);
        searchBg.setCornerRadius(dp(10));
        searchBg.setStroke(dp(1), theme.accentArgb(70));
        search.setBackground(searchBg);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                String next = normalize(s.toString()).trim();
                boolean changed = !next.equals(query);
                query = next;
                if (clearSearchButton != null)
                    clearSearchButton.setVisibility(query.isEmpty() ? View.GONE : View.VISIBLE);
                if (!changed) return;
                if (pendingSearch != null) searchHandler.removeCallbacks(pendingSearch);
                pendingSearch = () -> refresh();
                searchHandler.postDelayed(pendingSearch, 160);
            }
            public void afterTextChanged(Editable s) {}
        });
        search.setContentDescription("Buscar juego o etiqueta en la biblioteca");
        // v2.26: la tecla Buscar del teclado aplica y cierra el teclado,
        // para ver las portadas sin tener que tocar fuera.
        search.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) {
                if (pendingSearch != null) searchHandler.removeCallbacks(pendingSearch);
                refresh();
                android.view.inputmethod.InputMethodManager imm =
                        (android.view.inputmethod.InputMethodManager)
                                getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) imm.hideSoftInputFromWindow(v.getWindowToken(), 0);
                return true;
            }
            return false;
        });
        searchRow.addView(search, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        clearSearchButton = new Button(this);
        Button clearSearch = clearSearchButton;
        clearSearch.setText("✕");
        clearSearch.setContentDescription("Borrar búsqueda");
        clearSearch.setVisibility(View.GONE);
        styleMainButton(clearSearch);
        clearSearch.setOnClickListener(v -> {
            if (pendingSearch != null) searchHandler.removeCallbacks(pendingSearch);
            // setText dispara el watcher una sola vez; sin refresh extra.
            search.setText("");
        });
        LinearLayout.LayoutParams clearLp = new LinearLayout.LayoutParams(dp(48), dp(48));
        clearLp.setMargins(dp(6), 0, 0, 0);
        searchRow.addView(clearSearch, clearLp);
        root.addView(searchRow);

        // Aviso de ROM importada: nombre visible hasta tocarlo.
        importNotice = new TextView(this);
        importNotice.setVisibility(View.GONE);
        importNotice.setTextColor(theme.accentSoft);
        importNotice.setTextSize(13);
        importNotice.setLineSpacing(0, 1.15f);
        importNotice.setPadding(dp(10), dp(8), dp(10), dp(8));
        GradientDrawable noticeBg = new GradientDrawable();
        noticeBg.setColor(theme.accentArgb(28));
        noticeBg.setCornerRadius(dp(10));
        noticeBg.setStroke(dp(1), theme.accentArgb(140));
        importNotice.setBackground(noticeBg);
        importNotice.setContentDescription("ROM importada; tocar para ocultar el aviso");
        importNotice.setOnClickListener(v -> {
            importNotice.setVisibility(View.GONE);
            highlightedRoms.clear();
            refresh();
        });
        LinearLayout.LayoutParams noticeLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        noticeLp.setMargins(0, dp(6), 0, dp(2));
        root.addView(importNotice, noticeLp);

        // La biblioteca manda: ocupa todo el resto de la pantalla.
        ScrollView pageScroll = new ScrollView(this);
        libraryScroll = pageScroll;
        grid = new GridLayout(this);
        grid.setColumnCount(2);
        grid.setPadding(0, dp(6), 0, dp(10));
        pageScroll.addView(grid, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT));
        root.addView(pageScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));

        // ---- Barra lateral deslizable ----
        drawerScrim = new View(this);
        drawerScrim.setBackgroundColor(Color.argb(105, 0, 0, 0)); // velo ligero: la biblioteca se sigue viendo
        drawerScrim.setVisibility(View.GONE);
        drawerScrim.setContentDescription("Cerrar barra lateral");
        drawerScrim.setOnClickListener(v -> setDrawerOpen(false, true));
        frame.addView(drawerScrim, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        drawer = new LinearLayout(this);
        drawer.setOrientation(LinearLayout.VERTICAL);
        // v2.18 diseño propio premium: degradado carbón del tema con
        // borde de acento y esquinas redondeadas solo del lado que
        // mira a la biblioteca; nada de pantalla de Ajustes de Android.
        GradientDrawable drawerBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{theme.surface, theme.bg});
        float dr = dp(18);
        drawerBg.setCornerRadii(new float[]{0, 0, dr, dr, dr, dr, 0, 0});
        drawerBg.setStroke(dp(1), theme.accentArgb(90));
        drawer.setBackground(drawerBg);
        drawer.setPadding(dp(14), dp(12), dp(14), dp(12));
        drawer.setVisibility(View.GONE);
        drawer.setElevation(dp(16));
        int drawerW = Math.min(dp(272),
                (int) (getResources().getDisplayMetrics().widthPixels * 0.80f));
        FrameLayout.LayoutParams drawerLp = new FrameLayout.LayoutParams(
                drawerW, FrameLayout.LayoutParams.MATCH_PARENT);
        drawerLp.gravity = Gravity.START;
        frame.addView(drawer, drawerLp);
        ScrollView drawerScroll = new ScrollView(this);
        LinearLayout drawerBox = new LinearLayout(this);
        drawerBox.setOrientation(LinearLayout.VERTICAL);
        drawerScroll.addView(drawerBox);
        drawer.addView(drawerScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));

        LinearLayout drawerHeader = new LinearLayout(this);
        drawerHeader.setOrientation(LinearLayout.HORIZONTAL);
        drawerHeader.setGravity(Gravity.CENTER_VERTICAL);
        TextView drawerTitle = new TextView(this);
        drawerTitle.setText("Orange DS  v" + appVersionName());
        drawerTitle.setTextColor(Color.WHITE);
        drawerTitle.setTextSize(18);
        drawerTitle.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        drawerHeader.addView(drawerTitle, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        Button drawerClose = new Button(this);
        drawerClose.setText("✕");
        drawerClose.setContentDescription("Cerrar barra lateral");
        styleMainButton(drawerClose);
        drawerClose.setOnClickListener(v -> setDrawerOpen(false, true));
        drawerHeader.addView(drawerClose,
                new LinearLayout.LayoutParams(dp(48), dp(48)));
        drawerBox.addView(drawerHeader);
        TextView drawerSub = new TextView(this);
        drawerSub.setText("Menú · se cierra al elegir, con ✕, tocando fuera o deslizando");
        drawerSub.setTextColor(theme.textMuted);
        drawerSub.setTextSize(12);
        drawerSub.setPadding(0, dp(2), 0, dp(10));
        drawerBox.addView(drawerSub);

        continueBox = new LinearLayout(this);
        continueBox.setOrientation(LinearLayout.VERTICAL);
        drawerBox.addView(continueBox);

        drawerBox.addView(drawerSection("Biblioteca"));
        allQuickButton = quickAction(drawerBox, "▦  Todos", v -> {
            setLibraryFilter("all", "");
            setDrawerOpen(false, true);
            refresh(); scrollLibraryToTop();
        });
        recentQuickButton = quickAction(drawerBox, "🕘  Recientes", v -> {
            setLibraryFilter("recent", "");
            sortMode = 0;
            prefs.edit().putInt("sort", sortMode).apply();
            updateSortLabel();
            setDrawerOpen(false, true);
            refresh(); scrollLibraryToTop();
        });
        favoriteQuickButton = quickAction(drawerBox, "★  Favoritos", v -> {
            setLibraryFilter("fav", "");
            setDrawerOpen(false, true);
            refresh(); scrollLibraryToTop();
        });
        dsQuickButton = quickAction(drawerBox, "DS", v -> {
            setLibraryFilter("ds", "");
            setDrawerOpen(false, true);
            refresh(); scrollLibraryToTop();
        });
        dsiQuickButton = quickAction(drawerBox, "DSi", v -> {
            setLibraryFilter("dsi", "");
            setDrawerOpen(false, true);
            refresh(); scrollLibraryToTop();
        });
        drawerTagBox = new LinearLayout(this);
        drawerTagBox.setOrientation(LinearLayout.VERTICAL);
        drawerBox.addView(drawerTagBox);
        drawerSortButton = quickAction(drawerBox, "", v -> {
            sortMode = (sortMode + 1) % 5;
            prefs.edit().putInt("sort", sortMode).apply();
            updateSortLabel();
            setDrawerOpen(false, true);
            refresh(); scrollLibraryToTop();
        });
        drawerViewButton = quickAction(drawerBox, "", v -> {
            viewMode = viewMode == 0 ? 1 : 0;
            prefs.edit().putInt("library_view", viewMode).apply();
            updateViewLabel();
            setDrawerOpen(false, true);
            refresh(); scrollLibraryToTop();
        });
        updateSortLabel();
        updateViewLabel();
        // v2.26: limpiar búsqueda+filtro+etiqueta de un toque, sin
        // cambiar orden ni vista (eso sigue en Ajustes si se quiere todo).
        quickAction(drawerBox, "↺  Limpiar búsqueda y filtros", v -> {
            clearSearchAndFilters();
        });

        drawerBox.addView(drawerSection("Juegos"));
        // v2.26: aleatorio dentro de la vista actual (búsqueda/filtro/
        // etiqueta que se estén viendo), no de toda la biblioteca.
        quickAction(drawerBox, "🎲  Juego aleatorio (vista actual)", v -> {
            setDrawerOpen(false, false);
            playRandomVisible();
        });
        quickAction(drawerBox, "➕  Agregar ROM", v -> {
            if (addButton != null) addButton.performClick();
        });
        scanButton = quickAction(drawerBox, "🔎  Escanear carpeta", v -> {
            setDrawerOpen(false, false);
            startScanFolder();
        });
        quickAction(drawerBox, "🧹  Liberar espacio · ZIP sin duplicar", v -> {
            setDrawerOpen(false, false);
            showFreeSpace();
        });
        quickAction(drawerBox, "👥  Multijugador (sala con código)", v -> {
            setDrawerOpen(false, false);
            openMultiplayerHome();
        });
        // v2.16: portadas online SOLO al tocar (nada automático).
        quickAction(drawerBox, "🖼  Portadas online (faltantes)", v -> {
            setDrawerOpen(false, false);
            downloadMissingCovers();
        });

        quickAction(drawerBox, "🗂  Colecciones", v -> {
            setDrawerOpen(false, false);
            collectionsDialog();
        });
        quickAction(drawerBox, "📊  Estadísticas y logros", v -> {
            setDrawerOpen(false, false);
            statsDialog();
        });
        quickAction(drawerBox, "⬆  Buscar actualización", v -> {
            setDrawerOpen(false, false);
            checkForUpdate();
        });

        drawerBox.addView(drawerSection("Ajustes"));
        settingsQuickButton = quickAction(drawerBox, "⚙  Ajustes de inicio y biblioteca", v -> {
            boolean show = settingsPanel.getVisibility() != View.VISIBLE;
            if (show) fillSettingsNote();
            settingsPanel.setVisibility(show ? View.VISIBLE : View.GONE);
            styleChip(settingsQuickButton, show);
        });

        settingsPanel = new LinearLayout(this);
        settingsPanel.setOrientation(LinearLayout.VERTICAL);
        settingsPanel.setPadding(dp(10), dp(8), dp(10), dp(10));
        GradientDrawable settingsBg = new GradientDrawable();
        settingsBg.setColor(theme.bg);
        settingsBg.setCornerRadius(dp(12));
        settingsBg.setStroke(dp(1), theme.accentArgb(70));
        settingsPanel.setBackground(settingsBg);
        settingsPanel.setVisibility(View.GONE);
        Button system = settingsButton(settingsPanel,
                "🧩 Sistema / DSi (BIOS, firmware, NAND…)");
        system.setContentDescription("Archivos de sistema DS y DSi aportados por ti");
        system.setOnClickListener(v -> { setDrawerOpen(false, false); systemDialog(); });
        Button resetLibrary = settingsButton(settingsPanel,
                "↺ Restablecer búsqueda, filtros y orden");
        resetLibrary.setOnClickListener(v -> {
            query = "";
            if (searchEdit != null) searchEdit.setText("");
            setLibraryFilter("all", "");
            sortMode = 0;
            prefs.edit().putInt("sort", sortMode).apply();
            updateSortLabel();
            setDrawerOpen(false, true);
            refresh();
            toast("Biblioteca restablecida");
        });
        Button themeButton = settingsButton(settingsPanel,
                "🎨 Tema: " + theme.name() + " (tocar cambia)");
        themeButton.setContentDescription("Cambiar el tema de colores de Orange DS");
        themeButton.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("🎨 Tema de Orange DS")
                .setSingleChoiceItems(UiTheme.NAMES, theme.index, (d, which) -> {
                    prefs.edit().putInt("ui_theme", which).apply();
                    toast("Tema: " + UiTheme.NAMES[which]);
                    d.dismiss();
                    recreate();
                })
                .setNegativeButton("Cancelar", null)
                .show());
        // v2.30: resolución de presentación general (Original/480p/
        // 720p/1080p suave). Honesto: interno 1x, solo reescala el
        // cuadro ya dibujado; cada juego puede apartarse en sus
        // ⚙ Ajustes o en el menú en partida.
        Button resolutionButton = settingsButton(settingsPanel, "");
        Runnable resolutionLabel = () -> resolutionButton.setText(
                "🖥 Resolución de presentación: " + PresentationMode.NAMES[
                        PresentationMode.clamp(prefs.getInt(
                                PresentationMode.PREF_KEY,
                                PresentationMode.DEFAULT))]
                        + " (interno 1x, no HD)");
        resolutionLabel.run();
        resolutionButton.setContentDescription(
                "Resolución de presentación general de Orange DS");
        resolutionButton.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("🖥 Resolución de presentación")
                .setMessage(PresentationMode.NOTE
                        + " Se aplica a todos los juegos salvo que un juego "
                        + "tenga la suya en ⚙ Ajustes del juego.")
                .setSingleChoiceItems(PresentationMode.LABELS,
                        PresentationMode.clamp(prefs.getInt(
                                PresentationMode.PREF_KEY,
                                PresentationMode.DEFAULT)),
                        (d, which) -> {
                            prefs.edit().putInt(PresentationMode.PREF_KEY,
                                    which).apply();
                            resolutionLabel.run();
                            toast("Presentación: "
                                    + PresentationMode.NAMES[which]
                                    + " (interno sigue 1x)");
                            d.dismiss();
                        })
                .setNegativeButton("Cancelar", null)
                .show());
        Button autoLocal = settingsButton(settingsPanel, "");
        Runnable autoLocalLabel = () -> autoLocal.setText(
                "🛡 Respaldo automático local (diario, último juego): "
                        + (prefs.getBoolean("auto_backup_local", true)
                                ? "Activado" : "Desactivado"));
        autoLocalLabel.run();
        autoLocal.setOnClickListener(v -> {
            boolean next = !prefs.getBoolean("auto_backup_local", true);
            prefs.edit().putBoolean("auto_backup_local", next).apply();
            autoLocalLabel.run();
            toast(next ? "Respaldo automático local activado (1 al día, "
                    + "guarda los 3 últimos por juego)"
                    : "Respaldo automático local desactivado");
            if (next) maybeAutoBackup();
        });
        Button autoDav = settingsButton(settingsPanel, "");
        Runnable autoDavLabel = () -> autoDav.setText(
                "☁ Subida automática WebDAV al volver: "
                        + (prefs.getBoolean("auto_backup_webdav", false)
                                ? "Activada" : "Desactivada"));
        autoDavLabel.run();
        autoDav.setOnClickListener(v -> {
            boolean next = !prefs.getBoolean("auto_backup_webdav", false);
            if (next && prefs.getString("webdav_url", "").trim().isEmpty()) {
                toast("Primero guarda tu WebDAV en el menú de un juego "
                        + "(☁ Sincronizar respaldo WebDAV)");
                return;
            }
            prefs.edit().putBoolean("auto_backup_webdav", next).apply();
            autoDavLabel.run();
            toast(next ? "WebDAV automático activado: sube el último juego "
                    + "al volver a la biblioteca si cambió su partida"
                    : "WebDAV automático desactivado");
        });
        // v2.32: novedades y límites honestos visibles en Ajustes.
        Button newsButton = settingsButton(settingsPanel,
                "✨ Novedades v" + appVersionName() + ", qué probar y límites");
        newsButton.setContentDescription(
                "Novedades de esta versión, qué probar y límites honestos");
        newsButton.setOnClickListener(v -> {
            if (!uiAlive()) return;
            new AlertDialog.Builder(this)
                    .setTitle("✨ Orange DS v" + appVersionName())
                    .setMessage("Novedades: los avisos que llegan tarde "
                            + "(buscar actualización, portadas en lote, "
                            + "importación y diagnóstico de red) ya no "
                            + "cierran la app si saliste mientras "
                            + "trabajaban, y las posiciones guardadas de "
                            + "controles y pantallas se sanean al cargar: "
                            + "un valor corrupto o de otro equipo ya no "
                            + "deja un botón o una pantalla fuera de la "
                            + "vista.\n\nQué probar: busca actualización "
                            + "y sal de la app antes de que responda; "
                            + "mueve controles y pantallas, cierra y "
                            + "vuelve a entrar (deben quedar donde los "
                            + "dejaste); edita controles en vertical y "
                            + "horizontal.\n\nLímites honestos: interno "
                            + "1x (256x192 por pantalla), sin render "
                            + "interno 2x/3x/HD en Android; 480p/720p/"
                            + "1080p suave solo reescalan el cuadro ya "
                            + "dibujado. Sin juegos ni BIOS incluidos. "
                            + "Créditos: zakponeck · "
                            + "vargvikernes05@gmail.com · núcleo melonDS "
                            + "GPL-3.0.")
                    .setPositiveButton("Entendido", null)
                    .show();
        });
        settingsNote = new TextView(this);
        settingsNote.setTextColor(theme.textMuted);
        settingsNote.setTextSize(12);
        settingsNote.setLineSpacing(0, 1.2f);
        settingsNote.setPadding(dp(2), dp(8), dp(2), 0);
        settingsPanel.addView(settingsNote);
        LinearLayout.LayoutParams settingsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        settingsLp.setMargins(0, dp(4), 0, dp(4));
        drawerBox.addView(settingsPanel, settingsLp);

        TextView credit = new TextView(this);
        credit.setText("Toca un juego para jugar · ⋮ o toque largo: favorito, etiquetas, portada, ajustes, trucos y respaldos.\n\n"
                + "Orange DS por zakponeck · vargvikernes05@gmail.com\n"
                + "Núcleo melonDS de Arisotura y colaboradores (GPL-3.0) · RAR con junrar (UnRAR) · "
                + "7z con Apache Commons Compress (Apache-2.0). Sin juegos ni BIOS incluidos.");
        credit.setTextColor(theme.textFaint);
        credit.setTextSize(12);
        credit.setLineSpacing(0, 1.2f);
        credit.setPadding(0, dp(14), 0, dp(6));
        drawerBox.addView(credit);

        setContentView(frame);
        frame.requestApplyInsets();
        root.post(() -> refresh());
    }

    // v2.21: el resumen del equipo se calcula al abrir Ajustes, no
    // en el arranque con el panel oculto.
    private void fillSettingsNote() {
        if (settingsNote == null || settingsNote.getText().length() > 0) return;
        settingsNote.setText("La vista, el orden y el filtro se guardan. "
                + "Agregar/escanear guarda referencias ligeras a tus archivos "
                + "originales, sin copiar ni descomprimir juegos a los datos. "
                + "Al jugar se usa un temporal en caché y se borra al salir.\n\n"
                + "Este equipo: " + DeviceCompat.summary(this) + ".\n"
                + "Temas: " + String.join(", ", UiTheme.NAMES) + ". "
                + "El tema se aplica a biblioteca, tarjetas, ajustes y controles.");
    }

    @Override protected void onDestroy() {
        destroyed = true;
        if (pendingSearch != null) searchHandler.removeCallbacks(pendingSearch);
        if (pendingCoverRefresh != null) searchHandler.removeCallbacks(pendingCoverRefresh);
        coverExecutor.shutdownNow();
        super.onDestroy();
    }

    @Override protected void onResume() {
        super.onResume();
        tapGate.reset("play");
        if (grid != null) refresh(false);
        maybeAutoBackup();
    }

    @Override public void onBackPressed() {
        if (drawerOpen) {
            setDrawerOpen(false, true);
            return;
        }
        if (!query.isEmpty() && clearSearchButton != null) {
            clearSearchButton.performClick();
            return;
        }
        if (settingsPanel != null && settingsPanel.getVisibility() == View.VISIBLE) {
            settingsPanel.setVisibility(View.GONE);
            if (settingsQuickButton != null) styleChip(settingsQuickButton, false);
            return;
        }
        if (!"all".equals(filterMode) || !tagFilter.isEmpty()) {
            setLibraryFilter("all", "");
            refresh();
            return;
        }
        super.onBackPressed();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void styleMainButton(Button b) {
        // v2.14 compacto premium: superficie neutra oscura, borde fino,
        // sin relleno naranja y sin botones enormes.
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(14);
        b.setLineSpacing(0, 1.1f);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(10), dp(6), dp(10), dp(6));
        b.setMinWidth(dp(48));
        b.setMinHeight(dp(48));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(theme.surface);
        bg.setCornerRadius(dp(10));
        bg.setStroke(dp(1), theme.accentArgb(64));
        b.setBackground(bg);
    }

    private TextView drawerSection(String text) {
        TextView t = new TextView(this);
        t.setText(text.toUpperCase(Locale.ROOT));
        t.setTextColor(theme.textFaint);
        t.setTextSize(11);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setLetterSpacing(0.08f);
        t.setPadding(dp(2), dp(14), dp(2), dp(6));
        return t;
    }

    /** Barra lateral deslizable: entra/sale con animación y velo. */
    private void setDrawerOpen(boolean open, boolean animate) {
        if (drawer == null || drawerScrim == null) return;
        // v2.31: pedir el estado ya activo no reinicia la animación.
        if (open == drawerOpen
                && (drawer.getVisibility() == View.VISIBLE) == open) return;
        drawerOpen = open;
        int w = drawer.getWidth() > 0 ? drawer.getWidth() : dp(272);
        drawer.animate().cancel();
        if (open) {
            drawerScrim.setVisibility(View.VISIBLE);
            drawer.setVisibility(View.VISIBLE);
            if (animate) {
                drawer.setTranslationX(-w);
                drawer.animate().translationX(0).setDuration(220).start();
            } else {
                drawer.setTranslationX(0);
            }
            drawer.requestFocus();
        } else if (animate && drawer.getVisibility() == View.VISIBLE) {
            drawer.animate().translationX(-w).setDuration(200)
                    .withEndAction(() -> {
                        if (!drawerOpen) {
                            drawer.setVisibility(View.GONE);
                            drawerScrim.setVisibility(View.GONE);
                        }
                    }).start();
        } else {
            drawer.setTranslationX(0);
            drawer.setVisibility(View.GONE);
            drawerScrim.setVisibility(View.GONE);
        }
    }


    // v2.21: al rotar, la barra lateral recalcula su ancho (antes
    // conservaba el de la orientación de arranque).
    private void updateDrawerWidth() {
        if (drawer == null) return;
        int w = Math.min(dp(272),
                (int) (getResources().getDisplayMetrics().widthPixels * 0.80f));
        android.view.ViewGroup.LayoutParams lp = drawer.getLayoutParams();
        if (lp != null && lp.width != w) {
            lp.width = w;
            drawer.setLayoutParams(lp);
        }
    }

    private String appVersionName() {
        try {
            String v = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            return v == null || v.isEmpty() ? "" : v;
        } catch (Exception e) {
            return "";
        }
    }

    private GradientDrawable panelBackground(int color, int strokeAlpha) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(12));
        bg.setStroke(dp(1), theme.accentArgb(Math.min(strokeAlpha, 72)));
        return bg;
    }

    private Button quickAction(LinearLayout row, String text,
                               View.OnClickListener listener) {
        // Fila compacta de la barra lateral (no botón enorme).
        Button b = new Button(this);
        b.setText(text);
        b.setTag("drawer");
        b.setContentDescription(text.replaceAll("^[^A-Za-zÁÉÍÓÚáéíóú]+", ""));
        styleChip(b, false);
        b.setOnClickListener(listener);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48));
        lp.setMargins(0, 0, 0, dp(4));
        row.addView(b, lp);
        return b;
    }

    private void styleChip(Button b, boolean selected) {
        if (b == null) return;
        boolean inDrawer = "drawer".equals(b.getTag());
        b.setAllCaps(false);
        b.setTextColor(selected ? theme.accentSoft : Color.WHITE);
        b.setTextSize(inDrawer ? 14 : 13);
        b.setMaxLines(2);
        b.setLineSpacing(0, 1.1f);
        b.setTypeface(selected ? android.graphics.Typeface.DEFAULT_BOLD
                : android.graphics.Typeface.DEFAULT);
        b.setGravity(inDrawer ? Gravity.START | Gravity.CENTER_VERTICAL
                : Gravity.CENTER);
        b.setPadding(dp(12), dp(5), dp(12), dp(5));
        b.setMinWidth(dp(48));
        b.setMinHeight(dp(48));
        GradientDrawable bg = new GradientDrawable();
        // Seleccionado: tinte translúcido + borde de acento, nunca un
        // cuadro naranja sólido.
        bg.setColor(selected ? theme.accentArgb(34) : theme.surface);
        bg.setCornerRadius(dp(inDrawer ? 10 : 18));
        bg.setStroke(dp(1), theme.accentArgb(selected ? 170 : 56));
        b.setBackground(bg);
        b.setSelected(selected);
    }

    private void updateSortLabel() {
        String name = new String[]{
                "Recientes", "Nombre", "Tamaño", "Favoritos", "Tiempo"}[sortMode];
        if (drawerSortButton != null)
            drawerSortButton.setText("⇅  Orden: " + name);
    }

    private void updateViewLabel() {
        if (drawerViewButton != null)
            drawerViewButton.setText(viewMode == 0
                    ? "▦  Vista: cuadrícula" : "☰  Vista: lista");
    }

    private void setLibraryFilter(String mode, String tag) {
        filterMode = mode == null ? "all" : mode;
        tagFilter = tag == null ? "" : tag;
        prefs.edit().putString("library_filter", filterMode)
                .putString("library_tag", tagFilter).apply();
        updateQuickSelection();
    }

    private void updateQuickSelection() {
        styleChip(allQuickButton, "all".equals(filterMode) && tagFilter.isEmpty());
        styleChip(recentQuickButton, "recent".equals(filterMode) && tagFilter.isEmpty());
        styleChip(favoriteQuickButton, "fav".equals(filterMode) && tagFilter.isEmpty());
        styleChip(dsQuickButton, "ds".equals(filterMode) && tagFilter.isEmpty());
        styleChip(dsiQuickButton, "dsi".equals(filterMode) && tagFilter.isEmpty());
        if (scanButton != null) styleChip(scanButton, false);
    }

    private void scrollLibraryToTop() {
        if (libraryScroll != null) libraryScroll.post(() -> libraryScroll.smoothScrollTo(0, 0));
    }

    private List<String> tagsOf(File rom) {
        String raw = prefs.getString("tags_" + rom.getName(), "");
        if (raw == null) raw = "";
        String key = rom.getName() + "\n" + raw;
        List<String> cached = tagsCache.get(key);
        if (cached != null) return cached;
        List<String> out = new ArrayList<>();
        for (String part : raw.split(",")) {
            String tag = part.trim();
            if (!tag.isEmpty() && !out.contains(tag)) out.add(tag);
        }
        if (tagsCache.size() > 512) tagsCache.clear();
        tagsCache.put(key, out);
        return out;
    }

    private String tagsText(File rom) {
        List<String> tags = tagsOf(rom);
        return tags.isEmpty() ? "" : "🏷 " + String.join(" · ", tags);
    }

    private boolean matchesFilter(File rom) {
        if (!tagFilter.isEmpty()) {
            String wanted = normalize(tagFilter).trim();
            boolean found = false;
            for (String tag : tagsOf(rom))
                if (normalize(tag).trim().equals(wanted)) { found = true; break; }
            if (!found) return false;
        }
        if ("fav".equals(filterMode))
            return prefs.getBoolean("fav_" + rom.getName(), false);
        if ("recent".equals(filterMode))
            return prefs.getLong("played_" + rom.getName(), 0) > 0;
        if ("dsi".equals(filterMode))
            return rom.getName().toLowerCase(Locale.ROOT).endsWith(".dsi");
        if ("ds".equals(filterMode)) {
            String n = rom.getName().toLowerCase(Locale.ROOT);
            return n.endsWith(".nds") || n.endsWith(".ids");
        }
        return true;
    }

    private String filterLabel() {
        if (!tagFilter.isEmpty()) return "etiqueta «" + tagFilter + "»";
        if ("fav".equals(filterMode)) return "favoritos";
        if ("recent".equals(filterMode)) return "recientes";
        if ("dsi".equals(filterMode)) return "DSi";
        if ("ds".equals(filterMode)) return "DS";
        return "todos";
    }

    /** Etiquetas dentro de la barra lateral (v2.15): en la pantalla
     *  principal ya no hay fila de chips sobre las portadas. */
    private void rebuildDrawerTags(File[] files) {
        if (drawerTagBox == null) return;
        drawerTagBox.removeAllViews();
        java.util.TreeMap<String, String> tags = new java.util.TreeMap<>();
        for (File f : files)
            for (String tag : tagsOf(f)) tags.put(normalize(tag).trim(), tag);
        drawerTagBox.setVisibility(tags.isEmpty() ? View.GONE : View.VISIBLE);
        for (String tag : tags.values()) {
            Button row = quickAction(drawerTagBox, "🏷  " + tag, v -> {
                setLibraryFilter("all", tag);
                setDrawerOpen(false, true);
                refresh(); scrollLibraryToTop();
            });
            styleChip(row,
                    normalize(tag).trim().equals(normalize(tagFilter).trim()));
        }
        updateQuickSelection();
    }

    private File mostRecentGame(File[] files) {
        File best = null;
        long bestPlayed = 0;
        for (File f : files) {
            long played = prefs.getLong("played_" + f.getName(), 0);
            if (played > bestPlayed) { bestPlayed = played; best = f; }
        }
        return best;
    }

    private void rebuildContinue(File[] files) {
        if (continueBox == null) return;
        continueBox.removeAllViews();
        File rom = mostRecentGame(files);
        if (rom == null) {
            continueBox.setVisibility(View.GONE);
            return;
        }
        continueBox.setVisibility(View.VISIBLE);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(8), dp(8), dp(8), dp(8));
        card.setBackground(panelBackground(theme.bg, 120));
        ImageView cover = new ImageView(this);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setBackgroundColor(theme.surfaceAlt);
        cover.setContentDescription("Portada de " + baseNameOf(rom).replace('_', ' '));
        card.addView(cover, new LinearLayout.LayoutParams(dp(56), dp(48)));
        bindCover(cover, rom);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(dp(12), 0, dp(8), 0);
        TextView label = new TextView(this);
        label.setText("▶ CONTINUAR");
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        label.setTextColor(theme.accentSoft);
        label.setTextSize(12);
        label.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        texts.addView(label);
        TextView name = new TextView(this);
        name.setText(baseNameOf(rom).replace('_', ' '));
        name.setTextColor(Color.WHITE);
        name.setTextSize(15);
        name.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        name.setMaxLines(2);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setLineSpacing(0, 1.12f);
        texts.addView(name);
        TextView info = new TextView(this);
        long played = prefs.getLong("played_" + rom.getName(), 0);
        info.setText("⏱ " + formatPlaytime(playtimeOf(rom.getName()))
                + " · Estados " + stateCountOf(rom) + "/10 · "
                + (hasSav(rom) ? ".sav ✓" : "sin .sav")
                + (played > 0 ? " · " + formatLastPlayed(played) : ""));
        info.setTextColor(theme.textMuted);
        info.setTextSize(12);
        info.setLineSpacing(0, 1.15f);
        // Info completa, sin recorte.
        texts.addView(info);
        card.addView(texts, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1));

        Button play = new Button(this);
        play.setText("▶");
        play.setContentDescription("Continuar " + baseNameOf(rom).replace('_', ' '));
        styleMainButton(play);
        play.setTextSize(20);
        play.setOnClickListener(v -> { setDrawerOpen(false, false); play(rom); });
        play.setTextColor(theme.accentSoft);
        card.addView(play, new LinearLayout.LayoutParams(dp(48), dp(48)));
        Button menu = new Button(this);
        menu.setText("⋮");
        menu.setContentDescription("Opciones de " + baseNameOf(rom).replace('_', ' '));
        styleMainButton(menu);
        menu.setTextSize(22);
        menu.setOnClickListener(v -> gameMenu(rom));
        LinearLayout.LayoutParams menuLp = new LinearLayout.LayoutParams(dp(48), dp(48));
        menuLp.setMargins(dp(4), 0, 0, 0);
        card.addView(menu, menuLp);
        card.setContentDescription("Continuar " + baseNameOf(rom).replace('_', ' '));
        card.setOnClickListener(v -> { setDrawerOpen(false, false); play(rom); });
        card.setOnLongClickListener(v -> { gameMenu(rom); return true; });
        continueBox.addView(card);
    }

    private void bindCover(ImageView cover, File rom) {
        String coverKey = coverKey(rom);
        cover.setTag(coverKey);
        Bitmap bmp = coverCache.get(coverKey);
        if (bmp != null) {
            cover.setImageBitmap(bmp);
            return;
        }
        cover.setImageBitmap(null);
        if (!coverPending.add(coverKey)) return;
        try {
            coverExecutor.execute(() -> {
                try {
                    Bitmap loaded = loadCover(rom);
                    if (loaded != null && !destroyed) runOnUiThread(() -> {
                        if (destroyed || isFinishing()) return;
                        if (coverKey.equals(cover.getTag()) && cover.isAttachedToWindow()) {
                            cover.setImageBitmap(loaded);
                        } else {
                            if (pendingCoverRefresh != null)
                                searchHandler.removeCallbacks(pendingCoverRefresh);
                            pendingCoverRefresh = () -> refresh();
                            searchHandler.postDelayed(pendingCoverRefresh, 250);
                        }
                    });
                } finally {
                    coverPending.remove(coverKey);
                }
            });
        } catch (Exception e) {
            coverPending.remove(coverKey);
        }
    }

    private void openMultiplayerHome() {
        File[] files = romsDir.listFiles((d, n) -> isRomName(n));
        if (files == null || files.length == 0) {
            toast("Agrega primero un juego para crear o unirte a una sala");
            if (addButton != null) addButton.performClick();
            return;
        }
        File rom = mostRecentGame(files);
        if (rom == null) {
            java.util.Arrays.sort(files, Comparator.comparing(File::getName));
            rom = files[0];
            toast("Abro " + baseNameOf(rom).replace('_', ' ')
                    + " para multijugador; ambos deben usar el mismo juego");
        }
        play(rom, true);
    }

    private void startScanFolder() {
        if (importing) { toast("Ya hay una importación en curso…"); return; }
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(i, REQ_SCAN_TREE);
    }

    @Override public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        // Rotación: insets/notch nuevos y columnas según el nuevo ancho.
        if (rootFrame != null) rootFrame.requestApplyInsets();
        updateDrawerWidth();
        if (grid != null) grid.post(() -> refresh(false));
    }

    static String baseNameOf(File f) {
        return f.getName().replaceAll("(?i)\\.(nds|dsi|ids)$", "");
    }

    static boolean isRomName(String name) {
        if (name == null) return false;
        String n = name.toLowerCase(Locale.ROOT);
        return n.endsWith(".nds") || n.endsWith(".dsi") || n.endsWith(".ids");
    }

    static String romExtOf(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.endsWith(".dsi")) return ".dsi";
        if (n.endsWith(".ids")) return ".ids";
        return ".nds";
    }

    private File savFileOf(File rom) {
        return new File(savesDir, baseNameOf(rom) + ".sav");
    }

    private int stateCountOf(File rom) {
        String base = baseNameOf(rom);
        int count = 0;
        // v2.12: una sola lectura de la carpeta por refresco en vez de
        // 10 exists() por tarjeta en el hilo de la interfaz.
        java.util.Set<String> names = stateFileNames;
        for (int i = 1; i <= 10; i++) {
            String name = base + ".state" + i;
            if (names != null ? names.contains(name)
                    : new File(statesDir, name).exists()) count++;
        }
        return count;
    }

    static String formatPlaytime(long seconds) {
        if (seconds <= 0) return "0 min";
        if (seconds < 60) return seconds + " s";
        long minutes = seconds / 60;
        if (minutes < 60) return minutes + " min";
        long hours = minutes / 60;
        long rest = minutes % 60;
        return rest == 0 ? hours + " h" : hours + " h " + rest + " min";
    }

    static String formatLastPlayed(long millis) {
        // Solo se llama desde la interfaz; reutilizar evita crear un
        // formateador por tarjeta en cada refresco.
        synchronized (LAST_PLAYED_FMT) {
            return LAST_PLAYED_FMT.format(new java.util.Date(millis));
        }
    }

    /** Segundos jugados (playtime_<romName>); acepta long o int. */
    private long playtimeOf(String romName) {
        try {
            return prefs.getLong("playtime_" + romName, 0);
        } catch (ClassCastException e) {
            return prefs.getInt("playtime_" + romName, 0);
        }
    }

    private String gamePrefixOf(File rom) {
        return "game_" + rom.getName() + "_";
    }

    static String normalize(String s) {
        String n = Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFD);
        return n.replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT)
                .replace('_', ' ').replace('-', ' ');
    }

    private boolean matchesQuery(File f) {
        if (query.isEmpty()) return true;
        String tagsJoined = String.join(" ", tagsOf(f));
        String cacheKey = f.getName() + "\n" + tagsJoined;
        String name = normalizedCache.get(cacheKey);
        if (name == null) {
            name = normalize(baseNameOf(f) + " " + tagsJoined
                    + " " + romExtOf(f.getName()).substring(1));
            if (normalizedCache.size() > 512) normalizedCache.clear();
            normalizedCache.put(cacheKey, name);
        }
        for (String word : query.split("\\s+"))
            if (!word.isEmpty() && !name.contains(word)) return false;
        return true;
    }

    private void refresh() { refresh(true); }

    // force=false al volver a la biblioteca o girar: si nada cambió
    // (ROMs, portadas, favoritos, recientes, búsqueda, orden, ancho),
    // no se reconstruyen tarjetas ni se reencolan portadas.
    private void refresh(boolean force) {
        File[] files = romsDir.listFiles((d, n) -> isRomName(n));
        if (files == null) files = new File[0];
        File[] stateFiles = statesDir.listFiles();
        stateFileSizes = new java.util.HashMap<>();
        if (stateFiles != null)
            for (File sf : stateFiles) stateFileSizes.put(sf.getName(), sf.length());
        stateFileNames = stateFileSizes.keySet();
        File[] saveFiles = savesDir.listFiles();
        saveFileSizes = new java.util.HashMap<>();
        if (saveFiles != null)
            for (File sf : saveFiles) saveFileSizes.put(sf.getName(), sf.length());
        StringBuilder sig = new StringBuilder(256 + files.length * 96);
        sig.append(query).append('|').append(sortMode).append('|')
                .append(filterMode).append('|').append(tagFilter).append('|')
                .append(viewMode).append('|')
                .append(highlightedRoms).append(':')
                .append(System.currentTimeMillis() < highlightUntil).append('|')
                .append(getResources().getDisplayMetrics().widthPixels);
        java.util.Arrays.sort(files, Comparator.comparing(File::getName));
        for (File f : files) {
            sig.append('|').append(f.getName()).append(':').append(f.length())
                    .append(':').append(f.lastModified())
                    .append(':').append(prefs.getBoolean("fav_" + f.getName(), false))
                    .append(':').append(prefs.getLong("played_" + f.getName(), 0))
                    .append(':').append(playtimeOf(f.getName()))
                    .append(':').append(prefs.getString("tags_" + f.getName(), ""));
            // Al volver del emulador, la tarjeta debe reflejar .sav y estados
            // nuevos sin reconstruir cuando nada cambió.
            Long savLen = saveFileSizes.get(baseNameOf(f) + ".sav");
            sig.append(":sav=").append(savLen == null ? "-" : savLen);
            String base = baseNameOf(f);
            for (int i = 1; i <= 10; i++) {
                Long stLen = stateFileSizes.get(base + ".state" + i);
                sig.append(":st").append(i).append('=')
                        .append(stLen == null ? -1 : stLen);
            }
        }
        File[] covers = coversDir.listFiles();
        if (covers != null) {
            java.util.Arrays.sort(covers, Comparator.comparing(File::getName));
            for (File c : covers)
                sig.append("|c:").append(c.getName()).append(':').append(c.length())
                        .append(':').append(c.lastModified());
        }
        String signature = sig.toString();
        if (!force && signature.equals(lastRefreshSignature)) return;
        lastRefreshSignature = signature;
        final int generation = ++refreshGeneration;
        rebuildContinue(files);
        rebuildDrawerTags(files);
        grid.removeAllViews();
        List<File> games = new ArrayList<>();
        for (File f : files) {
            if (matchesQuery(f) && matchesFilter(f)) games.add(f);
        }
        Comparator<File> cmp;
        if (sortMode == 1) cmp = Comparator.comparing(f -> f.getName().toLowerCase(Locale.ROOT));
        else if (sortMode == 2) cmp = (a, b) -> Long.compare(RomRef.displaySize(b), RomRef.displaySize(a));
        else if (sortMode == 3) cmp = (a, b) -> {
            boolean fa = prefs.getBoolean("fav_" + a.getName(), false);
            boolean fb = prefs.getBoolean("fav_" + b.getName(), false);
            if (fa != fb) return fa ? -1 : 1;
            return a.getName().compareToIgnoreCase(b.getName());
        };
        else if (sortMode == 4) cmp = (a, b) -> {
            long ta = playtimeOf(a.getName());
            long tb = playtimeOf(b.getName());
            if (ta != tb) return Long.compare(tb, ta);
            return a.getName().compareToIgnoreCase(b.getName());
        };
        else cmp = (a, b) -> {
            long pa = prefs.getLong("played_" + a.getName(), 0);
            long pb = prefs.getLong("played_" + b.getName(), 0);
            if (pa != pb) return Long.compare(pb, pa);
            return a.getName().compareToIgnoreCase(b.getName());
        };
        games.sort(cmp);
        // ROM recién importada arriba y resaltada: visible sin buscarla.
        if (!highlightedRoms.isEmpty()
                && System.currentTimeMillis() < highlightUntil) {
            games.sort((a, b) -> {
                boolean ha = highlightedRoms.contains(a.getName());
                boolean hb = highlightedRoms.contains(b.getName());
                return ha == hb ? 0 : (ha ? -1 : 1);
            });
        }

        long visibleBytes = 0;
        for (File f : games) visibleBytes += RomRef.displaySize(f);
        String countText = games.size() + " de " + files.length
                + (files.length == 1 ? " juego" : " juegos")
                + " · " + filterLabel()
                + (query.isEmpty() ? "" : " · «" + query + "»")
                + " · " + (viewMode == 0 ? "cuadrícula" : "lista")
                + (games.isEmpty() ? "" : " · " + formatSize(visibleBytes));
        countLabel.setText(countText);
        int widthPx = getResources().getDisplayMetrics().widthPixels;
        int cols = viewMode == 1 ? 1
                : Math.max(2, Math.min(5, widthPx / dp(168)));
        if (games.isEmpty()) {
            LinearLayout emptyBox = new LinearLayout(this);
            emptyBox.setOrientation(LinearLayout.VERTICAL);
            emptyBox.setGravity(Gravity.CENTER_HORIZONTAL);
            emptyBox.setPadding(dp(16), dp(22), dp(16), dp(22));
            GradientDrawable emptyBg = new GradientDrawable();
            emptyBg.setColor(theme.surface);
            emptyBg.setCornerRadius(dp(12));
            emptyBg.setStroke(dp(1), theme.accentArgb(64));
            emptyBox.setBackground(emptyBg);
            TextView empty = new TextView(this);
            empty.setText(files.length == 0
                    ? "Todavía no hay ROMs en tu biblioteca.\nAgrega un .nds/.dsi/.ids, escanea una carpeta o importa un .zip/.rar/.7z."
                    : "Ningún juego coincide con este filtro"
                            + (query.isEmpty() ? "" : " y «" + query + "»")
                            + ".\nPrueba con Todos, menos palabras o borra la búsqueda.");
            empty.setTextColor(theme.textMuted);
            empty.setTextSize(15);
            empty.setLineSpacing(0, 1.2f);
            empty.setGravity(Gravity.CENTER);
            emptyBox.addView(empty);
            final boolean noFiles = files.length == 0;
            Button emptyAction = new Button(this);
            emptyAction.setText(noFiles ? "🔎 Escanear carpeta" : "↺ Ver todos");
            styleMainButton(emptyAction);
            emptyAction.setOnClickListener(v -> {
                if (noFiles) startScanFolder();
                else {
                    if (!query.isEmpty() && clearSearchButton != null)
                        clearSearchButton.performClick();
                    setLibraryFilter("all", "");
                    refresh();
                }
            });
            LinearLayout.LayoutParams eaLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            eaLp.setMargins(0, dp(14), 0, 0);
            emptyBox.addView(emptyAction, eaLp);
            GridLayout.LayoutParams emptyLp = new GridLayout.LayoutParams();
            emptyLp.width = Math.max(dp(200), widthPx - dp(24));
            emptyLp.columnSpec = GridLayout.spec(0, cols);
            emptyBox.setLayoutParams(emptyLp);
            grid.setColumnCount(cols);
            grid.addView(emptyBox);
            return;
        }
        grid.setColumnCount(cols);
        int cardW = viewMode == 1 ? widthPx - dp(24) - dp(6)
                : (widthPx - dp(24) - cols * dp(6)) / cols;
        // Tarjetas por presupuesto de tiempo (v2.12): se agregan las que
        // quepan en ~8 ms por cuadro y se sigue en el siguiente vsync,
        // en vez de tandas fijas de 24 cada 16 ms. Biblioteca chica:
        // todo de una; grande: sin congelar ni tardar de más. Si cambia
        // búsqueda/filtro, la tanda vieja se descarta por generación.
        final int[] next = {0};
        Runnable addChunk = new Runnable() {
            @Override public void run() {
                if (destroyed || generation != refreshGeneration) return;
                long deadline = System.nanoTime() + 8_000_000L;
                while (next[0] < games.size()) {
                    grid.addView(card(games.get(next[0]++), cardW));
                    if (next[0] % 4 == 0 && System.nanoTime() >= deadline)
                        break;
                }
                if (next[0] < games.size())
                    grid.postOnAnimation(this);
            }
        };
        addChunk.run();
    }

    private TextView cardText(String text, int color, int size, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(color);
        t.setTextSize(size);
        if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setLineSpacing(0, 1.12f);
        // Texto completo: meta/etiquetas crecen en vez de cortarse.
        return t;
    }

    private String gameMetaLine(File rom) {
        String ext = romExtOf(rom.getName()).substring(1).toUpperCase(Locale.ROOT);
        return ext + " · " + formatSize(RomRef.displaySize(rom))
                + (RomRef.isRef(rom) ? " · sin duplicar" : " · copia interna")
                + " · ⏱ " + formatPlaytime(playtimeOf(rom.getName()));
    }

    private boolean hasSav(File rom) {
        java.util.Map<String, Long> m = saveFileSizes;
        return m != null ? m.containsKey(baseNameOf(rom) + ".sav")
                : savFileOf(rom).exists();
    }

    private String gameSaveLine(File rom) {
        long played = prefs.getLong("played_" + rom.getName(), 0);
        return "Estados " + stateCountOf(rom) + "/10 · "
                + (hasSav(rom) ? ".sav ✓" : "sin .sav")
                + (played > 0 ? " · último: " + formatLastPlayed(played) : " · nuevo");
    }

    private Button cardMenuButton(File rom) {
        Button menu = new Button(this);
        menu.setText("⋮");
        menu.setContentDescription("Opciones de " + baseNameOf(rom).replace('_', ' '));
        styleMainButton(menu);
        menu.setTextSize(19);
        menu.setOnClickListener(v -> gameMenu(rom));
        return menu;
    }

    private boolean isHighlighted(File rom) {
        return highlightedRoms.contains(rom.getName())
                && System.currentTimeMillis() < highlightUntil;
    }

    private GradientDrawable cardBackground(File rom) {
        if (!isHighlighted(rom)) return panelBackground(theme.surface, 72);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(theme.accentArgb(30));
        bg.setCornerRadius(dp(12));
        bg.setStroke(dp(2), theme.accent);
        return bg;
    }

    private TextView newBadge() {
        TextView badge = new TextView(this);
        badge.setText("NUEVO · recién importado");
        badge.setTextColor(theme.accentSoft);
        badge.setTextSize(11);
        badge.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        badge.setPadding(0, dp(2), 0, 0);
        return badge;
    }

    private View card(File rom, int cardW) {
        boolean fav = prefs.getBoolean("fav_" + rom.getName(), false);
        String displayName = (fav ? "★ " : "") + baseNameOf(rom).replace('_', ' ');
        if (viewMode == 1) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setTag(rom.getName());
            card.setPadding(dp(7), dp(7), dp(7), dp(7));
            card.setBackground(cardBackground(rom));
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = cardW;
            lp.setMargins(dp(3), dp(3), dp(3), dp(3));
            card.setLayoutParams(lp);

            ImageView cover = new ImageView(this);
            cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
            cover.setBackgroundColor(theme.surfaceAlt);
            cover.setContentDescription("Portada de " + baseNameOf(rom).replace('_', ' '));
            card.addView(cover, new LinearLayout.LayoutParams(dp(72), dp(62)));
            bindCover(cover, rom);

            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setPadding(dp(12), 0, dp(8), 0);
            TextView name = cardText(displayName, Color.WHITE, 14, true);
            name.setMaxLines(4);
            texts.addView(name);
            if (isHighlighted(rom)) texts.addView(newBadge());
            texts.addView(cardText(gameMetaLine(rom), theme.textMuted, 12, false));
            texts.addView(cardText(gameSaveLine(rom), theme.textFaint, 12, false));
            String tags = tagsText(rom);
            if (!tags.isEmpty()) {
                TextView tagView = cardText(tags, theme.accentSoft, 12, false);
                texts.addView(tagView);
            }
            card.addView(texts, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1));

            Button play = new Button(this);
            play.setText("▶");
            play.setContentDescription("Jugar " + baseNameOf(rom).replace('_', ' '));
            styleMainButton(play);
            play.setTextColor(theme.accentSoft);
            play.setTextSize(16);
            play.setOnClickListener(v -> play(rom));
            card.addView(play, new LinearLayout.LayoutParams(dp(48), dp(48)));
            LinearLayout.LayoutParams menuLp = new LinearLayout.LayoutParams(dp(48), dp(48));
            menuLp.setMargins(dp(4), 0, 0, 0);
            card.addView(cardMenuButton(rom), menuLp);
            card.setContentDescription("Jugar " + baseNameOf(rom).replace('_', ' ')
                    + (fav ? ", favorito" : "") + ". Botón ⋮ para opciones");
            card.setFocusable(true);
            card.setOnClickListener(v -> play(rom));
            card.setOnLongClickListener(v -> { gameMenu(rom); return true; });
            return card;
        }

        LinearLayout card = new LinearLayout(this);
        card.setTag(rom.getName());
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(7), dp(7), dp(7), dp(7));
        card.setBackground(cardBackground(rom));
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
        lp.width = cardW;
        lp.setMargins(dp(3), dp(3), dp(3), dp(3));
        card.setLayoutParams(lp);

        ImageView cover = new ImageView(this);
        cover.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(96)));
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setBackgroundColor(theme.surfaceAlt);
        cover.setContentDescription("Portada de " + baseNameOf(rom).replace('_', ' '));
        card.addView(cover);
        bindCover(cover, rom);

        TextView name = cardText(displayName, Color.WHITE, 13, true);
        name.setMaxLines(4);
        name.setMinHeight(dp(34));
        name.setPadding(0, dp(5), 0, 0);
        card.addView(name);
        if (isHighlighted(rom)) card.addView(newBadge());
        card.addView(cardText(gameMetaLine(rom), theme.textMuted, 12, false));
        card.addView(cardText(gameSaveLine(rom), theme.textFaint, 12, false));
        String tags = tagsText(rom);
        if (!tags.isEmpty()) {
            TextView tagView = cardText(tags, theme.accentSoft, 12, false);
            card.addView(tagView);
        }

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, dp(6), 0, 0);
        Button play = new Button(this);
        play.setText("▶ Jugar");
        play.setContentDescription("Jugar " + baseNameOf(rom).replace('_', ' '));
        styleMainButton(play);
        play.setTextColor(theme.accentSoft);
        play.setTextSize(13);
        play.setOnClickListener(v -> play(rom));
        actions.addView(play, new LinearLayout.LayoutParams(0, dp(48), 1));
        LinearLayout.LayoutParams menuLp = new LinearLayout.LayoutParams(dp(48), dp(48));
        menuLp.setMargins(dp(4), 0, 0, 0);
        actions.addView(cardMenuButton(rom), menuLp);
        card.addView(actions);

        card.setContentDescription("Jugar " + baseNameOf(rom).replace('_', ' ')
                + (fav ? ", favorito" : "") + ". Botón ⋮ para opciones");
        card.setFocusable(true);
        card.setOnClickListener(v -> play(rom));
        card.setOnLongClickListener(v -> { gameMenu(rom); return true; });
        return card;
    }

    // v2.26: limpia búsqueda, filtro y etiqueta conservando orden/vista.
    private void clearSearchAndFilters() {
        if (pendingSearch != null) searchHandler.removeCallbacks(pendingSearch);
        query = "";
        if (searchEdit != null && searchEdit.getText().length() > 0)
            searchEdit.setText("");
        setLibraryFilter("all", "");
        setDrawerOpen(false, true);
        refresh();
        scrollLibraryToTop();
        toast("Búsqueda y filtros limpios: viendo todos");
    }

    // v2.26: elige al azar entre los juegos que coinciden con la
    // búsqueda/filtro/etiqueta actuales. Si hay más de uno, evita
    // repetir el último aleatorio para que no salga el mismo seguido.
    private void playRandomVisible() {
        File[] files = romsDir == null ? null
                : romsDir.listFiles((d, n) -> isRomName(n));
        List<File> games = new ArrayList<>();
        if (files != null)
            for (File f : files)
                if (matchesQuery(f) && matchesFilter(f)) games.add(f);
        if (games.isEmpty()) {
            toast("No hay juegos en esta vista: limpia búsqueda/filtros o agrega una ROM");
            return;
        }
        String last = prefs.getString("last_random_rom", "");
        List<File> pool = games;
        if (games.size() > 1) {
            List<File> rest = new ArrayList<>();
            for (File f : games) if (!f.getName().equals(last)) rest.add(f);
            if (!rest.isEmpty()) pool = rest;
        }
        File rom = pool.get(java.util.concurrent.ThreadLocalRandom.current()
                .nextInt(pool.size()));
        prefs.edit().putString("last_random_rom", rom.getName()).apply();
        toast("🎲 Aleatorio: " + baseNameOf(rom).replace('_', ' '));
        play(rom);
    }

    private void play(File rom) { play(rom, false); }

    private void play(File rom, boolean openMultiplayer) {
        // v2.31: doble toque en una tarjeta abría dos emuladores.
        if (rom == null || !gate("play", 1500)) return;
        prefs.edit().putLong("played_" + rom.getName(), System.currentTimeMillis()).apply();
        Intent i = new Intent(this, EmulatorActivity.class);
        i.putExtra("rom", rom.getAbsolutePath());
        i.putExtra("open_multiplayer", openMultiplayer);
        startActivity(i);
    }

    private void gameMenu(File rom) {
        if (rom == null || !gate("game-menu:" + rom.getName(), 700)) return;
        String base = baseNameOf(rom);
        boolean fav = prefs.getBoolean("fav_" + rom.getName(), false);
        String gbaName = prefs.getString(gamePrefixOf(rom) + "gba_name", null);
        boolean hasGba = new File(gbaDir, base + ".gba").exists();
        String[] items = {
                "▶ Jugar",
                fav ? "☆ Quitar de favoritos" : "★ Agregar a favoritos",
                "🏷 Etiquetas" + (tagsOf(rom).isEmpty() ? ""
                        : ": " + String.join(", ", tagsOf(rom))),
                "🖼 Cambiar portada (imagen)",
                "🎨 Portada automática (icono del juego)",
                "🌐 Descargar portada online (solo al pedirla)",
                "⚙ Ajustes de este juego",
                "🃏 Trucos Action Replay",
                "⬆ Exportar partida .sav",
                "⬇ Importar partida .sav",
                "📦 Exportar respaldo ZIP del juego",
                "📥 Importar respaldo ZIP del juego",
                "🎮 Slot GBA: " + (hasGba
                        ? (gbaName != null ? gbaName : base + ".gba") : "vacío"),
                "📝 Notas y guía offline",
                "☁ Sincronizar respaldo WebDAV",
                "🏆 RetroAchievements",
                "🛠 Editor de partida .sav",
                "ℹ Información",
                "🗑 Borrar ROM de la biblioteca"};
        new AlertDialog.Builder(this)
                .setTitle(base.replace('_', ' '))
                .setItems(items, (d, which) -> {
                    switch (which) {
                        case 0: play(rom); break;
                        case 1:
                            prefs.edit().putBoolean("fav_" + rom.getName(), !fav).apply();
                            refresh(); break;
                        case 2: tagsDialog(rom); break;
                        case 3: {
                            pendingCoverRom = rom.getName();
                            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                            i.addCategory(Intent.CATEGORY_OPENABLE);
                            i.setType("image/*");
                            startActivityForResult(i, REQ_COVER);
                            break;
                        }
                        case 4: {
                            File c = new File(coversDir, base + ".png");
                            if (!c.exists()) {
                                toast("Ya usa la portada automática (icono del juego)");
                            } else if (c.delete()) {
                                coverCache.evictAll();
                                refresh(); toast("Portada automática restaurada");
                            } else {
                                toast("No se pudo quitar la portada personalizada");
                            }
                            break;
                        }
                        case 5: downloadCoverOnline(rom, true); break;
                        case 6: gameSettings(rom); break;
                        case 7: cheatsDialog(rom); break;
                        case 8: exportSav(rom); break;
                        case 9: pickForRom(rom, REQ_IMPORT_SAV); break;
                        case 10: exportBackup(rom); break;
                        case 11: pickForRom(rom, REQ_IMPORT_BACKUP); break;
                        case 12: gbaSlotMenu(rom); break;
                        case 13: notesDialog(rom); break;
                        case 14: webDavDialog(rom); break;
                        case 15: retroAchievementsDialog(rom); break;
                        case 16: saveEditorDialog(rom); break;
                        case 17: gameInfo(rom); break;
                        case 18:
                            new AlertDialog.Builder(this)
                                    .setTitle("Borrar ROM")
                                    .setMessage("¿Borrar «" + rom.getName()
                                            + "» de la biblioteca? Tu partida .sav, estados,"
                                            + " ajustes y trucos se conservan.")
                                    .setPositiveButton("Borrar", (dd, w) -> {
                                        if (rom.delete()) { toast("ROM borrada; tu .sav se conserva"); refresh(); }
                                        else toast("No se pudo borrar la ROM");
                                    })
                                    .setNegativeButton("Cancelar", null)
                                    .show();
                            break;
                    }
                })
                .show();
    }



    // ---- v2.16: portadas online solo al pedirlas (libretro-thumbnails) ----
    private boolean fetchCoverOnline(File rom) {
        String base = baseNameOf(rom);
        String clean = base.replace('_', ' ')
                .replaceAll("\\[[^\\]]*\\]", " ")
                .replaceAll("\\([^)]*\\)", " ")
                .replaceAll("\\s+", " ").trim();
        String[] names = {base.replace('_', ' '), clean,
                clean + " (USA)", clean + " (Europe)", clean + " (Japan)"};
        java.util.LinkedHashSet<String> tried = new java.util.LinkedHashSet<>();
        for (String name : names) {
            if (name.isEmpty() || !tried.add(name)) continue;
            java.net.HttpURLConnection c = null;
            Bitmap bmp = null;
            try {
                String enc = java.net.URLEncoder.encode(name, "UTF-8")
                        .replace("+", "%20");
                c = (java.net.HttpURLConnection)
                        new java.net.URL("https://raw.githubusercontent.com/"
                        + "libretro-thumbnails/Nintendo_-_Nintendo_DS/master/"
                        + "Named_Boxarts/" + enc + ".png").openConnection();
                c.setConnectTimeout(8000); c.setReadTimeout(12000);
                if (c.getResponseCode() != 200) continue;
                // v2.24: descarga acotada a caché y decodificación con
                // muestreo; antes decodeStream sin límite y escritura
                // directa truncaban la portada anterior.
                File dl = new File(getCacheDir(),
                        "cover-dl-" + System.nanoTime() + ".png");
                try {
                    try (InputStream in = c.getInputStream()) {
                        copyCapped(in, dl, 8L * 1024 * 1024, 1);
                    }
                    bmp = decodeBounded(dl.getAbsolutePath(), 512);
                } finally {
                    dl.delete();
                }
                if (bmp == null) continue;
                File out = new File(coversDir, base + ".png");
                File tmp = new File(out.getAbsolutePath()
                        + ".tmp-" + System.nanoTime());
                try {
                    boolean ok;
                    try (FileOutputStream fos = new FileOutputStream(tmp)) {
                        ok = bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
                        fos.getFD().sync();
                    }
                    if (!ok || tmp.length() <= 0 || !tmp.renameTo(out)
                            || out.length() <= 0)
                        continue;
                    return true;
                } finally {
                    if (tmp.exists()) tmp.delete();
                }
            } catch (Exception ignored) {
            } finally {
                if (bmp != null) bmp.recycle();
                if (c != null) c.disconnect();
            }
        }
        return false;
    }

    private void downloadCoverOnline(File rom, boolean announce) {
        if (announce) toast("Buscando portada online de "
                + baseNameOf(rom).replace('_', ' ') + "…");
        new Thread(() -> {
            boolean ok = fetchCoverOnline(rom);
            runOnUiThread(() -> {
                if (!uiAlive()) return;
                if (ok) { coverCache.evictAll(); refresh(); }
                if (announce) toast(ok ? "Portada online puesta"
                        : "No se encontró portada online con ese nombre; "
                        + "puedes poner una imagen a mano");
            });
        }, "cover-online").start();
    }

    private void downloadMissingCovers() {
        if (coversBatchRunning.get()) {
            toast("Ya se están buscando portadas en lote…");
            return;
        }
        File[] files = romsDir.listFiles((d, n) -> isRomName(n));
        if (files == null || files.length == 0) {
            toast("No hay juegos en la biblioteca"); return;
        }
        java.util.List<File> missing = new ArrayList<>();
        for (File rom : files)
            if (!new File(coversDir, baseNameOf(rom) + ".png").exists())
                missing.add(rom);
        if (missing.isEmpty()) {
            toast("Todos tus juegos ya tienen portada personalizada");
            return;
        }
        // v2.24: lote con progreso, cancelación y sin duplicar el trabajo
        // si se toca dos veces. Solo faltantes: tus portadas no se pisan.
        coversBatchRunning.set(true);
        coversBatchCancel = false;
        TextView progress = new TextView(this);
        progress.setTextColor(theme.textMuted);
        progress.setTextSize(15);
        progress.setLineSpacing(0, 1.25f);
        progress.setPadding(dp(20), dp(14), dp(20), dp(8));
        progress.setText("0 de " + missing.size() + "…");
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("🖼 Portadas online en lote")
                .setView(progress)
                .setNegativeButton("Cancelar lote", (d, w) -> {
                    coversBatchCancel = true;
                    toast("Cancelando tras la portada actual…");
                })
                .setCancelable(false)
                .create();
        dialog.show();
        new Thread(() -> {
            int ok = 0, processed = 0;
            for (File rom : missing) {
                if (coversBatchCancel || destroyed) break;
                final int current = processed + 1;
                final int foundSoFar = ok;
                final String label = baseNameOf(rom).replace('_', ' ');
                runOnUiThread(() -> { if (uiAlive()) progress.setText(current + " de "
                        + missing.size() + " · " + label
                        + "\nEncontradas: " + foundSoFar); });
                if (fetchCoverOnline(rom)) ok++;
                processed++;
            }
            final int done = ok, tried = processed;
            final boolean cancelled = coversBatchCancel;
            coversBatchRunning.set(false);
            runOnUiThread(() -> {
                if (dialog.isShowing()) dialog.dismiss();
                if (!uiAlive()) return;
                coverCache.evictAll(); refresh();
                toast((cancelled ? "Lote cancelado: " : "Portadas online: ")
                        + done + " encontradas de " + tried + " buscadas"
                        + (tried < missing.size()
                                ? " (" + (missing.size() - tried)
                                        + " sin buscar)" : ""));
            });
        }, "covers-online").start();
    }


    // ---------- v2.24: perfil C75, colecciones, estadísticas,
    // actualización y respaldo automático ----------

    /** Perfil por juego pensado para el realme C75 de Brandon: rinde sin
     *  inventar resolución interna (sigue 1x) y sin tocar controles,
     *  pantallas, trucos ni consola/DSi. */
    private void applyC75Profile(File rom) {
        String p = gamePrefixOf(rom);
        prefs.edit()
                .putInt(p + "profile", 0)              // Rendimiento
                .putInt(p + "frameskip", -1)           // automático
                .putBoolean(p + "jit", DeviceCompat.jitAvailable())
                .putInt(p + "jit_block", 32)
                .putBoolean(p + "threaded", true)
                .putBoolean(p + "audio", true)
                .putFloat(p + "volume", 1f)
                .putFloat(p + "audio_volume", 1f)
                .putInt(p + "presentation_scale", 1)
                .putInt(p + "presentation_mode", 0)
                .putBoolean(p + "thermal_guard", true)
                .putBoolean(p + "rewind", false)
                .apply();
        toast("Perfil C75 aplicado a " + baseNameOf(rom).replace('_', ' ')
                + ": Rendimiento, frameskip auto, JIT bloque 32, hilos, "
                + "audio 100%, presentación 1x y protección por calor. "
                + "Controles/pantallas/trucos no se tocaron");
    }

    private List<File> libraryRoms() {
        List<File> out = new ArrayList<>();
        File[] files = romsDir.listFiles((d, n) -> isRomName(n));
        if (files != null) out.addAll(Arrays.asList(files));
        out.sort(Comparator.comparing(f -> normalize(baseNameOf(f))));
        return out;
    }

    /** Colecciones = etiquetas con gestión completa: crear eligiendo
     *  juegos, ver (filtra la biblioteca), renombrar y quitar de todos. */
    private void collectionsDialog() {
        if (!gate("collections", 700)) return;
        collectionsDialogInner();
    }

    private void collectionsDialogInner() {
        java.util.Map<String, Integer> counts =
                new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (File rom : libraryRoms())
            for (String tag : tagsOf(rom))
                counts.merge(tag, 1, Integer::sum);
        List<String> names = new ArrayList<>(counts.keySet());
        String[] items = new String[names.size() + 1];
        items[0] = "➕ Crear colección…";
        for (int i = 0; i < names.size(); i++)
            items[i + 1] = "🗂 " + names.get(i) + "  (" + counts.get(names.get(i))
                    + (counts.get(names.get(i)) == 1 ? " juego)" : " juegos)");
        new AlertDialog.Builder(this)
                .setTitle("🗂 Colecciones")
                .setItems(items, (d, which) -> {
                    if (which == 0) createCollectionDialog();
                    else collectionOptionsDialog(names.get(which - 1));
                })
                .setNegativeButton("Cerrar", null)
                .show();
    }

    private void createCollectionDialog() {
        List<File> roms = libraryRoms();
        if (roms.isEmpty()) { toast("No hay juegos en la biblioteca"); return; }
        LinearLayout box = dialogBox();
        EditText name = labeledEdit(box, "Nombre de la colección", "", false, false);
        name.setHint("Ej.: Para terminar, Pokémon, Favoritos DS");
        new AlertDialog.Builder(this)
                .setTitle("➕ Nueva colección")
                .setView(dialogScroll(box))
                .setPositiveButton("Elegir juegos", (d, w) -> {
                    String clean = name.getText().toString().trim()
                            .replaceAll("\\s+", " ").replace(",", " ");
                    if (clean.length() > 24) clean = clean.substring(0, 24).trim();
                    if (clean.isEmpty()) {
                        toast("Pon un nombre a la colección");
                        return;
                    }
                    pickCollectionGames(clean, roms);
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void pickCollectionGames(String collection, List<File> roms) {
        String[] labels = new String[roms.size()];
        boolean[] checked = new boolean[roms.size()];
        for (int i = 0; i < roms.size(); i++) {
            labels[i] = baseNameOf(roms.get(i)).replace('_', ' ');
            for (String tag : tagsOf(roms.get(i)))
                if (normalize(tag).equals(normalize(collection))) checked[i] = true;
        }
        new AlertDialog.Builder(this)
                .setTitle("🗂 «" + collection + "»: elige juegos")
                .setMultiChoiceItems(labels, checked,
                        (d, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton("Guardar colección", (d, w) -> {
                    int added = 0, removed = 0, skipped = 0;
                    for (int i = 0; i < roms.size(); i++) {
                        File rom = roms.get(i);
                        List<String> tags = new ArrayList<>(tagsOf(rom));
                        boolean has = false;
                        for (String tag : tags)
                            if (normalize(tag).equals(normalize(collection)))
                                has = true;
                        if (checked[i] && !has) {
                            if (tags.size() >= 8) { skipped++; continue; }
                            tags.add(collection); added++;
                        } else if (!checked[i] && has) {
                            tags.removeIf(tag -> normalize(tag)
                                    .equals(normalize(collection)));
                            removed++;
                        } else continue;
                        if (tags.isEmpty())
                            prefs.edit().remove("tags_" + rom.getName()).apply();
                        else
                            prefs.edit().putString("tags_" + rom.getName(),
                                    String.join(", ", tags)).apply();
                    }
                    toast("Colección «" + collection + "»: +" + added
                            + " juegos, −" + removed
                            + (skipped > 0 ? ", " + skipped
                                    + " sin espacio (máx. 8 etiquetas)" : ""));
                    refresh();
                    collectionsDialogInner();
                })
                .setNegativeButton("Cancelar", (d, w) -> collectionsDialogInner())
                .show();
    }

    private void collectionOptionsDialog(String collection) {
        new AlertDialog.Builder(this)
                .setTitle("🗂 " + collection)
                .setItems(new String[]{"👁 Ver en la biblioteca",
                        "✏ Renombrar colección",
                        "🗑 Quitar de todos los juegos"}, (d, which) -> {
                    if (which == 0) {
                        setLibraryFilter("all", collection);
                        refresh();
                        scrollLibraryToTop();
                    } else if (which == 1) {
                        renameCollectionDialog(collection);
                    } else {
                        new AlertDialog.Builder(this)
                                .setTitle("Quitar colección")
                                .setMessage("¿Quitar «" + collection
                                        + "» de todos los juegos? "
                                        + "Los juegos no se borran.")
                                .setPositiveButton("Quitar", (dd, w) -> {
                                    int n = retagCollection(collection, null);
                                    if (normalize(tagFilter)
                                            .equals(normalize(collection)))
                                        setLibraryFilter("all", "");
                                    toast("Colección quitada de " + n
                                            + " juegos");
                                    refresh();
                                    collectionsDialogInner();
                                })
                                .setNegativeButton("Cancelar",
                                        (dd, w) -> collectionsDialogInner())
                                .show();
                    }
                })
                .setNegativeButton("Volver", (d, w) -> collectionsDialogInner())
                .show();
    }

    private void renameCollectionDialog(String collection) {
        LinearLayout box = dialogBox();
        EditText name = labeledEdit(box, "Nuevo nombre", collection, false, false);
        new AlertDialog.Builder(this)
                .setTitle("✏ Renombrar «" + collection + "»")
                .setView(dialogScroll(box))
                .setPositiveButton("Renombrar", (d, w) -> {
                    String clean = name.getText().toString().trim()
                            .replaceAll("\\s+", " ").replace(",", " ");
                    if (clean.length() > 24) clean = clean.substring(0, 24).trim();
                    if (clean.isEmpty()) {
                        toast("Pon un nombre a la colección");
                        return;
                    }
                    int n = retagCollection(collection, clean);
                    if (normalize(tagFilter).equals(normalize(collection)))
                        setLibraryFilter("all", clean);
                    toast("Colección renombrada en " + n + " juegos");
                    refresh();
                    collectionsDialogInner();
                })
                .setNegativeButton("Cancelar", (d, w) -> collectionsDialogInner())
                .show();
    }

    /** Renombra (newName) o quita (null) una colección en toda la biblioteca. */
    private int retagCollection(String oldName, String newName) {
        int changed = 0;
        for (File rom : libraryRoms()) {
            List<String> tags = new ArrayList<>(tagsOf(rom));
            boolean has = false;
            for (String tag : tags)
                if (normalize(tag).equals(normalize(oldName))) has = true;
            if (!has) continue;
            tags.removeIf(tag -> normalize(tag).equals(normalize(oldName)));
            if (newName != null) {
                boolean dup = false;
                for (String tag : tags)
                    if (normalize(tag).equals(normalize(newName))) dup = true;
                if (!dup) tags.add(newName);
            }
            if (tags.isEmpty())
                prefs.edit().remove("tags_" + rom.getName()).apply();
            else
                prefs.edit().putString("tags_" + rom.getName(),
                        String.join(", ", tags)).apply();
            changed++;
        }
        return changed;
    }

    private void statsDialog() {
        if (!gate("stats", 700)) return;
        List<File> roms = libraryRoms();
        long totalPlay = 0;
        File mostPlayed = null;
        long mostPlay = 0;
        int favorites = 0, withSav = 0, states = 0, covers = 0;
        int raUnlocked = 0, raTotal = 0, raPoints = 0;
        java.util.Set<String> collections = new java.util.HashSet<>();
        for (File rom : roms) {
            long play = playtimeOf(rom.getName());
            totalPlay += play;
            if (play > mostPlay) { mostPlay = play; mostPlayed = rom; }
            if (prefs.getBoolean("fav_" + rom.getName(), false)) favorites++;
            File sav = savFileOf(rom);
            if (sav.exists() && sav.length() > 0) withSav++;
            states += stateCountOf(rom);
            if (new File(coversDir, baseNameOf(rom) + ".png").exists()) covers++;
            for (String tag : tagsOf(rom)) collections.add(normalize(tag));
            List<RetroLocal.Achievement> ra = RetroLocal.deserialize(
                    prefs.getString(gamePrefixOf(rom) + "ra_local_list", ""));
            raTotal += ra.size();
            for (RetroLocal.Achievement a : ra)
                if (a.unlocked) { raUnlocked++; raPoints += a.points; }
        }
        StringBuilder sb = new StringBuilder();
        sb.append("🎮 Juegos en biblioteca: ").append(roms.size()).append('\n');
        sb.append("⏱ Tiempo total jugado: ").append(formatPlaytime(totalPlay))
                .append('\n');
        if (mostPlayed != null)
            sb.append("🏅 Más jugado: ")
                    .append(baseNameOf(mostPlayed).replace('_', ' '))
                    .append(" (").append(formatPlaytime(mostPlay)).append(")\n");
        sb.append("★ Favoritos: ").append(favorites).append('\n');
        sb.append("🗂 Colecciones: ").append(collections.size()).append('\n');
        sb.append("💾 Partidas .sav: ").append(withSav)
                .append(" · estados guardados: ").append(states).append('\n');
        int refs = 0, copies = 0;
        long refBytes = 0, copyBytes = 0;
        for (File rom : roms) {
            if (RomRef.isRef(rom)) { refs++; refBytes += RomRef.displaySize(rom); }
            else { copies++; copyBytes += rom.length(); }
        }
        sb.append("🔗 Sin duplicar (referencias): ").append(refs)
                .append(" · ").append(formatSize(refBytes))
                .append(" en tus archivos originales\n");
        sb.append("💾 Copias internas antiguas: ").append(copies)
                .append(" · ").append(formatSize(copyBytes))
                .append(" en datos de la app\n");
        sb.append("🖼 Portadas personalizadas: ").append(covers)
                .append(" de ").append(roms.size()).append('\n');
        sb.append("🏆 Logros RA locales: ").append(raUnlocked).append(" de ")
                .append(raTotal).append(" (").append(raPoints)
                .append(" puntos)\n");
        sb.append("\nOrange DS v").append(appVersionName())
                .append(" · por zakponeck · vargvikernes05@gmail.com\n")
                .append("Núcleo melonDS (GPL-3.0), sin juegos ni BIOS incluidos.");
        new AlertDialog.Builder(this)
                .setTitle("📊 Estadísticas y logros")
                .setMessage(sb.toString())
                .setPositiveButton("Compartir resumen", (d, w) -> {
                    Intent send = new Intent(Intent.ACTION_SEND);
                    send.setType("text/plain");
                    send.putExtra(Intent.EXTRA_TEXT,
                            "Orange DS · mis estadísticas\n" + sb);
                    try {
                        startActivity(Intent.createChooser(send,
                                "Compartir estadísticas"));
                    } catch (Exception e) { toast(sb.toString()); }
                })
                .setNegativeButton("Cerrar", null)
                .show();
    }

    /** Busca la última Release en GitHub solo al tocar; no instala nada
     *  solo: abre la descarga oficial para que Brandon decida. */
    private void checkForUpdate() {
        if (!updateCheckRunning.compareAndSet(false, true)) {
            toast("Ya se está buscando actualización…");
            return;
        }
        toast("Buscando actualización de Orange DS…");
        new Thread(() -> {
            String msg;
            String downloadUrl = null;
            String latest = null;
            try {
                java.net.HttpURLConnection c = (java.net.HttpURLConnection)
                        new java.net.URL("https://api.github.com/repos/"
                                + "zakponeck/orange-ds/releases/latest")
                                .openConnection();
                c.setConnectTimeout(10000);
                c.setReadTimeout(15000);
                c.setRequestProperty("User-Agent",
                        "OrangeDS/" + appVersionName());
                c.setRequestProperty("Accept", "application/vnd.github+json");
                try {
                    int code = c.getResponseCode();
                    if (code != 200) throw new IOException("HTTP " + code);
                    StringBuilder body = new StringBuilder();
                    try (InputStream in = c.getInputStream()) {
                        byte[] buf = new byte[8192];
                        int n, zero = 0;
                        while ((n = in.read(buf)) >= 0) {
                            if (n == 0) {
                                if (++zero > 1000)
                                    throw new IOException("lectura detenida");
                                continue;
                            }
                            zero = 0;
                            if (body.length() + n > 1024 * 1024)
                                throw new IOException("respuesta demasiado grande");
                            body.append(new String(buf, 0, n, "UTF-8"));
                        }
                    }
                    org.json.JSONObject root =
                            new org.json.JSONObject(body.toString());
                    latest = root.optString("tag_name", "").replaceFirst("^v", "");
                    org.json.JSONArray assets = root.optJSONArray("assets");
                    if (assets != null)
                        for (int i = 0; i < assets.length(); i++) {
                            org.json.JSONObject a = assets.optJSONObject(i);
                            if (a == null) continue;
                            String name = a.optString("name", "");
                            if (name.startsWith("Orange-DS-v")
                                    && name.endsWith(".apk"))
                                downloadUrl = a.optString(
                                        "browser_download_url", null);
                        }
                    if (latest.isEmpty())
                        throw new IOException("GitHub no devolvió versión");
                    msg = null;
                } finally {
                    c.disconnect();
                }
            } catch (Exception e) {
                msg = "No se pudo buscar actualización: " + e.getMessage();
            }
            final String error = msg, url = downloadUrl, version = latest;
            updateCheckRunning.set(false);
            runOnUiThread(() -> {
                if (!uiAlive()) return;
                if (error != null) { toast(error); return; }
                String current = appVersionName();
                int cmp = compareVersions(version, current);
                if (cmp <= 0) {
                    toast("Ya tienes la última versión (v" + current + ")");
                    return;
                }
                AlertDialog.Builder b = new AlertDialog.Builder(this)
                        .setTitle("⬆ Orange DS v" + version + " disponible")
                        .setMessage("Tienes v" + current + ". La nueva se "
                                + "instala encima con la misma firma; tus "
                                + "juegos y partidas se conservan.")
                        .setNegativeButton("Ahora no", null);
                if (url != null && url.startsWith("https://github.com/")) {
                    b.setPositiveButton("Abrir descarga oficial", (d, w) -> {
                        try {
                            startActivity(new Intent(Intent.ACTION_VIEW,
                                    Uri.parse(url)));
                        } catch (Exception e) {
                            toast("No se pudo abrir el navegador");
                        }
                    });
                    b.setNeutralButton("Copiar enlace", (d, w) -> {
                        android.content.ClipboardManager cm =
                                (android.content.ClipboardManager)
                                        getSystemService(CLIPBOARD_SERVICE);
                        if (cm != null) cm.setPrimaryClip(
                                android.content.ClipData.newPlainText(
                                        "Orange DS", url));
                        toast("Enlace de descarga copiado");
                    });
                } else {
                    b.setPositiveButton("Entendido", null);
                }
                b.show();
            });
        }, "update-check").start();
    }

    private static int compareVersions(String a, String b) {
        String[] pa = (a == null ? "" : a).split("\\.");
        String[] pb = (b == null ? "" : b).split("\\.");
        for (int i = 0; i < Math.max(pa.length, pb.length); i++) {
            int va = 0, vb = 0;
            try { va = i < pa.length ? Integer.parseInt(pa[i].replaceAll("\\D", "")) : 0; }
            catch (Exception ignored) {}
            try { vb = i < pb.length ? Integer.parseInt(pb[i].replaceAll("\\D", "")) : 0; }
            catch (Exception ignored) {}
            if (va != vb) return va < vb ? -1 : 1;
        }
        return 0;
    }

    /** Respaldo automático al volver a la biblioteca: local diario del
     *  último juego (3 copias por juego) y, solo si Brandon lo activó,
     *  subida WebDAV cuando la partida cambió desde la última subida. */
    private void maybeAutoBackup() {
        if (prefs == null || romsDir == null) return;
        boolean local = prefs.getBoolean("auto_backup_local", true);
        boolean dav = prefs.getBoolean("auto_backup_webdav", false);
        if (!local && !dav) return;
        if (!autoBackupRunning.compareAndSet(false, true)) return;
        new Thread(() -> {
            try {
                File rom = null;
                long best = 0;
                for (File f : libraryRoms()) {
                    long played = prefs.getLong("played_" + f.getName(), 0);
                    if (played > best) { best = played; rom = f; }
                }
                if (rom == null || backupEntries(rom).isEmpty()) return;
                String base = baseNameOf(rom);
                if (local) {
                    String day = new java.text.SimpleDateFormat(
                            "yyyyMMdd", Locale.US).format(new java.util.Date());
                    File dir = new File(getFilesDir(), "backups/auto");
                    dir.mkdirs();
                    File dest = new File(dir, base + "-" + day + ".zip");
                    if (!dest.exists() || dest.length() <= 0) {
                        File tmp = new File(dest.getAbsolutePath()
                                + ".tmp-" + System.nanoTime());
                        try {
                            try (OutputStream os = new FileOutputStream(tmp)) {
                                writeBackupZip(rom, os);
                            }
                            if (tmp.length() <= 0 || !tmp.renameTo(dest)
                                    || dest.length() <= 0)
                                throw new IOException("respaldo automático vacío");
                            pruneAutoBackups(dir, base);
                            final String name = dest.getName();
                            runOnUiThread(() -> {
                                if (!destroyed)
                                    toast("🛡 Respaldo automático guardado: "
                                            + name);
                            });
                        } finally {
                            if (tmp.exists()) tmp.delete();
                        }
                    }
                }
                if (dav) {
                    long newest = 0;
                    for (File f : backupEntries(rom).values())
                        newest = Math.max(newest, f.lastModified());
                    long uploaded = prefs.getLong(
                            "webdav_auto_uploaded_" + rom.getName(), 0);
                    String url = prefs.getString("webdav_url", "").trim();
                    if (!url.isEmpty() && newest > uploaded) {
                        uploadWebDavBackup(rom, url,
                                prefs.getString("webdav_user", ""),
                                prefs.getString("webdav_pass", ""));
                        prefs.edit().putLong(
                                "webdav_auto_uploaded_" + rom.getName(),
                                newest).apply();
                        runOnUiThread(() -> {
                            if (!destroyed)
                                toast("☁ Respaldo WebDAV automático subido");
                        });
                    }
                }
            } catch (Exception e) {
                // Automático = silencioso salvo que Brandon lo activó a
                // propósito para WebDAV; el local reintenta mañana.
                if (prefs.getBoolean("auto_backup_webdav", false))
                    runOnUiThread(() -> {
                        if (!destroyed)
                            toast("Respaldo automático no completado: "
                                    + e.getMessage());
                    });
            } finally {
                autoBackupRunning.set(false);
            }
        }, "auto-backup").start();
    }

    private void pruneAutoBackups(File dir, String base) {
        File[] files = dir.listFiles((d, n) -> n.startsWith(base + "-")
                && n.endsWith(".zip"));
        if (files == null || files.length <= 3) return;
        Arrays.sort(files, Comparator.comparingLong(File::lastModified));
        for (int i = 0; i < files.length - 3; i++) files[i].delete();
    }

    private void tagsDialog(File rom) {
        LinearLayout box = dialogBox();
        TextView intro = new TextView(this);
        intro.setText("Separa etiquetas con comas. Ej.: Pokémon, RPG, para terminar. "
                + "Aparecen como filtros arriba y también se pueden buscar.");
        intro.setTextColor(theme.textMuted);
        intro.setTextSize(14);
        intro.setLineSpacing(0, 1.2f);
        box.addView(intro);
        EditText edit = labeledEdit(box, "Etiquetas",
                String.join(", ", tagsOf(rom)), false, false);
        edit.setHint("Pokémon, RPG");
        new AlertDialog.Builder(this)
                .setTitle("🏷 Etiquetas · " + baseNameOf(rom).replace('_', ' '))
                .setView(dialogScroll(box))
                .setPositiveButton("Guardar", (d, w) -> {
                    List<String> clean = new ArrayList<>();
                    for (String part : edit.getText().toString().split(",")) {
                        String tag = part.trim().replaceAll("\\s+", " ");
                        if (tag.length() > 24) tag = tag.substring(0, 24).trim();
                        boolean exists = false;
                        for (String old : clean)
                            if (normalize(old).equals(normalize(tag))) exists = true;
                        if (!tag.isEmpty() && !exists && clean.size() < 8) clean.add(tag);
                    }
                    if (clean.isEmpty())
                        prefs.edit().remove("tags_" + rom.getName()).apply();
                    else
                        prefs.edit().putString("tags_" + rom.getName(),
                                String.join(", ", clean)).apply();
                    toast(clean.isEmpty() ? "Etiquetas borradas"
                            : "Etiquetas guardadas: " + String.join(", ", clean));
                    refresh();
                })
                .setNeutralButton("Borrar", (d, w) -> {
                    prefs.edit().remove("tags_" + rom.getName()).apply();
                    if (!tagFilter.isEmpty()) setLibraryFilter("all", "");
                    toast("Etiquetas borradas");
                    refresh();
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    /** Selector SAF de archivo para una acción sobre este juego. */
    private void pickForRom(File rom, int requestCode) {
        if (importing) { toast("Ya hay una importación en curso…"); return; }
        pendingRomName = rom.getName();
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        startActivityForResult(i, requestCode);
    }

    private void createForRom(File rom, int requestCode, String title, String mime) {
        if (importing) { toast("Ya hay una importación en curso…"); return; }
        pendingRomName = rom.getName();
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(mime);
        i.putExtra(Intent.EXTRA_TITLE, title);
        startActivityForResult(i, requestCode);
    }

    private void exportSav(File rom) {
        if (!savFileOf(rom).exists()) {
            toast("Este juego todavía no tiene partida .sav que exportar");
            return;
        }
        createForRom(rom, REQ_EXPORT_SAV, baseNameOf(rom) + ".sav",
                "application/octet-stream");
    }

    private void exportBackup(File rom) {
        if (backupEntries(rom).isEmpty()) {
            toast("Todavía no hay .sav, estados ni portada que respaldar");
            return;
        }
        createForRom(rom, REQ_EXPORT_BACKUP,
                baseNameOf(rom) + "-respaldo-orange-ds.zip", "application/zip");
    }

    private void gbaSlotMenu(File rom) {
        String base = baseNameOf(rom);
        File gba = new File(gbaDir, base + ".gba");
        String gbaName = prefs.getString(gamePrefixOf(rom) + "gba_name", null);
        String[] items = gba.exists()
                ? new String[]{"🎮 Elegir otro archivo GBA (.gba/.zip/.rar/.7z)",
                        "🗑 Quitar slot GBA"}
                : new String[]{"🎮 Elegir archivo GBA (.gba/.zip/.rar/.7z)"};
        new AlertDialog.Builder(this)
                .setTitle("Slot GBA · " + base.replace('_', ' '))
                .setMessage(gba.exists()
                        ? "Actual: " + (gbaName != null ? gbaName : gba.getName())
                                + " (" + formatSize(gba.length()) + ")"
                        : "Vacío. Elige una ROM .gba (suelta o en .zip/.rar/.7z)"
                                + " para el slot GBA de este juego.")
                .setItems(items, (d, which) -> {
                    if (which == 0) {
                        pickForRom(rom, REQ_GBA_SLOT);
                    } else {
                        new AlertDialog.Builder(this)
                                .setTitle("Quitar slot GBA")
                                .setMessage("¿Quitar la ROM GBA enlazada a «"
                                        + base.replace('_', ' ') + "»?")
                                .setPositiveButton("Quitar", (dd, w) -> {
                                    boolean ok = !gba.exists() || gba.delete();
                                    prefs.edit()
                                            .remove(gamePrefixOf(rom) + "gba_path")
                                            .remove(gamePrefixOf(rom) + "gba")
                                            .remove(gamePrefixOf(rom) + "gba_name")
                                            .apply();
                                    toast(ok ? "Slot GBA vacío"
                                            : "No se pudo borrar el archivo GBA");
                                    refresh();
                                })
                                .setNegativeButton("Cancelar", null)
                                .show();
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    /** Ajustes por juego: se guardan con prefijo game_<romName>_ y los lee el emulador. */
    private void gameSettings(File rom) {
        String p = gamePrefixOf(rom);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), dp(8));

        sectionLabel(box, "Rendimiento");
        TextView devNote = new TextView(this);
        devNote.setText("Este equipo: " + DeviceCompat.summary(this)
                + ". APK universal: arm64-v8a y x86_64 con JIT; "
                + "armeabi-v7a y x86 con intérprete (más lento). "
                + "Perfil Automático: en gama baja sin renderer por hilos, "
                + "bloque JIT 16 y audio ligero; en gama media/alta, "
                + "hilos, bloque 32 y audio lineal.\n"
                + "Orange DS por zakponeck · vargvikernes05@gmail.com · "
                + "melonDS (GPL-3.0), sin juegos ni BIOS incluidos.");
        devNote.setTextColor(theme.textMuted);
        devNote.setTextSize(13);
        devNote.setLineSpacing(0, 1.2f);
        devNote.setPadding(dp(2), dp(4), dp(2), dp(4));
        box.addView(devNote);
        choiceSetting(box, p, "profile", "Perfil",
                new String[]{"Rendimiento", "Equilibrado", "Calidad", "Batería", "Automático"},
                new int[]{0, 1, 2, 3, 4},
                Math.max(0, Math.min(4, prefs.getInt("profile", 0))), null);
        choiceSetting(box, p, "frameskip", "Frameskip",
                new String[]{"Automático", "Sin saltos", "1", "2", "3"},
                new int[]{-1, 0, 1, 2, 3},
                Math.max(-1, Math.min(3, prefs.getInt("frameskip", -1))), null);
        boolSetting(box, p, "jit", DeviceCompat.jitAvailable()
                ? "JIT (compilación rápida)"
                : "JIT (no disponible en " + DeviceCompat.effectiveAbi() + ")",
                DeviceCompat.jitAvailable());
        choiceSetting(box, p, "jit_block", "Bloque JIT",
                new String[]{"8", "16", "32"}, new int[]{8, 16, 32}, 32, null);
        boolSetting(box, p, "threaded", "Renderizado en hilos",
                !DeviceCompat.lowRam(this)
                        && Runtime.getRuntime().availableProcessors() > 4);

        sectionLabel(box, "Pantalla y audio");
        choiceSetting(box, p, "screen_mode", "Modo de pantalla",
                new String[]{"Doble movable", "Libro izquierda/derecha",
                        "Solo superior", "Solo inferior táctil",
                        "Híbrida superior grande", "Híbrida inferior grande"},
                new int[]{0, 1, 2, 3, 4, 5}, 0, null);
        choiceSetting(box, p, "layout", "Orden de pantallas (clásico)",
                new String[]{"Arriba / Abajo", "Abajo / Arriba"},
                new int[]{0, 1}, 0, null);
        // Filtro: si nunca se tocó, hereda el «smooth» clásico (suave = 1).
        int filterDefault = prefs.contains(p + "filter") ? 0
                : (prefs.getBoolean(p + "smooth",
                        prefs.getBoolean("smooth", false)) ? 1 : 0);
        choiceSetting(box, p, "filter", "Filtro de imagen",
                new String[]{"Píxel", "Suave", "LCD", "CRT", "Nitidez HD",
                        "HD Suave+", "HD Bordes GPU"},
                new int[]{0, 1, 2, 3, 4, 5, 6}, filterDefault,
                // Mantén «smooth»/GL en sincronía con el emulador.
                value -> prefs.edit().putBoolean(p + "smooth", value == 1)
                        .putBoolean(p + "gl_presentation", value >= 4)
                        .apply());
        // v2.30: resolución de presentación por juego (-1 = general
        // de la biblioteca). Interno 1x honesto, ver PresentationMode.
        choiceSetting(box, p, "presentation_mode",
                "🖥 Resolución de presentación",
                new String[]{"General (biblioteca)",
                        PresentationMode.LABELS[0], PresentationMode.LABELS[1],
                        PresentationMode.LABELS[2], PresentationMode.LABELS[3]},
                new int[]{-1, 0, 1, 2, 3}, -1, null);
        TextView resNote = new TextView(this);
        resNote.setText(PresentationMode.NOTE
                + " General usa el selector de Ajustes de la biblioteca.");
        resNote.setTextColor(theme.textMuted);
        resNote.setTextSize(13);
        resNote.setLineSpacing(0, 1.2f);
        resNote.setPadding(dp(2), dp(4), dp(2), dp(4));
        box.addView(resNote);
        boolSetting(box, p, "audio", "Audio", prefs.getBoolean("audio", true));

        sectionLabel(box, "Consola / DSi");
        choiceSetting(box, p, "console_mode", "Consola",
                new String[]{"DS", "DSi"}, new int[]{0, 1}, 0, null);
        boolSetting(box, p, "dsi_sd", "Tarjeta SD de DSi", false);
        boolSetting(box, p, "boot_direct", "Arranque directo al juego", true);
        boolSetting(box, p, "fw_settings", "Usar ajustes del firmware", false);
        choiceSetting(box, p, "language", "Idioma de la consola",
                new String[]{"Japonés", "Inglés", "Francés", "Alemán",
                        "Italiano", "Español"},
                new int[]{0, 1, 2, 3, 4, 5}, 5, null);
        choiceSetting(box, p, "mic_type", "Micrófono",
                new String[]{"Soplido", "Ruido blanco"}, new int[]{0, 1}, 0, null);
        boolSetting(box, p, "random_mac", "MAC aleatoria", false);
        boolSetting(box, p, "wifi_local", "Wi-Fi local (multijugador)", false);
        TextView note = new TextView(this);
        note.setText("El modo DSi usa los archivos que importes en «Sistema / DSi»"
                + " (dsi_bios7.bin, dsi_bios9.bin, dsi_firmware.bin, dsi_nand.bin"
                + " y, si la activas, dsi_sd_card.bin).");
        note.setTextColor(theme.textMuted);
        note.setTextSize(13);
        note.setLineSpacing(0, 1.2f);
        note.setPadding(dp(2), dp(4), dp(2), dp(4));
        box.addView(note);

        sectionLabel(box, "TV, calor y presentación");
        choiceSetting(box, p, "presentation_scale", "Escalado de presentación",
                new String[]{"1x nítido", "2x suave", "3x suave", "4x suave"},
                new int[]{1, 2, 3, 4}, 1, null);
        boolSetting(box, p, "thermal_guard", "Protección por calor/batería", true);
        boolSetting(box, p, "gl_presentation",
                "Presentación OpenGL ES 3.0 (GPU)", false);
        choiceSetting(box, p, "tv_mode", "Pantalla externa / TV",
                new String[]{"Apagada", "Solo superior", "Ambas pantallas"},
                new int[]{0, 1, 2}, 0, null);
        TextView tvNote = new TextView(this);
        tvNote.setText("El escalado es de presentación: el núcleo sigue software 1x. "
                + "Su OpenGL interno pide GL core 3.1/GLSL 140 de escritorio (Android "
                + "trae OpenGL ES); en Ajustes del juego puedes activar la "
                + "presentación OpenGL ES 3.0 por GPU.");
        tvNote.setTextColor(theme.textMuted);
        tvNote.setTextSize(13);
        tvNote.setLineSpacing(0, 1.2f);
        tvNote.setPadding(dp(2), dp(4), dp(2), dp(4));
        box.addView(tvNote);

        sectionLabel(box, "Entrada y extras");
        boolSetting(box, p, "vibration", "Vibración", false);
        boolSetting(box, p, "turbo_a", "Turbo A", false);
        boolSetting(box, p, "turbo_b", "Turbo B", false);
        boolSetting(box, p, "stylus_zoom", "Zoom con stylus", false);
        boolSetting(box, p, "rewind", "Rebobinado", false);

        Button c75Btn = settingsButton(box,
                "📱 Aplicar perfil recomendado C75 a este juego");
        c75Btn.setContentDescription("Perfil de rendimiento para realme C75");
        Button clearBtn = settingsButton(box,
                "Usar ajustes generales (borrar los de este juego)");
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("⚙ " + baseNameOf(rom).replace('_', ' '))
                .setView(scroll)
                .setPositiveButton("Listo", null)
                .create();
        c75Btn.setOnClickListener(v -> {
            applyC75Profile(rom);
            dialog.dismiss();
            gameSettings(rom);
        });
        clearBtn.setOnClickListener(v -> {
            SharedPreferences.Editor e = prefs.edit();
            for (String k : GAME_SETTING_KEYS) e.remove(p + k);
            e.apply();
            dialog.dismiss();
            toast("Ajustes del juego borrados (trucos y slot GBA se conservan)");
            gameSettings(rom); // reabre con los valores generales
        });
        dialog.show();
    }

    private void sectionLabel(LinearLayout box, String text) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextColor(theme.accent);
        label.setTextSize(14);
        label.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        label.setPadding(dp(2), dp(12), dp(2), dp(2));
        box.addView(label);
    }

    private Button settingsButton(LinearLayout box, String text) {
        Button b = new Button(this);
        b.setText(text);
        styleMainButton(b);
        b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        b.setPadding(dp(12), dp(7), dp(12), dp(7));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        blp.setMargins(0, dp(3), 0, dp(3));
        b.setLayoutParams(blp);
        box.addView(b);
        return b;
    }

    /** Ajuste entero con lista de opciones; se guarda como int en game_<rom>_<key>. */
    private void choiceSetting(LinearLayout box, String prefix, String key,
                               String label, String[] labels, int[] values,
                               int defaultValue,
                               java.util.function.IntConsumer onChange) {
        Button b = settingsButton(box, "");
        Runnable refreshLabel = () -> {
            int cur = prefs.getInt(prefix + key, defaultValue);
            int idx = 0;
            for (int i = 0; i < values.length; i++)
                if (values[i] == cur) { idx = i; break; }
            b.setText(label + ": " + labels[idx]);
        };
        refreshLabel.run();
        b.setOnClickListener(v -> {
            int cur = prefs.getInt(prefix + key, defaultValue);
            int checked = 0;
            for (int i = 0; i < values.length; i++)
                if (values[i] == cur) { checked = i; break; }
            new AlertDialog.Builder(this)
                    .setTitle(label)
                    .setSingleChoiceItems(labels, checked, (d, which) -> {
                        prefs.edit().putInt(prefix + key, values[which]).apply();
                        if (onChange != null) onChange.accept(values[which]);
                        refreshLabel.run();
                        d.dismiss();
                    })
                    .setNegativeButton("Cancelar", null)
                    .show();
        });
    }

    /** Ajuste sí/no; se guarda como boolean en game_<rom>_<key>. */
    private void boolSetting(LinearLayout box, String prefix, String key,
                             String label, boolean defaultValue) {
        Button b = settingsButton(box, "");
        Runnable refreshLabel = () -> b.setText(label + ": "
                + (prefs.getBoolean(prefix + key, defaultValue)
                        ? "Activado" : "Desactivado"));
        refreshLabel.run();
        b.setOnClickListener(v -> {
            boolean cur = prefs.getBoolean(prefix + key, defaultValue);
            prefs.edit().putBoolean(prefix + key, !cur).apply();
            refreshLabel.run();
        });
    }

    // ---------- Trucos Action Replay ----------
    // Pref game_<romName>_cheats: una línea por truco, «enabled|nombre|código»,
    // enabled = 1/0 y código normalizado como pares «XXXXXXXX XXXXXXXX».

    private List<String[]> parseCheats(File rom) {
        List<String[]> cheats = new ArrayList<>();
        String raw = prefs.getString(gamePrefixOf(rom) + "cheats", "");
        if (raw == null || raw.trim().isEmpty()) return cheats;
        for (String line : raw.split("\n")) {
            String[] parts = line.split("\\|", 3);
            if (parts.length == 3 && !parts[1].trim().isEmpty())
                cheats.add(new String[]{parts[0].trim(), parts[1].trim(),
                        parts[2].trim()});
        }
        return cheats;
    }

    private void saveCheats(File rom, List<String[]> cheats) {
        StringBuilder sb = new StringBuilder();
        for (String[] c : cheats) {
            if (sb.length() > 0) sb.append('\n');
            sb.append("1".equals(c[0]) ? "1" : "0").append('|')
                    .append(c[1]).append('|').append(c[2]);
        }
        prefs.edit().putString(gamePrefixOf(rom) + "cheats", sb.toString()).apply();
    }

    /**
     * Normaliza un código Action Replay a pares hex de 8 dígitos separados
     * por espacio, o devuelve null si no es válido (máx. 64 pares).
     */
    static String normalizeCheatCode(String input) {
        if (input == null) return null;
        String hex = input.replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
        if (hex.isEmpty() || hex.length() % 16 != 0
                || hex.length() > 64 * 16
                || !hex.matches("[0-9A-F]+")) return null;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < hex.length(); i += 8) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(hex, i, i + 8);
        }
        return sb.toString();
    }

    private void cheatsDialog(File rom) { cheatsDialog(rom, ""); }

    private void cheatsDialog(File rom, String filter) {
        List<String[]> cheats = parseCheats(rom);
        String wanted = normalize(filter == null ? "" : filter).trim();
        List<Integer> shown = new ArrayList<>();
        for (int i = 0; i < cheats.size(); i++) {
            String[] c = cheats.get(i);
            if (wanted.isEmpty()
                    || normalize(c[1] + " " + c[2]).contains(wanted))
                shown.add(i);
        }
        List<String> items = new ArrayList<>();
        items.add("🔎 Buscar truco" + (wanted.isEmpty() ? ""
                : " (filtro: «" + filter.trim() + "», tocar para cambiar)"));
        if (!cheats.isEmpty()) {
            items.add("☑ Activar todos (" + cheats.size() + ")");
            items.add("☐ Desactivar todos");
        }
        int header = items.size();
        for (int idx : shown) {
            String[] c = cheats.get(idx);
            items.add(("1".equals(c[0]) ? "☑ " : "☐ ") + c[1] + "\n" + c[2]);
        }
        items.add("➕ Agregar truco");
        if (!wanted.isEmpty() && shown.isEmpty())
            items.add(header, "Sin trucos que coincidan con «"
                    + filter.trim() + "»");
        new AlertDialog.Builder(this)
                .setTitle("🃏 Trucos · " + baseNameOf(rom).replace('_', ' ')
                        + (cheats.isEmpty() ? ""
                                : " (" + shown.size() + "/" + cheats.size() + ")"))
                .setItems(items.toArray(new String[0]), (d, which) -> {
                    if (which == 0) {
                        searchCheatDialog(rom, filter);
                    } else if (!cheats.isEmpty() && which == 1) {
                        for (String[] c : cheats) c[0] = "1";
                        saveCheats(rom, cheats);
                        toast(cheats.size() + " trucos activados");
                        cheatsDialog(rom, filter);
                    } else if (!cheats.isEmpty() && which == 2) {
                        for (String[] c : cheats) c[0] = "0";
                        saveCheats(rom, cheats);
                        toast("Trucos desactivados");
                        cheatsDialog(rom, filter);
                    } else if (which == items.size() - 1) {
                        editCheat(rom, -1);
                    } else {
                        int pos = which - header
                                - (!wanted.isEmpty() && shown.isEmpty() ? 1 : 0);
                        if (pos >= 0 && pos < shown.size())
                            cheatOptions(rom, shown.get(pos));
                        else
                            cheatsDialog(rom, filter);
                    }
                })
                .setNegativeButton("Cerrar", null)
                .show();
    }

    private void searchCheatDialog(File rom, String current) {
        LinearLayout box = dialogBox();
        EditText edit = labeledEdit(box, "Buscar por nombre o código",
                current == null ? "" : current, false, false);
        edit.setHint("Ej.: dinero, vida, 94000130");
        new AlertDialog.Builder(this)
                .setTitle("🔎 Buscar truco")
                .setView(dialogScroll(box))
                .setPositiveButton("Buscar", (d, w) ->
                        cheatsDialog(rom, edit.getText().toString()))
                .setNeutralButton("Ver todos", (d, w) -> cheatsDialog(rom, ""))
                .setNegativeButton("Cancelar", (d, w) -> cheatsDialog(rom, current))
                .show();
    }

    private void cheatOptions(File rom, int index) {
        List<String[]> cheats = parseCheats(rom);
        if (index < 0 || index >= cheats.size()) { cheatsDialog(rom); return; }
        String[] cheat = cheats.get(index);
        boolean enabled = "1".equals(cheat[0]);
        new AlertDialog.Builder(this)
                .setTitle(cheat[1])
                .setMessage(cheat[2])
                .setItems(new String[]{
                        enabled ? "☐ Desactivar" : "☑ Activar",
                        "✏ Editar", "🗑 Borrar"}, (d, which) -> {
                    if (which == 0) {
                        cheat[0] = enabled ? "0" : "1";
                        saveCheats(rom, cheats);
                        cheatsDialog(rom);
                    } else if (which == 1) {
                        editCheat(rom, index);
                    } else {
                        new AlertDialog.Builder(this)
                                .setTitle("Borrar truco")
                                .setMessage("¿Borrar «" + cheat[1] + "»?")
                                .setPositiveButton("Borrar", (dd, w) -> {
                                    cheats.remove(index);
                                    saveCheats(rom, cheats);
                                    cheatsDialog(rom);
                                })
                                .setNegativeButton("Cancelar",
                                        (dd, w) -> cheatsDialog(rom))
                                .show();
                    }
                })
                .setNegativeButton("Volver", (d, w) -> cheatsDialog(rom))
                .show();
    }

    private void editCheat(File rom, int index) {
        List<String[]> cheats = parseCheats(rom);
        String[] existing = index >= 0 && index < cheats.size()
                ? cheats.get(index) : null;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), dp(8));
        EditText nameInput = new EditText(this);
        nameInput.setHint("Nombre del truco (sin |)");
        nameInput.setSingleLine(true);
        if (existing != null) nameInput.setText(existing[1]);
        box.addView(nameInput);
        EditText codeInput = new EditText(this);
        codeInput.setHint("Código Action Replay, pares hex de 8 dígitos\n"
                + "Ej.: 94000130 FFFB0000");
        codeInput.setMinLines(3);
        codeInput.setGravity(Gravity.TOP);
        if (existing != null) codeInput.setText(existing[2]);
        box.addView(codeInput);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(existing == null ? "➕ Agregar truco" : "✏ Editar truco")
                .setView(box)
                .setPositiveButton("Guardar", null)
                .setNegativeButton("Cancelar", (d, w) -> cheatsDialog(rom))
                .create();
        dialog.show();
        // Validar sin cerrar el diálogo si el truco no es válido.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String name = nameInput.getText().toString().trim();
            if (name.isEmpty() || name.contains("|")
                    || name.contains("\n")) {
                toast("Pon un nombre sin «|»");
                return;
            }
            String code = normalizeCheatCode(codeInput.getText().toString());
            if (code == null) {
                toast("Código no válido: pares hexadecimales de 8 dígitos"
                        + " (máx. 64 pares), ej. 94000130 FFFB0000");
                return;
            }
            if (existing == null) {
                cheats.add(new String[]{"1", name, code});
            } else {
                existing[1] = name;
                existing[2] = code;
            }
            saveCheats(rom, cheats);
            dialog.dismiss();
            toast("Truco guardado");
            cheatsDialog(rom);
        });
    }

    // ---------- Sistema / DSi ----------
    // Archivos que aporta el usuario en files/system; la app no incluye ninguno.


    private EditText labeledEdit(LinearLayout box, String label, String value,
                                 boolean password, boolean multiline) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(theme.accent);
        t.setTextSize(13);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setPadding(dp(2), dp(10), dp(2), dp(2));
        box.addView(t);
        EditText e = new EditText(this);
        e.setText(value == null ? "" : value);
        e.setTextColor(Color.WHITE);
        e.setHintTextColor(theme.textFaint);
        e.setTextSize(15);
        e.setMinHeight(dp(multiline ? 150 : 52));
        e.setGravity(multiline ? Gravity.TOP | Gravity.START
                : Gravity.CENTER_VERTICAL | Gravity.START);
        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(theme.surface);
        bg.setCornerRadius(dp(10));
        bg.setStroke(dp(1), theme.accentArgb(120));
        e.setBackground(bg);
        if (password) e.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        else if (multiline) e.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        box.addView(e);
        return e;
    }

    private LinearLayout dialogBox() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), dp(8));
        return box;
    }

    private ScrollView dialogScroll(LinearLayout box) {
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        return scroll;
    }

    /** Notas/checklist y guía .txt offline por juego (prefs notes_<rom>). */
    private void notesDialog(File rom) {
        LinearLayout box = dialogBox();
        TextView help = new TextView(this);
        help.setText("Escribe notas o una checklist con líneas «[ ] tarea» / «[x] hecha». "
                + "Puedes importar una guía .txt (máx. 512 KB); queda offline en el teléfono.");
        help.setTextColor(theme.textMuted);
        help.setTextSize(13);
        help.setLineSpacing(0, 1.2f);
        box.addView(help);
        EditText notes = labeledEdit(box, "Notas / guía",
                prefs.getString("notes_" + rom.getName(), ""), false, true);
        new AlertDialog.Builder(this)
                .setTitle("📝 " + baseNameOf(rom).replace('_', ' '))
                .setView(dialogScroll(box))
                .setPositiveButton("Guardar", (d, w) -> {
                    prefs.edit().putString("notes_" + rom.getName(),
                            notes.getText().toString()).apply();
                    toast("Notas guardadas");
                })
                .setNeutralButton("Importar guía .txt", (d, w) -> {
                    prefs.edit().putString("notes_" + rom.getName(),
                            notes.getText().toString()).apply();
                    pickForRom(rom, REQ_GUIDE);
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private String webDavUrlFor(File rom, String baseUrl) throws Exception {
        String base = baseUrl.trim();
        if (!base.startsWith("https://"))
            throw new IOException("la URL WebDAV debe empezar por https:// "
                    + "(http sin cifrar no se usa con tu contraseña)");
        if (!base.endsWith("/")) base += "/";
        return base + java.net.URLEncoder.encode(
                baseNameOf(rom) + "-respaldo-orange-ds.zip", "UTF-8")
                .replace("+", "%20");
    }

    private java.net.HttpURLConnection webDavConnection(String url, String user,
            String pass, String method) throws Exception {
        java.net.HttpURLConnection c =
                (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(15000);
        c.setReadTimeout(60000);
        c.setRequestProperty("User-Agent", "OrangeDS/" + appVersionName());
        if (user != null && !user.isEmpty()) {
            String auth = android.util.Base64.encodeToString(
                    (user + ":" + (pass == null ? "" : pass))
                            .getBytes("UTF-8"), android.util.Base64.NO_WRAP);
            c.setRequestProperty("Authorization", "Basic " + auth);
        }
        return c;
    }


    /** Sube el respaldo ZIP del juego; lo usan el diálogo manual y la
     *  subida automática. Verifica tamaño antes y bytes enviados. */
    private void uploadWebDavBackup(File rom, String url, String user,
                                    String pass) throws Exception {
        if (backupEntries(rom).isEmpty())
            throw new IOException("todavía no hay .sav/estados que subir");
        File tmp = new File(getCacheDir(),
                "webdav-up-" + System.nanoTime() + ".zip");
        try {
            try (OutputStream os = new FileOutputStream(tmp)) {
                writeBackupZip(rom, os);
            }
            long expected = tmp.length();
            if (expected <= 0)
                throw new IOException("respaldo vacío, no se subió");
            java.net.HttpURLConnection c = webDavConnection(
                    webDavUrlFor(rom, url), user, pass, "PUT");
            c.setDoOutput(true);
            c.setFixedLengthStreamingMode(expected);
            c.setRequestProperty("Content-Type", "application/zip");
            try {
                long written;
                try (InputStream in = new FileInputStream(tmp);
                     OutputStream os = c.getOutputStream()) {
                    written = copyStream(in, os);
                }
                if (written != expected)
                    throw new IOException("subida incompleta");
                int code = c.getResponseCode();
                if (code < 200 || code >= 300)
                    throw new IOException("WebDAV respondió HTTP " + code);
            } finally {
                c.disconnect();
            }
        } finally {
            tmp.delete();
        }
    }

    /** Sube/baja el respaldo ZIP del juego por WebDAV (Nextcloud, etc.). */
    private void webDavDialog(File rom) {
        LinearLayout box = dialogBox();
        TextView help = new TextView(this);
        help.setText("Sincroniza el respaldo ZIP (.sav + estados + portada) con tu servidor "
                + "WebDAV. Al bajar, antes se guarda un respaldo local fechado. "
                + "La contraseña queda en ajustes privados de la app: usa HTTPS.");
        help.setTextColor(theme.textMuted);
        help.setTextSize(13);
        help.setLineSpacing(0, 1.2f);
        box.addView(help);
        EditText url = labeledEdit(box, "URL de carpeta WebDAV",
                prefs.getString("webdav_url", ""), false, false);
        url.setHint("https://tu-servidor/remote.php/dav/files/usuario/OrangeDS/");
        EditText user = labeledEdit(box, "Usuario",
                prefs.getString("webdav_user", ""), false, false);
        EditText pass = labeledEdit(box, "Contraseña / clave de app",
                prefs.getString("webdav_pass", ""), true, false);
        java.util.function.Supplier<String[]> save = () -> {
            String[] v = {url.getText().toString().trim(),
                    user.getText().toString().trim(), pass.getText().toString()};
            prefs.edit().putString("webdav_url", v[0])
                    .putString("webdav_user", v[1])
                    .putString("webdav_pass", v[2]).apply();
            return v;
        };
        new AlertDialog.Builder(this)
                .setTitle("☁ WebDAV · " + baseNameOf(rom).replace('_', ' '))
                .setView(dialogScroll(box))
                .setPositiveButton("⬆ Subir respaldo", (d, w) -> {
                    String[] v = save.get();
                    runBusy("webdav-up", () -> {
                        uploadWebDavBackup(rom, v[0], v[1], v[2]);
                        return "Respaldo subido a WebDAV";
                    }, "No se pudo subir a WebDAV: ", "", null);
                })
                .setNeutralButton("⬇ Bajar respaldo", (d, w) -> {
                    String[] v = save.get();
                    runBusy("webdav-down", () -> {
                        java.net.HttpURLConnection c = webDavConnection(
                                webDavUrlFor(rom, v[0]), v[1], v[2], "GET");
                        try {
                            int code = c.getResponseCode();
                            if (code < 200 || code >= 300)
                                throw new IOException("WebDAV respondió HTTP " + code);
                            try (InputStream in = c.getInputStream()) {
                                return importBackupZipStream(in, rom)
                                        + " · desde WebDAV";
                            }
                        } finally {
                            c.disconnect();
                        }
                    }, "No se pudo bajar de WebDAV: ", "", null);
                })
                .setNegativeButton("Guardar datos", (d, w) -> {
                    save.get(); toast("Datos WebDAV guardados");
                })
                .show();
    }

    /**
     * RetroAchievements: perfil y logros recientes por API oficial.
     * Honesto: sin rcheevos no hay desbloqueo oficial; en juego (v2.11,
     * Ajustes del juego) los logros se evalúan y desbloquean solo local.
     */
    private void retroAchievementsDialog(File rom) {
        LinearLayout box = dialogBox();
        TextView help = new TextView(this);
        help.setText("Consulta tu perfil y logros recientes con tu usuario y clave API de "
                + "retroachievements.org. En el juego, Ajustes → RetroAchievements "
                + "en juego descarga la lista oficial y la evalúa en vivo, pero el "
                + "desbloqueo es solo local: sin rcheevos no cuenta oficial.");
        help.setTextColor(theme.textMuted);
        help.setTextSize(13);
        help.setLineSpacing(0, 1.2f);
        box.addView(help);
        EditText user = labeledEdit(box, "Usuario RetroAchievements",
                prefs.getString("ra_user", ""), false, false);
        EditText key = labeledEdit(box, "Clave API",
                prefs.getString("ra_key", ""), true, false);
        final boolean[] hardcore = {prefs.getBoolean("ra_hardcore", false)};
        Button hardcoreBtn = settingsButton(box, "");
        Runnable refreshHardcore = () -> hardcoreBtn.setText(
                "Preferencia hardcore: " + (hardcore[0] ? "Sí" : "No"));
        refreshHardcore.run();
        hardcoreBtn.setOnClickListener(v -> {
            hardcore[0] = !hardcore[0]; refreshHardcore.run();
        });
        new AlertDialog.Builder(this)
                .setTitle("🏆 RetroAchievements")
                .setView(dialogScroll(box))
                .setPositiveButton("Ver perfil", (d, w) -> {
                    String u = user.getText().toString().trim();
                    String k = key.getText().toString().trim();
                    prefs.edit().putString("ra_user", u).putString("ra_key", k)
                            .putBoolean("ra_hardcore", hardcore[0]).apply();
                    if (u.isEmpty() || k.isEmpty()) {
                        toast("Pon usuario y clave API de RetroAchievements");
                        return;
                    }
                    runBusy("ra-profile", () -> {
                        String api = "https://retroachievements.org/API/"
                                + "API_GetUserSummary.php?z="
                                + java.net.URLEncoder.encode(u, "UTF-8")
                                + "&y=" + java.net.URLEncoder.encode(k, "UTF-8")
                                + "&u=" + java.net.URLEncoder.encode(u, "UTF-8")
                                + "&g=5&a=5";
                        java.net.HttpURLConnection c = webDavConnection(api, "", "", "GET");
                        int code = c.getResponseCode();
                        if (code < 200 || code >= 300)
                            throw new IOException("RetroAchievements HTTP " + code);
                        String body;
                        try (InputStream in = c.getInputStream()) {
                            java.io.ByteArrayOutputStream bos =
                                    new java.io.ByteArrayOutputStream();
                            byte[] buf = new byte[8192]; int n;
                            while ((n = in.read(buf)) >= 0) {
                                if (n == 0) continue;
                                if (bos.size() + n > 2 * 1024 * 1024)
                                    throw new IOException("respuesta RA demasiado grande");
                                bos.write(buf, 0, n);
                            }
                            body = new String(bos.toByteArray(), "UTF-8");
                        }
                        org.json.JSONObject o = new org.json.JSONObject(body);
                        StringBuilder msg = new StringBuilder();
                        msg.append(o.optString("User", u))
                           .append(" · ").append(o.optInt("TotalPoints", 0))
                           .append(" puntos");
                        if (o.has("Rank") && !o.isNull("Rank"))
                            msg.append(" · rango ").append(o.optInt("Rank", 0));
                        org.json.JSONArray recent = o.optJSONArray("RecentAchievements");
                        if (recent != null && recent.length() > 0) {
                            msg.append("\nRecientes:");
                            for (int i = 0; i < Math.min(5, recent.length()); i++) {
                                org.json.JSONObject a = recent.optJSONObject(i);
                                if (a != null) msg.append("\n• ")
                                        .append(a.optString("Title", "Logro"));
                            }
                        }
                        return msg.toString();
                    }, "No se pudo consultar RetroAchievements: ", "", null);
                })
                .setNegativeButton("Guardar", (d, w) -> {
                    prefs.edit().putString("ra_user", user.getText().toString().trim())
                            .putString("ra_key", key.getText().toString().trim())
                            .putBoolean("ra_hardcore", hardcore[0]).apply();
                    toast("Datos RetroAchievements guardados");
                })
                .show();
    }

    private byte[] parseHexBytes(String text) throws Exception {
        String clean = text.replaceAll("[^0-9A-Fa-f]", "");
        if (clean.isEmpty() || (clean.length() & 1) != 0 || clean.length() > 128)
            throw new IOException("hex no válido (pares de dígitos, máx. 64 bytes)");
        byte[] out = new byte[clean.length() / 2];
        for (int i = 0; i < out.length; i++)
            out[i] = (byte) Integer.parseInt(clean.substring(i * 2, i * 2 + 2), 16);
        return out;
    }

    /** Editor hex de .sav con respaldo fechado antes de escribir. */
    private void saveEditorDialog(File rom) {
        File sav = savFileOf(rom);
        if (!sav.exists() || sav.length() == 0) {
            toast("Este juego todavía no tiene partida .sav");
            return;
        }
        LinearLayout box = dialogBox();
        TextView dump = new TextView(this);
        dump.setTextColor(theme.textMuted);
        dump.setTextSize(12);
        dump.setTypeface(android.graphics.Typeface.MONOSPACE);
        try (RandomAccessFile raf = new RandomAccessFile(sav, "r")) {
            int len = (int) Math.min(512, raf.length());
            byte[] head = new byte[len];
            raf.readFully(head);
            StringBuilder sb = new StringBuilder();
            sb.append(sav.getName()).append(" · ").append(formatSize(sav.length()))
              .append("\nPrimeros ").append(len).append(" bytes:\n");
            for (int i = 0; i < len; i += 16) {
                sb.append(String.format(Locale.US, "%06X  ", i));
                for (int j = i; j < Math.min(i + 16, len); j++)
                    sb.append(String.format(Locale.US, "%02X ", head[j]));
                sb.append('\n');
            }
            dump.setText(sb.toString());
        } catch (Exception e) {
            dump.setText("No se pudo leer la .sav");
        }
        box.addView(dump);
        EditText offset = labeledEdit(box, "Desplazamiento (hex, ej. 1A4 o 0x1A4)",
                "0", false, false);
        EditText bytes = labeledEdit(box, "Bytes hex a escribir (ej. FF 00 7F)",
                "", false, false);
        EditText search = labeledEdit(box, "Buscar patrón hex",
                "", false, false);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("🛠 Editor .sav · " + baseNameOf(rom).replace('_', ' '))
                .setView(dialogScroll(box))
                .setPositiveButton("Escribir con respaldo", null)
                .setNeutralButton("Buscar", null)
                .setNegativeButton("Cancelar", null)
                .create();
        dialog.setOnShowListener(d -> {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                new Thread(() -> {
                    String msg;
                    try {
                        byte[] pattern = parseHexBytes(search.getText().toString());
                        byte[] data = new byte[(int) Math.min(sav.length(), MAX_SAV_BYTES)];
                        try (RandomAccessFile raf = new RandomAccessFile(sav, "r")) {
                            raf.readFully(data);
                        }
                        List<String> hits = new ArrayList<>();
                        for (int i = 0; i + pattern.length <= data.length
                                && hits.size() < 10; i++) {
                            boolean ok = true;
                            for (int j = 0; j < pattern.length; j++)
                                if (data[i + j] != pattern[j]) { ok = false; break; }
                            if (ok) hits.add(String.format(Locale.US, "0x%X", i));
                        }
                        msg = hits.isEmpty() ? "Patrón no encontrado"
                                : "Encontrado en: " + String.join(", ", hits);
                        if (!hits.isEmpty()) runOnUiThread(() ->
                                offset.setText(hits.get(0)));
                    } catch (Exception e) {
                        msg = "Búsqueda no válida: " + e.getMessage();
                    }
                    final String m = msg;
                    runOnUiThread(() -> toast(m));
                }, "sav-search").start();
            });
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                new Thread(() -> {
                    String msg;
                    try {
                        String offText = offset.getText().toString().trim()
                                .replaceFirst("(?i)^0x", "");
                        long off = Long.parseLong(offText, 16);
                        byte[] data = parseHexBytes(bytes.getText().toString());
                        if (off < 0 || off + data.length > sav.length())
                            throw new IOException("fuera de la .sav ("
                                    + formatSize(sav.length()) + ")");
                        File backup = new File(savesDir, baseNameOf(rom)
                                + ".sav.bak-editor-" + timestamp());
                        copyFileAtomic(sav, backup, MAX_SAV_BYTES);
                        try (RandomAccessFile raf = new RandomAccessFile(sav, "rw")) {
                            raf.seek(off);
                            raf.write(data);
                            raf.getFD().sync();
                        }
                        msg = "Escrito en 0x" + Long.toHexString(off).toUpperCase(Locale.US)
                                + " · respaldo: " + backup.getName();
                        runOnUiThread(dialog::dismiss);
                    } catch (Exception e) {
                        msg = "No se escribió: " + e.getMessage();
                    }
                    final String m = msg;
                    runOnUiThread(() -> toast(m));
                }, "sav-editor").start();
            });
        });
        dialog.show();
    }

    private void systemDialog() {
        if (!gate("system", 700)) return;
        systemDialogInner();
    }

    private void systemDialogInner() {
        String[] items = new String[SYSTEM_FILES.length];
        for (int i = 0; i < SYSTEM_FILES.length; i++) {
            File f = new File(systemDir, SYSTEM_FILES[i]);
            items[i] = f.exists()
                    ? "✓ " + SYSTEM_FILES[i] + " · " + formatSize(f.length())
                    : "○ " + SYSTEM_FILES[i] + " · no presente";
        }
        new AlertDialog.Builder(this)
                .setTitle("🧩 Sistema / DSi")
                .setItems(items, (d, which) -> systemFileOptions(SYSTEM_FILES[which]))
                .setNeutralButton("Importar archivos…", (d, w) -> pickSystemFiles())
                .setPositiveButton("Cerrar", null)
                .show();
    }

    private void systemFileOptions(String name) {
        File f = new File(systemDir, name);
        if (!f.exists()) {
            new AlertDialog.Builder(this)
                    .setTitle(name)
                    .setMessage("No está importado. Elige tu archivo «" + name
                            + "» (el nombre debe coincidir exactamente).")
                    .setPositiveButton("Importar…", (d, w) -> pickSystemFiles())
                    .setNegativeButton("Cancelar", (d, w) -> systemDialogInner())
                    .show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(name)
                .setMessage("Presente · " + formatSize(f.length()))
                .setItems(new String[]{"⬇ Reemplazar importando otro…",
                        "🗑 Borrar este archivo"}, (d, which) -> {
                    if (which == 0) {
                        pickSystemFiles();
                    } else {
                        new AlertDialog.Builder(this)
                                .setTitle("Borrar " + name)
                                .setMessage("¿Borrar «" + name
                                        + "» de los archivos de sistema?")
                                .setPositiveButton("Borrar", (dd, w) -> {
                                    toast(f.delete() ? name + " borrado"
                                            : "No se pudo borrar " + name);
                                    systemDialogInner();
                                })
                                .setNegativeButton("Cancelar",
                                        (dd, w) -> systemDialogInner())
                                .show();
                    }
                })
                .setNegativeButton("Volver", (d, w) -> systemDialogInner())
                .show();
    }

    private void pickSystemFiles() {
        if (importing) { toast("Ya hay una importación en curso…"); return; }
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(i, REQ_SYSTEM_FILES);
    }

    /** Nombre canónico de sistema si coincide exactamente, o null. */
    private String systemFileNameOf(String displayName) {
        String base = baseName(displayName == null ? "" : displayName);
        for (String name : SYSTEM_FILES)
            if (name.equalsIgnoreCase(base)) return name;
        return null;
    }

    private long systemFileCap(String name) {
        if (name.equals("dsi_sd_card.bin")) return 2L * 1024 * 1024 * 1024;
        if (name.equals("dsi_nand.bin")) return 512L * 1024 * 1024;
        return 16L * 1024 * 1024;
    }

    private void gameInfo(File rom) {
        String base = baseNameOf(rom);
        File sav = savFileOf(rom);
        String code = "";
        try {
            byte[] head = RomLoader.readSlice(this, rom, 0, 16);
            if (head != null) {
                String title = new String(head, 0, 12, "US-ASCII").trim();
                String gc = new String(head, 12, 4, "US-ASCII").trim();
                code = "\nTítulo interno: " + title + "\nCódigo de juego: " + gc;
            }
        } catch (Exception ignored) {}
        long played = prefs.getLong("played_" + rom.getName(), 0);
        long playtime = playtimeOf(rom.getName());
        List<String[]> cheats = parseCheats(rom);
        int cheatsOn = 0;
        for (String[] c : cheats) if ("1".equals(c[0])) cheatsOn++;
        File gba = new File(gbaDir, base + ".gba");
        String gbaName = prefs.getString(gamePrefixOf(rom) + "gba_name", null);
        new AlertDialog.Builder(this)
                .setTitle(base.replace('_', ' '))
                .setMessage("Archivo: " + rom.getName()
                        + "\nTamaño: " + formatSize(RomRef.displaySize(rom))
                        + (RomRef.isRef(rom)
                            ? "\nOrigen: tu archivo original, sin duplicar"
                            : "\nOrigen: copia interna antigua · ☰ → Liberar espacio")
                        + code
                        + "\nEtiquetas: " + (tagsOf(rom).isEmpty() ? "ninguna"
                            : String.join(", ", tagsOf(rom)))
                        + "\nTiempo jugado: " + formatPlaytime(playtime)
                        + "\nÚltimo jugado: " + (played > 0
                            ? formatLastPlayed(played) : "todavía no")
                        + "\nPartida guardada: " + (sav.exists()
                            ? formatSize(sav.length()) : "todavía no")
                        + "\nEstados guardados: " + stateCountOf(rom) + " de 10"
                        + "\nTrucos: " + cheatsOn + " activos de " + cheats.size()
                        + "\nSlot GBA: " + (gba.exists()
                            ? (gbaName != null ? gbaName : gba.getName())
                                    + " (" + formatSize(gba.length()) + ")"
                            : "vacío"))
                .setPositiveButton("Cerrar", null)
                .show();
    }

    static String formatSize(long bytes) {
        if (bytes >= 1024L * 1024L)
            return String.format(Locale.US, "%.1f MB", bytes / 1048576.0);
        if (bytes >= 1024L) return Math.max(1, bytes / 1024) + " KB";
        return bytes + " B";
    }

    private void setImporting(boolean busy) {
        importing = busy;
        if (addButton != null) {
            addButton.setEnabled(!busy);
            addButton.setText(busy ? "⏳" : "+ ROM");
        }
        if (scanButton != null) {
            scanButton.setEnabled(!busy);
            scanButton.setText(busy ? "⏳  Escaneando…" : "🔎  Escanear carpeta");
            styleChip(scanButton, false);
        }
    }

    /** Portada: imagen elegida > captura del juego > icono interno de la ROM. */
    private String coverKey(File rom) {
        File custom = new File(coversDir, baseNameOf(rom) + ".png");
        return rom.getName() + "|" + rom.length() + "|" + rom.lastModified()
                + "|" + (custom.exists()
                        ? custom.length() + ":" + custom.lastModified() : "-");
    }

    private Bitmap loadCover(File rom) {
        File custom = new File(coversDir, baseNameOf(rom) + ".png");
        String key = coverKey(rom);
        Bitmap cached = coverCache.get(key);
        if (cached != null) return cached;
        Bitmap b = null;
        if (custom.exists()) b = decodeBounded(custom.getAbsolutePath(), 512);
        if (b == null) b = ndsIcon(rom);
        if (b != null) coverCache.put(key, b);
        return b;
    }

    // Decodifica acotando el tamaño: una foto de varios megapíxeles como
    // portada ya no puede agotar la memoria ni congelar la biblioteca.
    private Bitmap decodeBounded(String path, int maxPx) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
            int sample = 1;
            while (bounds.outWidth / (sample * 2) >= maxPx
                    || bounds.outHeight / (sample * 2) >= maxPx) sample *= 2;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            return BitmapFactory.decodeFile(path, opts);
        } catch (Exception e) {
            return null;
        }
    }

    /** Lee el icono 32x32 del banner de la ROM DS y lo escala como portada. */
    private Bitmap ndsIcon(File rom) {
        try {
            byte[] off = RomLoader.readSlice(this, rom, 0x68, 4);
            if (off == null) return null;
            long banner = (off[0] & 0xFFL) | ((off[1] & 0xFFL) << 8)
                    | ((off[2] & 0xFFL) << 16) | ((off[3] & 0xFFL) << 24);
            if (banner <= 0) return null;
            byte[] region = RomLoader.readSlice(this, rom, banner + 0x20, 0x220);
            if (region == null) return null;
            byte[] icon = Arrays.copyOfRange(region, 0, 512);
            int[] palette = new int[16];
            for (int i = 0; i < 16; i++) {
                int c = (region[0x200 + i * 2] & 0xFF)
                        | ((region[0x200 + i * 2 + 1] & 0xFF) << 8); // BGR555
                int r = (c & 0x1F) * 255 / 31;
                int g = ((c >> 5) & 0x1F) * 255 / 31;
                int b = ((c >> 10) & 0x1F) * 255 / 31;
                palette[i] = Color.rgb(r, g, b);
            }
            Bitmap small = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888);
            for (int tileY = 0; tileY < 4; tileY++)
                for (int tileX = 0; tileX < 4; tileX++)
                    for (int y = 0; y < 8; y++)
                        for (int x = 0; x < 8; x += 2) {
                            int idx = ((tileY * 4 + tileX) * 32) + y * 4 + x / 2;
                            int v = icon[idx] & 0xFF;
                            int lo = v & 0x0F, hi = (v >> 4) & 0x0F;
                            small.setPixel(tileX * 8 + x, tileY * 8 + y,
                                    lo == 0 ? Color.TRANSPARENT : palette[lo]);
                            small.setPixel(tileX * 8 + x + 1, tileY * 8 + y,
                                    hi == 0 ? Color.TRANSPARENT : palette[hi]);
                        }
            Bitmap big = Bitmap.createBitmap(256, 192, Bitmap.Config.ARGB_8888);
            android.graphics.Canvas cv = new android.graphics.Canvas(big);
            cv.drawColor(theme.surface);
            android.graphics.Paint paint = new android.graphics.Paint();
            paint.setFilterBitmap(false);
            cv.drawBitmap(small, null, new android.graphics.Rect(32, 0, 224, 192), paint);
            return big;
        } catch (Exception e) {
            return null;
        }
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null) {
            if (req == REQ_COVER) pendingCoverRom = null;
            if (req >= REQ_EXPORT_SAV && req <= REQ_GUIDE) pendingRomName = null;
            return;
        }
        if (req == REQ_SCAN_TREE) {
            Uri treeUri = data.getData();
            if (treeUri == null) return;
            try {
                getContentResolver().takePersistableUriPermission(treeUri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {}
            prefs.edit().putString("scan_tree_uri", treeUri.toString()).apply();
            toast("Escaneando carpeta en busca de ROMs DS/DSi…");
            runBusy("scan-folder", () -> scanFolderTree(treeUri),
                    "No se pudo escanear la carpeta: ", "", null);
            return;
        }
        if (req == REQ_SYSTEM_FILES) {
            List<Uri> uris = new ArrayList<>();
            if (data.getClipData() != null) {
                for (int i = 0; i < data.getClipData().getItemCount(); i++)
                    uris.add(data.getClipData().getItemAt(i).getUri());
            } else if (data.getData() != null) {
                uris.add(data.getData());
            }
            if (uris.isEmpty()) return;
            runBusy("import-system", () -> importSystemFiles(uris),
                    "No se pudo importar: ", "", this::systemDialogInner);
            return;
        }
        Uri uri = data.getData();
        if (uri == null) return;
        switch (req) {
            case REQ_COVER: {
                if (pendingCoverRom == null) return;
                final String romName = pendingCoverRom;
                pendingCoverRom = null;
                runBusy("cover", () -> {
                    Bitmap bmp = decodeBoundedUri(uri, 512);
                    if (bmp == null) throw new IOException("imagen no válida");
                    if (bmp.getWidth() > 512 || bmp.getHeight() > 512) {
                        float k = 512f / Math.max(bmp.getWidth(), bmp.getHeight());
                        Bitmap scaled = Bitmap.createScaledBitmap(bmp,
                                Math.max(1, Math.round(bmp.getWidth() * k)),
                                Math.max(1, Math.round(bmp.getHeight() * k)), true);
                        if (scaled != bmp) { bmp.recycle(); bmp = scaled; }
                    }
                    File out = new File(coversDir, baseNameOf(new File(romName)) + ".png");
                    File tmp = new File(out.getAbsolutePath()
                            + ".tmp-" + System.nanoTime());
                    boolean ok;
                    try (FileOutputStream os = new FileOutputStream(tmp)) {
                        ok = bmp.compress(Bitmap.CompressFormat.PNG, 100, os);
                        os.getFD().sync();
                    }
                    bmp.recycle();
                    if (!ok || tmp.length() <= 0 || !tmp.renameTo(out)
                            || out.length() <= 0) {
                        tmp.delete();
                        throw new IOException("no se pudo guardar la portada");
                    }
                    coverCache.evictAll();
                    return "Portada cambiada";
                }, "No se pudo poner la portada: ", "", null);
                break;
            }
            case REQ_IMPORT_ROM: {
                String name = displayName(uri, "juego.nds");
                String lower = name.toLowerCase(Locale.ROOT);
                if (!isRomName(name) && !lower.endsWith(".zip")
                        && !lower.endsWith(".rar") && !lower.endsWith(".7z")) {
                    toast("Ese archivo no es .nds/.dsi/.ids, .zip, .rar ni .7z");
                    return;
                }
                try {
                    getContentResolver().takePersistableUriPermission(uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } catch (Exception ignored) {}
                toast("Agregando sin duplicar: " + name + "…");
                runBusy("import-rom", () -> {
                    List<String> added = importRom(uri, name, querySize(uri));
                    pendingRevealNames = new ArrayList<>(added);
                    String msg = lastImportConverted > 0
                            ? "🧹 " + lastImportConverted
                                + " copia(s) interna(s) convertidas a referencia"
                                + " · liberados " + formatSize(lastImportFreed)
                            : lastImportNew == 0
                                ? "Ya estaba en tu biblioteca, sin duplicar: "
                                    + String.join(", ", added)
                                : added.size() == 1
                                    ? "ROM agregada sin duplicar: " + added.get(0)
                                    : "ROMs agregadas sin duplicar (" + added.size()
                                        + "): " + String.join(", ", added);
                    return msg;
                }, "No se pudo importar: ", name, null);
                break;
            }
            case REQ_EXPORT_SAV: {
                File rom = takePendingRom();
                if (rom == null) return;
                runBusy("export-sav", () -> {
                    File sav = savFileOf(rom);
                    if (!sav.exists()) throw new IOException("ya no hay .sav");
                    long expected = sav.length();
                    long written;
                    try (InputStream in = new FileInputStream(sav);
                         OutputStream out = openOutput(uri)) {
                        written = copyStream(in, out);
                    }
                    if (written != expected)
                        throw new IOException("exportación incompleta");
                    return "Partida .sav exportada";
                }, "No se pudo exportar la .sav: ", "", null);
                break;
            }
            case REQ_IMPORT_SAV: {
                File rom = takePendingRom();
                if (rom == null) return;
                String name = displayName(uri, "");
                if (!name.toLowerCase(Locale.ROOT).endsWith(".sav")) {
                    toast("Elige un archivo .sav");
                    return;
                }
                runBusy("import-sav", () -> importSav(uri, rom),
                        "No se pudo importar la .sav: ", name, null);
                break;
            }
            case REQ_EXPORT_BACKUP: {
                File rom = takePendingRom();
                if (rom == null) return;
                runBusy("export-backup", () -> {
                    try (OutputStream out = openOutput(uri)) {
                        writeBackupZip(rom, out);
                    }
                    return "Respaldo ZIP exportado";
                }, "No se pudo exportar el respaldo: ", "", null);
                break;
            }
            case REQ_IMPORT_BACKUP: {
                File rom = takePendingRom();
                if (rom == null) return;
                String name = displayName(uri, "");
                if (!name.toLowerCase(Locale.ROOT).endsWith(".zip")) {
                    toast("Elige el respaldo .zip de este juego");
                    return;
                }
                runBusy("import-backup", () -> importBackupZip(uri, rom),
                        "No se pudo importar el respaldo: ", name, null);
                break;
            }
            case REQ_GBA_SLOT: {
                File rom = takePendingRom();
                if (rom == null) return;
                String name = displayName(uri, "");
                String lower = name.toLowerCase(Locale.ROOT);
                if (!lower.endsWith(".gba") && !lower.endsWith(".zip")
                        && !lower.endsWith(".rar") && !lower.endsWith(".7z")) {
                    toast("Elige un .gba, o un .zip/.rar/.7z que lo contenga");
                    return;
                }
                toast("Preparando slot GBA…");
                runBusy("import-gba", () -> {
                    String entryName = extractGba(uri, name,
                            new File(gbaDir, baseNameOf(rom) + ".gba"));
                    prefs.edit()
                            .putString(gamePrefixOf(rom) + "gba_path",
                                    new File(gbaDir, baseNameOf(rom) + ".gba")
                                            .getAbsolutePath())
                            .putString(gamePrefixOf(rom) + "gba_name", entryName)
                            .apply();
                    return "Slot GBA listo: " + entryName;
                }, "No se pudo preparar el slot GBA: ", name, null);
                break;
            }
            case REQ_GUIDE: {
                File rom = takePendingRom();
                if (rom == null) return;
                runBusy("import-guide", () -> {
                    String text;
                    try (InputStream in = getContentResolver().openInputStream(uri)) {
                        if (in == null) throw new IOException("no se pudo abrir la guía");
                        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                        byte[] buf = new byte[8192]; int n; long total = 0;
                        while ((n = in.read(buf)) >= 0) {
                            if (n == 0) continue;
                            total += n;
                            if (total > 512 * 1024) throw new IOException("guía mayor de 512 KB");
                            bos.write(buf, 0, n);
                        }
                        text = new String(bos.toByteArray(), "UTF-8");
                    }
                    String old = prefs.getString("notes_" + rom.getName(), "");
                    prefs.edit().putString("notes_" + rom.getName(),
                            (old == null || old.isEmpty() ? text : old + "\n\n" + text)).apply();
                    return "Guía importada a notas de " + baseNameOf(rom);
                }, "No se pudo importar la guía: ", "", null);
                break;
            }
            default:
                break;
        }
    }

    private File takePendingRom() {
        String name = pendingRomName;
        pendingRomName = null;
        if (name == null) return null;
        File rom = new File(romsDir, name);
        if (!rom.exists()) {
            toast("Ese juego ya no está en la biblioteca");
            return null;
        }
        return rom;
    }

    private String displayName(Uri uri, String fallback) {
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0 && c.getString(idx) != null) return c.getString(idx);
            }
        } catch (Exception ignored) {}
        return fallback;
    }

    private OutputStream openOutput(Uri uri) throws IOException {
        OutputStream out = getContentResolver().openOutputStream(uri, "wt");
        if (out == null) throw new IOException("no se pudo abrir el destino");
        return out;
    }

    /** Trabajo SAF en segundo plano, uno solo a la vez, con refresco al final. */
    private void runBusy(String threadName,
                         java.util.concurrent.Callable<String> task,
                         String errorPrefix, String errorFile, Runnable afterUi) {
        if (importing) { toast("Ya hay una importación en curso…"); return; }
        pendingRevealNames = null;
        setImporting(true);
        new Thread(() -> {
            String msg;
            boolean ok = true;
            try {
                msg = task.call();
            } catch (Throwable e) {
                // Ni un Error (p. ej. una librería ausente) debe dejar la
                // biblioteca bloqueada en «Importando…».
                ok = false;
                msg = errorPrefix + (e instanceof Exception
                        ? friendlyError((Exception) e, errorFile)
                        : e.getClass().getSimpleName());
            }
            final String m = msg;
            final boolean success = ok;
            runOnUiThread(() -> {
                setImporting(false);
                java.util.List<String> reveal = pendingRevealNames;
                pendingRevealNames = null;
                if (!uiAlive()) return;
                if (success && reveal != null && !reveal.isEmpty()) {
                    revealImportedRoms(reveal, m);
                } else {
                    toast(m);
                    refresh();
                }
                if (afterUi != null && !destroyed && !isFinishing()) afterUi.run();
            });
        }, threadName).start();
    }

    /**
     * Tras importar/escanear, la ROM nueva se ve sí o sí: filtro Todos,
     * búsqueda y etiqueta limpias, aviso con el nombre, tarjeta resaltada
     * y puesta arriba de la biblioteca.
     */
    private void revealImportedRoms(java.util.List<String> names, String msg) {
        highlightedRoms.clear();
        highlightedRoms.addAll(names);
        highlightUntil = System.currentTimeMillis() + 90_000;
        if (pendingSearch != null) searchHandler.removeCallbacks(pendingSearch);
        query = "";
        if (searchEdit != null && searchEdit.getText().length() > 0)
            searchEdit.setText("");
        if (pendingSearch != null) searchHandler.removeCallbacks(pendingSearch);
        setLibraryFilter("all", "");
        setDrawerOpen(false, false);
        if (importNotice != null) {
            StringBuilder shown = new StringBuilder();
            int show = Math.min(3, names.size());
            for (int i = 0; i < show; i++) {
                if (i > 0) shown.append(", ");
                shown.append(baseNameOf(new File(names.get(i))).replace('_', ' '));
            }
            if (names.size() > show)
                shown.append(" y ").append(names.size() - show).append(" más");
            importNotice.setText("✓ En tu biblioteca (Todos): " + shown
                    + "  ·  tocar para ocultar");
            importNotice.setVisibility(View.VISIBLE);
        }
        toast(msg);
        refresh();
        scrollLibraryToTop();
    }

    private long copyStream(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[131072];
        long total = 0;
        int zeroReads = 0;
        int n;
        while ((n = in.read(buf)) >= 0) {
            if (n == 0) {
                if (++zeroReads > 1000)
                    throw new IOException("lectura detenida");
                continue;
            }
            zeroReads = 0;
            out.write(buf, 0, n);
            total += n;
        }
        out.flush();
        return total;
    }

    private Bitmap decodeBoundedUri(Uri uri, int maxPx) throws Exception {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            BitmapFactory.decodeStream(in, null, bounds);
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        int sample = 1;
        while (bounds.outWidth / (sample * 2) >= maxPx
                || bounds.outHeight / (sample * 2) >= maxPx) sample *= 2;
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            return BitmapFactory.decodeStream(in, null, opts);
        }
    }

    private String friendlyError(Exception e, String fileName) {
        String s = String.valueOf(e.getMessage());
        String lower = s.toLowerCase(Locale.ROOT);
        String type = e.getClass().getSimpleName().toLowerCase(Locale.ROOT);
        if (s.contains("contraseña") || lower.contains("password")
                || lower.contains("encrypted") || type.contains("password")) {
            return "el archivo tiene contraseña; descomprímelo antes o quítale la clave";
        }
        if (s.contains("commons-io")) return s;
        if (s.contains("sin ROM") || s.contains("sin respaldo")
                || s.contains("sin archivos") || s.contains("vacío o dañado")
                || s.contains("sigue intacta")
                || s.contains("respaldo previo")) return s;
        String name = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);
        if (name.endsWith(".rar")) {
            return "RAR no legible (" + e.getClass().getSimpleName()
                    + "); prueba con la ROM suelta o en .zip/.7z";
        }
        if (name.endsWith(".7z")) {
            return "7z no legible (" + e.getClass().getSimpleName()
                    + "); prueba con la ROM suelta o en .zip";
        }
        return s.equals("null") ? e.getClass().getSimpleName() : s;
    }


    /** ¿Quedan copias internas antiguas por convertir a referencia? */
    private boolean hasInternalCopies() {
        File[] files = romsDir == null ? null
                : romsDir.listFiles((d, n) -> isRomName(n));
        if (files == null) return false;
        for (File f : files) if (!RomRef.isRef(f)) return true;
        return false;
    }

    /** Limpieza visible: temporales + convertir copias a referencias. */
    private void showFreeSpace() {
        if (!gate("free-space", 700)) return;
        long internal = 0, referenced = 0;
        int copies = 0, refs = 0;
        File[] files = romsDir.listFiles((d, n) -> isRomName(n));
        if (files != null) for (File f : files) {
            if (RomRef.isRef(f)) { refs++; referenced += RomRef.displaySize(f); }
            else { copies++; internal += f.length(); }
        }
        String msg = "ZIP, RAR, 7z y ROMs se leen desde tu archivo original, "
                + "sin descomprimirlos ni duplicarlos en los datos de Orange DS. "
                + "Al jugar se usa un solo temporal en caché y se borra al salir.\n\n"
                + "🔗 Referencias sin duplicar: " + refs + " juego(s) · "
                + formatSize(referenced) + " en tus archivos originales\n"
                + "💾 Copias internas antiguas: " + copies + " juego(s) · "
                + formatSize(internal) + " ocupando datos de la app\n\n"
                + "«Liberar espacio» borra temporales y reescanea la última "
                + "carpeta escaneada: cada copia que coincida con su original "
                + "(tamaño y CRC) se convierte en referencia y se libera su "
                + "espacio. No se borran originales, partidas ni estados. "
                + "Si no hay carpeta guardada, elige la carpeta de tus juegos.";
        new AlertDialog.Builder(this)
                .setTitle("🧹 Liberar espacio · ZIP sin duplicar")
                .setMessage(msg)
                .setPositiveButton("Liberar espacio", (d, w) -> {
                    if (importing) { toast("Ya hay una importación en curso…"); return; }
                    String tree = prefs.getString("scan_tree_uri", "");
                    runBusy("free-space", () -> {
                        long freed = RomLoader.cleanupTemps(this);
                        String scanMsg = "";
                        if (tree != null && !tree.isEmpty()) {
                            try {
                                scanMsg = scanFolderTree(Uri.parse(tree), true);
                            } catch (Exception e) {
                                scanMsg = "No pude reescanear la carpeta guardada: "
                                        + "elige la carpeta de tus juegos con "
                                        + "«Escanear carpeta» para convertir copias.";
                            }
                        }
                        String out = "🧹 Temporales borrados: " + formatSize(freed);
                        if (!scanMsg.isEmpty()) out += "\n" + scanMsg;
                        else out += "\nElige la carpeta de tus juegos con "
                                + "«Escanear carpeta» para convertir copias antiguas.";
                        return out;
                    }, "No se pudo liberar espacio: ", "", null);
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private long querySize(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.SIZE);
                if (idx >= 0 && !c.isNull(idx)) return c.getLong(idx);
            }
        } catch (Exception ignored) {}
        return -1;
    }

    private long crc32File(File f) {
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        byte[] buf = new byte[131072];
        try (InputStream in = new FileInputStream(f)) {
            int n;
            while ((n = in.read(buf)) >= 0) {
                if (n == 0) continue;
                crc.update(buf, 0, n);
            }
            return crc.getValue();
        } catch (Exception e) {
            return -1;
        }
    }

    /**
     * Agrega una referencia ligera al archivo original. Devuelve
     * 1 nueva, 0 ya existía, 2 copia interna convertida, -1 fallo.
     * Una copia interna solo se libera si tamaño y CRC coinciden con el
     * original: nunca se borra un juego sin verificar su reemplazo.
     */
    private int addReference(String name, String kind, Uri source, String entry,
                             long size, long crc, boolean overwriteExisting,
                             List<String> addedNames) {
        File dst = destFile(name);
        if (size > RomRef.MAX_ROM_BYTES) return -1;
        RomRef ref = new RomRef(kind, source.toString(), entry, size, crc);
        File[] all = romsDir.listFiles((d, n) -> isRomName(n));
        if (all != null) for (File f : all) {
            RomRef old = RomRef.read(f);
            if (old != null && old.source.equals(ref.source)
                    && old.entry.equals(ref.entry)) {
                lastImportExisting++;
                if (addedNames != null) addedNames.add(f.getName());
                return 0;
            }
        }
        if (!dst.exists()) {
            if (ref.writeTo(dst)) {
                lastImportNew++;
                if (addedNames != null) addedNames.add(dst.getName());
                return 1;
            }
            return -1;
        }
        RomRef oldRef = RomRef.read(dst);
        if (oldRef != null) {
            boolean sameGame = size <= 0 || oldRef.size <= 0 || oldRef.size == size;
            if (overwriteExisting || sameGame) {
                if (ref.writeTo(dst)) {
                    lastImportExisting++;
                    if (addedNames != null) addedNames.add(dst.getName());
                    return 0;
                }
                return -1;
            }
            return addReferenceUnique(dst, ref, addedNames);
        }
        if (size > 0 && dst.length() == size && crc >= 0
                && crc32File(dst) == crc) {
            long freed = dst.length();
            if (ref.writeTo(dst)) {
                lastImportConverted++;
                lastImportFreed += Math.max(0, freed - dst.length());
                if (addedNames != null) addedNames.add(dst.getName());
                return 2;
            }
            return -1;
        }
        return addReferenceUnique(dst, ref, addedNames);
    }

    private int addReferenceUnique(File dst, RomRef ref, List<String> addedNames) {
        String base = baseNameOf(dst);
        String ext = romExtOf(dst.getName());
        for (int i = 2; i < 100; i++) {
            File alt = new File(romsDir, base + "_(" + i + ")" + ext);
            if (!alt.exists()) {
                if (ref.writeTo(alt)) {
                    lastImportNew++;
                    if (addedNames != null) addedNames.add(alt.getName());
                    return 1;
                }
                return -1;
            }
            RomRef old = RomRef.read(alt);
            if (old != null && old.source.equals(ref.source)
                    && old.entry.equals(ref.entry)) {
                lastImportExisting++;
                if (addedNames != null) addedNames.add(alt.getName());
                return 0;
            }
        }
        return -1;
    }

    /**
     * Escanea una carpeta elegida por Brandon (y subcarpetas) buscando
     * .nds/.dsi/.ids y .zip/.rar/.7z. Guarda referencias ligeras a los
     * originales; no copia ni descomprime juegos a los datos.
     */
    private String scanFolderTree(Uri treeUri) throws Exception {
        return scanFolderTree(treeUri, false);
    }

    private String scanFolderTree(Uri treeUri, boolean force) throws Exception {
        String rootId = DocumentsContract.getTreeDocumentId(treeUri);
        java.util.ArrayDeque<Object[]> stack = new java.util.ArrayDeque<>();
        stack.push(new Object[]{rootId, 0});
        java.util.Set<String> visitedDirs = new java.util.HashSet<>();
        List<Object[]> candidates = new ArrayList<>(); // uri, nombre, tamaño
        int visited = 0;
        String[] columns = {
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE};
        while (!stack.isEmpty() && visited < 6000 && candidates.size() < 250) {
            Object[] current = stack.pop();
            String dirId = (String) current[0];
            int depth = (Integer) current[1];
            if (!visitedDirs.add(dirId)) continue;
            Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(
                    treeUri, dirId);
            try (Cursor c = getContentResolver().query(children, columns,
                    null, null, null)) {
                if (c == null) continue;
                int idIdx = c.getColumnIndex(columns[0]);
                int nameIdx = c.getColumnIndex(columns[1]);
                int mimeIdx = c.getColumnIndex(columns[2]);
                int sizeIdx = c.getColumnIndex(columns[3]);
                while (c.moveToNext() && visited < 6000
                        && candidates.size() < 250) {
                    visited++;
                    String docId = idIdx >= 0 ? c.getString(idIdx) : null;
                    String name = nameIdx >= 0 ? c.getString(nameIdx) : null;
                    String mime = mimeIdx >= 0 ? c.getString(mimeIdx) : null;
                    long size = sizeIdx >= 0 && !c.isNull(sizeIdx)
                            ? c.getLong(sizeIdx) : -1;
                    if (docId == null || name == null) continue;
                    if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                        String lowerDir = name.toLowerCase(Locale.ROOT);
                        if (depth < 8 && !lowerDir.equals("android")
                                && !lowerDir.startsWith("."))
                            stack.push(new Object[]{docId, depth + 1});
                        continue;
                    }
                    String lower = name.toLowerCase(Locale.ROOT);
                    if (isRomName(name) || lower.endsWith(".zip")
                            || lower.endsWith(".rar") || lower.endsWith(".7z")) {
                        Uri docUri = DocumentsContract.buildDocumentUriUsingTree(
                                treeUri, docId);
                        candidates.add(new Object[]{docUri, name, size});
                    }
                }
            } catch (SecurityException e) {
                throw new IOException("Android no dio acceso a esa carpeta");
            }
        }
        if (candidates.isEmpty())
            return "Escaneo listo: no encontré ROMs DS/DSi ni .zip/.rar/.7z en esa carpeta";

        int added = 0, existing = 0, converted = 0, failed = 0;
        long freed = 0;
        List<String> addedNames = new ArrayList<>();
        for (Object[] candidate : candidates) {
            Uri uri = (Uri) candidate[0];
            String name = (String) candidate[1];
            long size = (Long) candidate[2];
            String archiveKey = null;
            if (!isRomName(name)) {
                // Clave v2.27: los archivos ya escaneados por v2.26 se
                // revisan una vez para convertir copias internas a
                // referencias; después se saltan salvo escaneo forzado.
                archiveKey = "scanned_archive_v227_" + normalize(name).trim()
                        .replaceAll("[^a-z0-9]+", "_") + "_" + size;
                if (!force && prefs.getBoolean(archiveKey, false)) {
                    existing++;
                    continue;
                }
            }
            try {
                List<String> imported = importRom(uri, name, size);
                added += lastImportNew;
                existing += lastImportExisting;
                converted += lastImportConverted;
                freed += lastImportFreed;
                addedNames.addAll(imported);
                if (archiveKey != null)
                    prefs.edit().putBoolean(archiveKey, true).apply();
            } catch (Exception e) {
                failed++;
            }
        }
        pendingRevealNames = new ArrayList<>(addedNames);
        StringBuilder msg = new StringBuilder("Escaneo listo: ");
        msg.append(added).append(added == 1 ? " ROM nueva" : " ROMs nuevas");
        msg.append(" sin duplicar");
        if (converted > 0)
            msg.append(" · 🧹 ").append(converted)
                    .append(" copia(s) convertidas a referencia, liberados ")
                    .append(formatSize(freed));
        if (existing > 0) msg.append(" · ").append(existing).append(" ya estaban");
        if (failed > 0) msg.append(" · ").append(failed).append(" no se pudieron agregar");
        if (!addedNames.isEmpty()) {
            msg.append(" · ");
            int show = Math.min(4, addedNames.size());
            msg.append(String.join(", ", addedNames.subList(0, show)));
            if (addedNames.size() > show)
                msg.append(" y ").append(addedNames.size() - show).append(" más");
        }
        if (visited >= 6000 || candidates.size() >= 250)
            msg.append(" · escaneo acotado (6000 archivos/250 candidatos):"
                    + " puede quedar alguna ROM fuera, escanea una subcarpeta");
        return msg.toString();
    }

    // v2.24: extracción a staging y commit al final para respaldos.
    // Si un archivo con varias entradas falla a mitad, no se toca
    // ninguna partida que ya existiera.
    private File stagingDir(String prefix) throws IOException {
        File dir = new File(getFilesDir(),
                prefix + "-" + System.nanoTime());
        if (!dir.mkdirs() && !dir.isDirectory())
            throw new IOException("no se pudo crear staging");
        return dir;
    }

    private void deleteStaging(File dir) {
        if (dir == null) return;
        File[] files = dir.listFiles();
        if (files != null) for (File f : files) f.delete();
        dir.delete();
    }

    /** pairs: [staged, dest]. Todo o nada, con restauración. */
    private void commitStagedFiles(List<File[]> pairs) throws IOException {
        List<File[]> done = new ArrayList<>(); // dest, backupOrNull
        try {
            for (File[] pair : pairs) {
                File staged = pair[0], dest = pair[1];
                long expected = staged.length();
                File parent = dest.getAbsoluteFile().getParentFile();
                if (parent != null) parent.mkdirs();
                File backup = null;
                if (dest.exists()) {
                    backup = new File(dest.getAbsolutePath()
                            + ".bak-commit-" + System.nanoTime());
                    if (!dest.renameTo(backup))
                        throw new IOException("no se pudo apartar "
                                + dest.getName());
                }
                try {
                    if (!staged.renameTo(dest)) {
                        try (InputStream in = new FileInputStream(staged)) {
                            copyCapped(in, dest, Math.max(expected, 1), 0);
                        }
                        staged.delete();
                    }
                    if (dest.length() != expected)
                        throw new IOException("verificación falló en "
                                + dest.getName());
                } catch (IOException | RuntimeException e) {
                    if (dest.exists()) dest.delete();
                    if (backup != null) backup.renameTo(dest);
                    throw e;
                }
                done.add(new File[]{dest, backup});
            }
            for (File[] d : done)
                if (d[1] != null) d[1].delete();
        } catch (IOException | RuntimeException e) {
            for (int i = done.size() - 1; i >= 0; i--) {
                File dest = done.get(i)[0], backup = done.get(i)[1];
                if (dest.exists()) dest.delete();
                if (backup != null && backup.exists()) backup.renameTo(dest);
            }
            throw e;
        }
    }

    /** OutputStream con tope duro para extracciones RAR. */
    private static final class CappedOutputStream
            extends java.io.FilterOutputStream {
        private final long cap;
        private long total;
        CappedOutputStream(OutputStream out, long cap) {
            super(out);
            this.cap = cap;
        }
        @Override public void write(int b) throws IOException {
            if (++total > cap) throw new IOException("archivo demasiado grande");
            out.write(b);
        }
        @Override public void write(byte[] b, int off, int len)
                throws IOException {
            total += len;
            if (total > cap) throw new IOException("archivo demasiado grande");
            out.write(b, off, len);
        }
    }

    /**
     * Agrega ROM suelta (.nds/.dsi/.ids) o todas las de un .zip/.rar/.7z
     * como referencias ligeras al original. No copia ni descomprime
     * juegos a los datos de la app.
     */
    private List<String> importRom(Uri uri, String name, long sizeHint)
            throws Exception {
        lastImportNew = 0;
        lastImportExisting = 0;
        lastImportConverted = 0;
        lastImportFreed = 0;
        String lower = name.toLowerCase(Locale.ROOT);
        if (isRomName(name)) {
            List<String> added = new ArrayList<>();
            long size = sizeHint;
            long crc = -1;
            File dst = destFile(name);
            // CRC solo si hace falta verificar una copia interna antigua.
            if (dst.exists() && !RomRef.isRef(dst)
                    && (size <= 0 || dst.length() == size)) {
                java.util.zip.CRC32 c = new java.util.zip.CRC32();
                long total = 0;
                byte[] buf = new byte[131072];
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    if (in == null) throw new IOException("no se pudo abrir el archivo");
                    int n;
                    while ((n = in.read(buf)) >= 0) {
                        if (n == 0) continue;
                        total += n;
                        if (total > MAX_ROM_BYTES)
                            throw new IOException("ROM demasiado grande");
                        c.update(buf, 0, n);
                    }
                }
                size = total;
                crc = c.getValue();
            }
            if (size > MAX_ROM_BYTES)
                throw new IOException("ROM demasiado grande");
            if (addReference(name, "raw", uri, "", size, crc, true, added) < 0)
                throw new IOException("no se pudo agregar la ROM");
            return added;
        }
        if (lower.endsWith(".zip")) return importZip(uri);
        if (lower.endsWith(".7z")) return import7z(uri);
        return importRar(uri, name);
    }

    private List<String> importZip(Uri uri) throws Exception {
        // Ruta rápida: directorio central, sin descomprimir ningún juego.
        try {
            List<ZipIndex.Entry> entries = null;
            if ("file".equals(uri.getScheme()) && uri.getPath() != null) {
                try (RandomAccessFile raf =
                             new RandomAccessFile(new File(uri.getPath()), "r")) {
                    entries = ZipIndex.read(raf.getChannel());
                }
            } else {
                android.os.ParcelFileDescriptor pfd =
                        getContentResolver().openFileDescriptor(uri, "r");
                if (pfd != null) {
                    try (android.os.ParcelFileDescriptor closeMe = pfd;
                         FileInputStream in =
                                 new FileInputStream(pfd.getFileDescriptor())) {
                        entries = ZipIndex.read(in.getChannel());
                    }
                }
            }
            if (entries != null) {
                if (entries.size() > 2000)
                    throw new IOException("demasiadas entradas en el .zip");
                List<String> added = new ArrayList<>();
                for (ZipIndex.Entry entry : entries) {
                    String entryName = baseName(entry.name);
                    if (!isRomName(entryName) || entry.size < 512
                            || entry.size > MAX_ROM_BYTES) continue;
                    addReference(entryName, "zip", uri, entry.name,
                            entry.size, entry.crc, true, added);
                }
                if (added.isEmpty())
                    throw new IOException("el .zip no trae ninguna ROM .nds/.dsi/.ids (sin ROM)");
                return added;
            }
        } catch (IOException e) {
            if (String.valueOf(e.getMessage()).contains("sin ROM")
                    || String.valueOf(e.getMessage()).contains("demasiadas"))
                throw e;
            // ZIP64/dañado/sin seek: respaldo por flujo, descartando bytes.
        }
        List<String> added = new ArrayList<>();
        try (InputStream raw = getContentResolver().openInputStream(uri);
             ZipInputStream zin = new ZipInputStream(raw)) {
            if (raw == null) throw new IOException("no se pudo abrir el archivo");
            ZipEntry entry;
            int entries = 0;
            byte[] buf = new byte[131072];
            while ((entry = zin.getNextEntry()) != null) {
                if (++entries > 2000)
                    throw new IOException("demasiadas entradas en el .zip");
                String entryName = baseName(entry.getName());
                if (entry.isDirectory() || !isRomName(entryName)) continue;
                java.util.zip.CRC32 crc = new java.util.zip.CRC32();
                long total = 0;
                int n;
                while ((n = zin.read(buf)) >= 0) {
                    if (n == 0) continue;
                    total += n;
                    if (total > MAX_ROM_BYTES) break;
                    crc.update(buf, 0, n);
                }
                if (total < 512 || total > MAX_ROM_BYTES) continue;
                addReference(entryName, "zip", uri, entry.getName(),
                        total, crc.getValue(), true, added);
            }
        }
        if (added.isEmpty())
            throw new IOException("el .zip no trae ninguna ROM .nds/.dsi/.ids (sin ROM)");
        return added;
    }

    private List<String> importRar(Uri uri, String name) throws Exception {
        // Temporal del contenedor solo para listar; se borra al terminar.
        File tmp = copyUriToCache(uri, ".rar", MAX_TOTAL_BYTES);
        try {
            List<String> added = new ArrayList<>();
            ArchiveOptions opts = ArchiveOptions.builder()
                    .maxDictionarySize(512L * 1024 * 1024)
                    .build();
            try (Archive archive = new Archive(tmp, opts)) {
                if (archive.isPasswordProtected())
                    throw new IOException("el RAR tiene contraseña");
                int entries = 0;
                for (FileHeader header : archive.getFileHeaders()) {
                    if (++entries > 2000)
                        throw new IOException("demasiadas entradas en el .rar");
                    String entryName = header.getFileName();
                    if (header.isDirectory() || entryName == null
                            || !isRomName(baseName(entryName.replace('\\', '/'))))
                        continue;
                    if (header.isEncrypted())
                        throw new IOException("el RAR tiene contraseña");
                    long size = header.getFullUnpackSize();
                    if (size < 512 || size > MAX_ROM_BYTES) continue;
                    long crc = -1;
                    File dst = destFile(baseName(entryName.replace('\\', '/')));
                    if (dst.exists() && !RomRef.isRef(dst)
                            && dst.length() == size) {
                        // CRC en memoria solo para verificar conversión.
                        java.util.zip.CRC32 c = new java.util.zip.CRC32();
                        archive.extractFile(header, new OutputStream() {
                            @Override public void write(int b) { c.update(b); }
                            @Override public void write(byte[] b, int off, int len) {
                                c.update(b, off, len);
                            }
                        });
                        crc = c.getValue();
                    }
                    addReference(baseName(entryName.replace('\\', '/')),
                            "rar", uri, entryName, size, crc, true, added);
                }
            }
            if (added.isEmpty())
                throw new IOException("el .rar no trae ninguna ROM .nds/.dsi/.ids (sin ROM)");
            return added;
        } finally {
            tmp.delete();
        }
    }

    private List<String> import7z(Uri uri) throws Exception {
        List<String> added = new ArrayList<>();
        android.os.ParcelFileDescriptor pfd =
                getContentResolver().openFileDescriptor(uri, "r");
        if (pfd == null) throw new IOException("no se pudo abrir el archivo");
        try (android.os.ParcelFileDescriptor closeMe = pfd;
             FileInputStream in = new FileInputStream(pfd.getFileDescriptor());
             SevenZFile seven = new SevenZFile(in.getChannel())) {
            SevenZArchiveEntry entry;
            int entries = 0;
            while ((entry = seven.getNextEntry()) != null) {
                if (++entries > 2000)
                    throw new IOException("demasiadas entradas en el .7z");
                String entryName = entry.getName();
                if (entry.isDirectory() || entryName == null
                        || !isRomName(baseName(entryName))) continue;
                long size = entry.getSize();
                if (size < 512 || size > MAX_ROM_BYTES) continue;
                long crc = -1;
                File dst = destFile(baseName(entryName));
                if (dst.exists() && !RomRef.isRef(dst)
                        && dst.length() == size) {
                    java.util.zip.CRC32 c = new java.util.zip.CRC32();
                    byte[] buf = new byte[131072];
                    try (InputStream entryIn = seven.getInputStream(entry)) {
                        int n;
                        while ((n = entryIn.read(buf)) >= 0) {
                            if (n == 0) continue;
                            c.update(buf, 0, n);
                        }
                    }
                    crc = c.getValue();
                }
                addReference(baseName(entryName), "7z", uri, entryName,
                        size, crc, true, added);
            }
        } catch (LinkageError e) {
            throw new IOException("el soporte .7z está incompleto en esta"
                    + " compilación (falta commons-io); usa .zip o la ROM suelta");
        }
        if (added.isEmpty())
            throw new IOException("el .7z no trae ninguna ROM .nds/.dsi/.ids (sin ROM)");
        return added;
    }

    private File copyUriToCache(Uri uri, String suffix, long cap) throws Exception {
        File tmp = new File(getCacheDir(),
                "import-" + System.currentTimeMillis() + suffix);
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IOException("no se pudo abrir el archivo");
            copyCapped(in, tmp, cap);
        }
        return tmp;
    }

    /** Extrae la primera .gba (suelta o en .zip/.rar/.7z) al slot del juego. */
    private String extractGba(Uri uri, String name, File dest) throws Exception {
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".gba")) {
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) throw new IOException("no se pudo abrir el archivo");
                copyCapped(in, dest, MAX_GBA_BYTES, 256);
            }
            return name;
        }
        if (lower.endsWith(".zip")) {
            try (InputStream raw = getContentResolver().openInputStream(uri);
                 ZipInputStream zin = new ZipInputStream(raw)) {
                ZipEntry entry;
                while ((entry = zin.getNextEntry()) != null) {
                    if (entry.isDirectory()
                            || !entry.getName().toLowerCase(Locale.ROOT).endsWith(".gba"))
                        continue;
                    if (entry.getSize() > MAX_GBA_BYTES)
                        throw new IOException("la .gba es demasiado grande (sin ROM GBA válida)");
                    copyCapped(zin, dest, MAX_GBA_BYTES, 256);
                    return baseName(entry.getName());
                }
            }
            throw new IOException("el .zip no trae ninguna .gba (sin ROM GBA)");
        }
        if (lower.endsWith(".7z")) {
            File tmp = copyUriToCache(uri, ".7z", MAX_TOTAL_BYTES);
            try (SevenZFile seven = new SevenZFile(tmp)) {
                SevenZArchiveEntry entry;
                while ((entry = seven.getNextEntry()) != null) {
                    if (entry.isDirectory() || entry.getName() == null
                            || !entry.getName().toLowerCase(Locale.ROOT).endsWith(".gba"))
                        continue;
                    if (entry.getSize() > MAX_GBA_BYTES)
                        throw new IOException("la .gba es demasiado grande (sin ROM GBA válida)");
                    try (InputStream in = seven.getInputStream(entry)) {
                        copyCapped(in, dest, MAX_GBA_BYTES, 256);
                    }
                    return baseName(entry.getName());
                }
            } catch (LinkageError e) {
                throw new IOException("el soporte .7z está incompleto en esta"
                        + " compilación (falta commons-io); usa .zip o el .gba suelto");
            } finally {
                tmp.delete();
            }
            throw new IOException("el .7z no trae ninguna .gba (sin ROM GBA)");
        }
        // .rar
        File tmp = copyUriToCache(uri, ".rar", MAX_TOTAL_BYTES);
        try {
            ArchiveOptions opts = ArchiveOptions.builder()
                    .maxDictionarySize(512L * 1024 * 1024)
                    .build();
            try (Archive archive = new Archive(tmp, opts)) {
                if (archive.isPasswordProtected())
                    throw new IOException("el RAR tiene contraseña");
                for (FileHeader header : archive.getFileHeaders()) {
                    String entryName = header.getFileName();
                    if (header.isDirectory() || entryName == null
                            || !entryName.toLowerCase(Locale.ROOT).endsWith(".gba"))
                        continue;
                    if (header.isEncrypted())
                        throw new IOException("el RAR tiene contraseña");
                    if (header.getFullUnpackSize() > MAX_GBA_BYTES)
                        throw new IOException("la .gba es demasiado grande (sin ROM GBA válida)");
                    File tmpOut = new File(dest.getAbsolutePath()
                            + ".tmp-" + System.nanoTime());
                    try {
                        try (OutputStream os = new CappedOutputStream(
                                new FileOutputStream(tmpOut), MAX_GBA_BYTES)) {
                            archive.extractFile(header, os);
                        }
                        long expected = tmpOut.length();
                        if (expected < 256 || expected > MAX_GBA_BYTES
                                || !tmpOut.renameTo(dest)
                                || dest.length() != expected)
                            throw new IOException("la .gba del RAR está vacía o dañada (sin ROM GBA válida)");
                    } finally {
                        if (tmpOut.exists()) tmpOut.delete();
                    }
                    return baseName(entryName.replace('\\', '/'));
                }
            }
        } finally {
            tmp.delete();
        }
        throw new IOException("el .rar no trae ninguna .gba (sin ROM GBA)");
    }

    private String timestamp() {
        return new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)
                .format(new java.util.Date());
    }

    private void copyFileAtomic(File src, File dest, long cap) throws IOException {
        try (InputStream in = new FileInputStream(src)) {
            copyCapped(in, dest, cap, 1);
        }
    }

    /** Importa una .sav dejando antes un respaldo fechado de la actual. */
    private String importSav(Uri uri, File rom) throws Exception {
        File sav = savFileOf(rom);
        String backupName = null;
        if (sav.exists()) {
            File backup = new File(savesDir,
                    baseNameOf(rom) + ".sav.bak-" + timestamp());
            copyFileAtomic(sav, backup, MAX_STATE_BYTES);
            backupName = backup.getName();
        }
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IOException("no se pudo abrir el archivo");
            copyCapped(in, sav, MAX_SAV_BYTES, 1);
        } catch (Exception e) {
            if (backupName != null)
                throw new IOException("la .sav no se importó y tu partida"
                        + " sigue intacta (respaldo previo: " + backupName + ")");
            throw e;
        }
        return "Partida .sav importada" + (backupName != null
                ? " (respaldo previo: " + backupName + ")" : "");
    }

    /** Archivos del respaldo ZIP de un juego: entrada ZIP -> archivo local. */
    private java.util.LinkedHashMap<String, File> backupEntries(File rom) {
        String base = baseNameOf(rom);
        java.util.LinkedHashMap<String, File> entries =
                new java.util.LinkedHashMap<>();
        File sav = savFileOf(rom);
        if (sav.exists()) entries.put(base + ".sav", sav);
        for (int i = 1; i <= 10; i++) {
            for (String suffix : new String[]{".state" + i,
                    ".state" + i + ".png", ".state" + i + ".thumb.png",
                    ".thumb" + i + ".png"}) {
                File f = new File(statesDir, base + suffix);
                if (f.exists()) entries.put("states/" + f.getName(), f);
            }
        }
        for (String suffix : new String[]{".autostate", ".autostate.png",
                ".autostate.thumb.png"}) {
            File f = new File(statesDir, base + suffix);
            if (f.exists()) entries.put("states/" + f.getName(), f);
        }
        File cover = new File(coversDir, base + ".png");
        if (cover.exists()) entries.put("covers/" + cover.getName(), cover);
        return entries;
    }

    private void writeBackupZip(File rom, OutputStream out) throws IOException {
        java.util.LinkedHashMap<String, File> entries = backupEntries(rom);
        if (entries.isEmpty())
            throw new IOException("todavía no hay nada que respaldar (sin respaldo)");
        // v2.24: topes y verificación por entrada; un respaldo que no
        // se puede reimportar por tamaño no se anuncia como bueno.
        // Entradas vacías (p. ej. una portada de 0 bytes de un fallo
        // viejo) se saltan; no bloquean respaldar la partida.
        entries.entrySet().removeIf(e -> e.getValue().length() <= 0);
        if (entries.isEmpty())
            throw new IOException("todavía no hay nada que respaldar (sin respaldo)");
        long total = 0;
        for (java.util.Map.Entry<String, File> e : entries.entrySet()) {
            String name = e.getKey();
            long cap = name.endsWith(".sav") || name.endsWith(".png")
                    ? MAX_SAV_BYTES : MAX_STATE_BYTES;
            long len = e.getValue().length();
            if (len > cap)
                throw new IOException("archivo de respaldo fuera de tamaño: "
                        + name);
            total += len;
            if (total > MAX_BACKUP_TOTAL_BYTES)
                throw new IOException("respaldo demasiado grande");
        }
        try (ZipOutputStream zout = new ZipOutputStream(
                new java.io.BufferedOutputStream(out))) {
            for (java.util.Map.Entry<String, File> e : entries.entrySet()) {
                long expected = e.getValue().length();
                zout.putNextEntry(new ZipEntry(e.getKey()));
                long written;
                try (InputStream in = new FileInputStream(e.getValue())) {
                    written = copyStream(in, zout);
                }
                zout.closeEntry();
                if (written != expected)
                    throw new IOException("respaldo incompleto: " + e.getKey());
            }
            zout.finish();
            zout.flush();
        }
    }

    /**
     * Importa el respaldo ZIP de este juego. Solo se aceptan nombres exactos
     * de este juego (sin rutas del ZIP) y antes de tocar nada se guarda un
     * respaldo fechado de lo actual en files/backups.
     */
    private String importBackupZip(Uri uri, File rom) throws Exception {
        try (InputStream raw = getContentResolver().openInputStream(uri)) {
            if (raw == null) throw new IOException("no se pudo abrir el respaldo");
            return importBackupZipStream(raw, rom);
        }
    }

    private String importBackupZipStream(InputStream raw, File rom) throws Exception {
        String base = baseNameOf(rom);
        java.util.Map<String, File> whitelist = new java.util.HashMap<>();
        whitelist.put(base + ".sav", savFileOf(rom));
        for (int i = 1; i <= 10; i++) {
            for (String suffix : new String[]{".state" + i,
                    ".state" + i + ".png", ".state" + i + ".thumb.png",
                    ".thumb" + i + ".png"})
                whitelist.put(base + suffix, new File(statesDir, base + suffix));
        }
        for (String suffix : new String[]{".autostate", ".autostate.png",
                ".autostate.thumb.png"})
            whitelist.put(base + suffix, new File(statesDir, base + suffix));
        whitelist.put(base + ".png", new File(coversDir, base + ".png"));

        // v2.24: todo a staging primero (topes, duplicados y CRC del ZIP
        // se validan sin tocar nada); commit todo-o-nada al final con
        // respaldo fechado previo. Antes una entrada mala a mitad dejaba
        // la importación parcial.
        File staging = stagingDir("staging-backup");
        try {
            List<File[]> staged = new ArrayList<>();
            java.util.Set<String> seen = new java.util.HashSet<>();
            long total = 0;
            int entries = 0;
            try (ZipInputStream zin = new ZipInputStream(raw)) {
                ZipEntry entry;
                while ((entry = zin.getNextEntry()) != null) {
                    if (++entries > 200)
                        throw new IOException("demasiadas entradas en el respaldo");
                    if (entry.isDirectory()) continue;
                    String entryBase = baseName(entry.getName());
                    File dest = whitelist.get(entryBase);
                    if (dest == null) continue;
                    if (!seen.add(entryBase)) continue; // duplicado: se ignora
                    long cap = entryBase.endsWith(".sav") ? MAX_SAV_BYTES
                            : entryBase.endsWith(".png") ? MAX_SAV_BYTES
                            : MAX_STATE_BYTES;
                    if (entry.getSize() > cap
                            || (entry.getSize() > 0
                                    && total + entry.getSize() > MAX_BACKUP_TOTAL_BYTES))
                        throw new IOException("el respaldo es demasiado grande (sin respaldo válido)");
                    File stagedFile = new File(staging, entryBase);
                    long n = copyCapped(zin, stagedFile, cap, 1);
                    total += n;
                    if (total > MAX_BACKUP_TOTAL_BYTES)
                        throw new IOException("el respaldo es demasiado grande (sin respaldo válido)");
                    staged.add(new File[]{stagedFile, dest});
                }
            }
            if (staged.isEmpty())
                throw new IOException("el ZIP no trae .sav, estados ni portada de"
                        + " este juego (sin respaldo)");
            String preBackupName = null;
            if (!backupEntries(rom).isEmpty()) {
                File backupsDir = new File(getFilesDir(), "backups");
                backupsDir.mkdirs();
                File pre = new File(backupsDir,
                        base + "-antes-" + timestamp() + ".zip");
                File preTmp = new File(pre.getAbsolutePath()
                        + ".tmp-" + System.nanoTime());
                try {
                    try (OutputStream os = new FileOutputStream(preTmp)) {
                        writeBackupZip(rom, os);
                    }
                    if (preTmp.length() <= 0 || !preTmp.renameTo(pre)
                            || pre.length() <= 0)
                        throw new IOException("no se pudo guardar el respaldo previo");
                } finally {
                    if (preTmp.exists()) preTmp.delete();
                }
                preBackupName = pre.getName();
            }
            commitStagedFiles(staged);
            if (seen.contains(base + ".png")) coverCache.evictAll();
            return "Respaldo importado (" + staged.size()
                    + (staged.size() == 1 ? " archivo" : " archivos") + ")"
                    + (preBackupName != null
                            ? " · respaldo previo: backups/" + preBackupName : "");
        } finally {
            deleteStaging(staging);
        }
    }

    /** Importa archivos de sistema con nombre exacto a files/system. */
    private String importSystemFiles(List<Uri> uris) throws Exception {
        List<String> imported = new ArrayList<>();
        List<String> rejected = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        for (Uri uri : uris) {
            String name = displayName(uri, "");
            String canonical = systemFileNameOf(name);
            if (canonical == null) {
                rejected.add(name.isEmpty() ? "(sin nombre)" : name);
                continue;
            }
            // v2.24: cada archivo es atómico por sí mismo; si uno falla
            // se dice cuál, sin fingir que no se importó ninguno ni que
            // se importaron todos.
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) throw new IOException("no se pudo abrir " + name);
                copyCapped(in, new File(systemDir, canonical),
                        systemFileCap(canonical), 1);
                imported.add(canonical);
            } catch (Exception e) {
                failed.add(canonical);
            }
        }
        if (imported.isEmpty())
            throw new IOException("ningún archivo de sistema se importó"
                    + (failed.isEmpty() ? ": nombres válidos "
                            + String.join(", ", SYSTEM_FILES)
                            : "; fallaron: " + String.join(", ", failed))
                    + " (sin archivos de sistema)");
        return "Sistema importado: " + String.join(", ", imported)
                + (rejected.isEmpty() ? ""
                        : " · rechazados por nombre: "
                                + String.join(", ", rejected))
                + (failed.isEmpty() ? ""
                        : " · fallaron: " + String.join(", ", failed));
    }

    private String baseName(String path) {
        int slash = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        return slash >= 0 ? path.substring(slash + 1) : path;
    }

    private File destFile(String name) {
        String clean = baseName(name).replaceAll("[^A-Za-z0-9._-]", "_");
        if (!isRomName(clean)) clean += ".nds";
        return new File(romsDir, clean);
    }

    // Dentro de un mismo archivo comprimido, dos ROMs con el mismo nombre ya
    // no se pisan entre sí: la segunda entra como «nombre_(2).nds» (conserva
    // su extensión .nds/.dsi/.ids).
    private File destFileUnique(String name, java.util.Set<String> usedNames) {
        File out = destFile(name);
        if (usedNames.add(out.getName().toLowerCase(Locale.ROOT))) return out;
        String base = baseNameOf(out);
        String ext = romExtOf(out.getName());
        for (int i = 2; ; i++) {
            File cand = new File(romsDir, base + "_(" + i + ")" + ext);
            if (usedNames.add(cand.getName().toLowerCase(Locale.ROOT))) return cand;
        }
    }

    private long copyCapped(InputStream in, File out, long cap) throws IOException {
        return copyCapped(in, out, cap, 0);
    }

    // Copia a un temporal y renombra al final: si la importación falla o se
    // corta, no queda una ROM a medias en la biblioteca ni se pierde la que
    // ya había con ese nombre.
    private long copyCapped(InputStream in, File out, long cap, long minBytes)
            throws IOException {
        // v2.24: temporal único (sin colisiones entre trabajos), lectura
        // que no termina en un read()==0 y verificación de tamaño antes
        // y después del rename. Si algo falla, el destino anterior queda
        // intacto.
        File parent = out.getAbsoluteFile().getParentFile();
        if (parent != null) parent.mkdirs();
        File tmp = new File(out.getAbsolutePath()
                + ".tmp-" + System.nanoTime() + "-"
                + Thread.currentThread().getId());
        long total = 0;
        try {
            try (FileOutputStream os = new FileOutputStream(tmp)) {
                byte[] buf = new byte[131072];
                int zeroReads = 0;
                int n;
                while ((n = in.read(buf)) >= 0) {
                    if (n == 0) {
                        if (++zeroReads > 1000)
                            throw new IOException("lectura detenida");
                        continue;
                    }
                    zeroReads = 0;
                    total += n;
                    if (total > cap)
                        throw new IOException("archivo demasiado grande");
                    os.write(buf, 0, n);
                }
                os.getFD().sync();
            }
            if (total < minBytes)
                throw new IOException("el archivo está vacío o dañado");
            if (tmp.length() != total)
                throw new IOException("escritura incompleta");
            if (!tmp.renameTo(out))
                throw new IOException("no se pudo guardar el archivo");
            if (out.length() != total)
                throw new IOException("verificación del archivo falló");
            return total;
        } finally {
            if (tmp.exists()) tmp.delete();
        }
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
