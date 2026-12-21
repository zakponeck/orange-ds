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
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.github.junrar.Archive;
import com.github.junrar.ArchiveOptions;
import com.github.junrar.rarfile.FileHeader;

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

// Orange DS v1.6: biblioteca pulida (buscador sin acentos, portadas en segundo plano) con portadas, favoritos, recientes, búsqueda
// y ajustes por juego. Núcleo melonDS GPL-3.0 (ver docs/LICENCIAS.md).
public class MainActivity extends Activity {
    private GridLayout grid;
    private TextView countLabel;
    private Button clearSearchButton;
    private File romsDir, coversDir;
    private SharedPreferences prefs;
    private String query = "";
    private int sortMode = 0; // 0 recientes, 1 nombre, 2 tamaño, 3 favoritos
    private String pendingCoverRom = null;
    private static final long MAX_ROM_BYTES = 1024L * 1024 * 1024;
    private static final long MAX_TOTAL_BYTES = 1536L * 1024 * 1024;
    // Portadas cacheadas: refrescar/buscar ya no redecodifica cada imagen
    // ni relee el banner de cada ROM en el hilo de la interfaz.
    private final android.util.LruCache<String, Bitmap> coverCache =
            new android.util.LruCache<>(24);
    private final ExecutorService coverExecutor = Executors.newFixedThreadPool(2);

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("orange_ds", MODE_PRIVATE);
        sortMode = Math.max(0, Math.min(3, prefs.getInt("sort", 0)));
        romsDir = new File(getFilesDir(), "roms"); romsDir.mkdirs();
        coversDir = new File(getFilesDir(), "covers"); coversDir.mkdirs();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(24, 16, 10));
        root.setPadding(dp(16), dp(20), dp(16), dp(12));

        TextView title = new TextView(this);
        title.setText("🍊 Orange DS  v1.6");
        title.setTextColor(Color.rgb(255, 150, 40));
        title.setTextSize(28);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        root.addView(title);

        countLabel = new TextView(this);
        countLabel.setTextColor(Color.rgb(220, 205, 190));
        countLabel.setTextSize(13);
        countLabel.setPadding(0, dp(2), 0, dp(10));
        root.addView(countLabel);

        EditText search = new EditText(this);
        search.setHint("🔎 Buscar juego…");
        search.setTextColor(Color.WHITE);
        search.setHintTextColor(Color.rgb(170, 155, 140));
        search.setSingleLine(true);
        search.setPadding(dp(14), dp(10), dp(14), dp(10));
        GradientDrawable searchBg = new GradientDrawable();
        searchBg.setColor(Color.rgb(43, 30, 20));
        searchBg.setCornerRadius(dp(12));
        searchBg.setStroke(dp(1), Color.argb(120, 255, 150, 40));
        search.setBackground(searchBg);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                query = normalize(s.toString()).trim();
                if (clearSearchButton != null)
                    clearSearchButton.setVisibility(query.isEmpty() ? View.GONE : View.VISIBLE);
                refresh();
            }
            public void afterTextChanged(Editable s) {}
        });
        search.setContentDescription("Buscar juego en la biblioteca");
        LinearLayout searchRow = new LinearLayout(this);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        searchRow.addView(search, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        clearSearchButton = new Button(this);
        Button clearSearch = clearSearchButton;
        clearSearch.setText("✕");
        clearSearch.setContentDescription("Borrar búsqueda");
        clearSearch.setVisibility(View.GONE);
        styleMainButton(clearSearch);
        clearSearch.setOnClickListener(v -> search.setText(""));
        LinearLayout.LayoutParams clearLp = new LinearLayout.LayoutParams(dp(52), dp(48));
        clearLp.setMargins(dp(8), 0, 0, 0);
        searchRow.addView(clearSearch, clearLp);
        root.addView(searchRow);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(8), 0, dp(4));
        Button add = new Button(this);
        add.setText("➕ Agregar ROM");
        styleMainButton(add);
        add.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            startActivityForResult(i, 1);
        });
        row.addView(add, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        Button sort = new Button(this);
        styleMainButton(sort);
        Runnable sortLabel = () -> sort.setText("Orden: " + new String[]{
                "Recientes", "Nombre", "Tamaño", "Favoritos"}[sortMode]);
        sortLabel.run();
        sort.setOnClickListener(v -> {
            sortMode = (sortMode + 1) % 4;
            prefs.edit().putInt("sort", sortMode).apply();
            sortLabel.run(); refresh();
        });
        row.addView(sort, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        root.addView(row);

        ScrollView scroll = new ScrollView(this);
        grid = new GridLayout(this);
        grid.setColumnCount(2);
        grid.setPadding(0, dp(8), 0, dp(8));
        scroll.addView(grid);
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));

        TextView credit = new TextView(this);
        credit.setText("Toca un juego para jugar · toque largo: favorito, portada, ajustes del juego y más.\n"
                + "Núcleo melonDS de Arisotura y colaboradores (GPL-3.0) · RAR con junrar (UnRAR). "
                + "Sin juegos ni BIOS incluidos.");
        credit.setTextColor(Color.rgb(170, 160, 150));
        credit.setTextSize(11);
        credit.setGravity(Gravity.CENTER);
        root.addView(credit);

        setContentView(root);
        refresh();
    }

    @Override protected void onDestroy() {
        coverExecutor.shutdownNow();
        super.onDestroy();
    }

    @Override protected void onResume() {
        super.onResume();
        if (grid != null) refresh();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void styleMainButton(Button b) {
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(15);
        b.setMinHeight(dp(48));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.rgb(74, 44, 18));
        bg.setCornerRadius(dp(12));
        bg.setStroke(dp(1), Color.argb(180, 255, 150, 40));
        b.setBackground(bg);
    }

    @Override public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        if (grid != null) refresh(); // columnas según el nuevo ancho
    }

    static String baseNameOf(File f) {
        return f.getName().replaceAll("(?i)\\.nds$", "");
    }

    static String normalize(String s) {
        String n = Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFD);
        return n.replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT)
                .replace('_', ' ').replace('-', ' ');
    }

    private boolean matchesQuery(File f) {
        if (query.isEmpty()) return true;
        String name = normalize(baseNameOf(f));
        for (String word : query.split("\\s+"))
            if (!word.isEmpty() && !name.contains(word)) return false;
        return true;
    }

    private void refresh() {
        grid.removeAllViews();
        File[] files = romsDir.listFiles((d, n) -> n.toLowerCase().endsWith(".nds"));
        if (files == null) files = new File[0];
        List<File> games = new ArrayList<>();
        for (File f : files) {
            if (matchesQuery(f)) games.add(f);
        }
        Comparator<File> cmp;
        if (sortMode == 1) cmp = Comparator.comparing(f -> f.getName().toLowerCase(Locale.ROOT));
        else if (sortMode == 2) cmp = (a, b) -> Long.compare(b.length(), a.length());
        else if (sortMode == 3) cmp = (a, b) -> {
            boolean fa = prefs.getBoolean("fav_" + a.getName(), false);
            boolean fb = prefs.getBoolean("fav_" + b.getName(), false);
            if (fa != fb) return fa ? -1 : 1;
            return a.getName().compareToIgnoreCase(b.getName());
        };
        else cmp = (a, b) -> {
            long pa = prefs.getLong("played_" + a.getName(), 0);
            long pb = prefs.getLong("played_" + b.getName(), 0);
            if (pa != pb) return Long.compare(pb, pa);
            return a.getName().compareToIgnoreCase(b.getName());
        };
        games.sort(cmp);

        countLabel.setText(query.isEmpty()
                ? files.length + (files.length == 1 ? " juego" : " juegos")
                        + " · toca para jugar, toque largo para opciones"
                : games.size() + " de " + files.length + " juegos para «" + query + "»");
        if (games.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(files.length == 0
                    ? "Todavía no hay ROMs. Toca «➕ Agregar ROM» (.nds, .zip o .rar)."
                    : "Ningún juego coincide con la búsqueda.");
            empty.setTextColor(Color.rgb(200, 190, 180));
            empty.setPadding(dp(8), dp(16), dp(8), dp(16));
            grid.addView(empty);
            return;
        }
        int widthPx = getResources().getDisplayMetrics().widthPixels;
        int cols = Math.max(2, Math.min(5, widthPx / dp(180)));
        grid.setColumnCount(cols);
        int cardW = (widthPx - dp(32) - cols * dp(8)) / cols;
        for (File f : games) grid.addView(card(f, cardW));
    }

    private View card(File rom, int cardW) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(8), dp(8), dp(8), dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.rgb(43, 30, 20));
        bg.setCornerRadius(dp(14));
        bg.setStroke(dp(1), Color.argb(120, 255, 150, 40));
        card.setBackground(bg);
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
        lp.width = cardW;
        lp.setMargins(dp(4), dp(4), dp(4), dp(4));
        card.setLayoutParams(lp);

        ImageView cover = new ImageView(this);
        cover.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(120)));
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setContentDescription("Portada de " + baseNameOf(rom).replace('_', ' '));
        String coverKey = coverKey(rom);
        cover.setTag(coverKey);
        Bitmap bmp = coverCache.get(coverKey);
        if (bmp != null) cover.setImageBitmap(bmp);
        else coverExecutor.execute(() -> {
            Bitmap loaded = loadCover(rom);
            if (loaded != null) runOnUiThread(() -> {
                if (coverKey.equals(cover.getTag())) cover.setImageBitmap(loaded);
            });
        });
        card.addView(cover);

        boolean fav = prefs.getBoolean("fav_" + rom.getName(), false);
        TextView name = new TextView(this);
        name.setText((fav ? "★ " : "") + baseNameOf(rom).replace('_', ' '));
        name.setTextColor(Color.WHITE);
        name.setTextSize(14);
        name.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        name.setMaxLines(2);
        name.setPadding(0, dp(6), 0, 0);
        card.addView(name);

        TextView info = new TextView(this);
        long played = prefs.getLong("played_" + rom.getName(), 0);
        info.setText((rom.length() / 1024 / 1024) + " MB"
                + (played > 0 ? " · jugado" : " · nuevo"));
        info.setTextColor(Color.rgb(190, 175, 160));
        info.setTextSize(11);
        card.addView(info);

        card.setContentDescription("Jugar " + baseNameOf(rom).replace('_', ' ')
                + (fav ? ", favorito" : "") + ". Toque largo para opciones");
        card.setFocusable(true);
        card.setOnClickListener(v -> play(rom));
        card.setOnLongClickListener(v -> { gameMenu(rom); return true; });
        return card;
    }

    private void play(File rom) {
        prefs.edit().putLong("played_" + rom.getName(), System.currentTimeMillis()).apply();
        Intent i = new Intent(this, EmulatorActivity.class);
        i.putExtra("rom", rom.getAbsolutePath());
        startActivity(i);
    }

    private void gameMenu(File rom) {
        String base = baseNameOf(rom);
        boolean fav = prefs.getBoolean("fav_" + rom.getName(), false);
        String[] items = {
                "▶ Jugar",
                fav ? "☆ Quitar de favoritos" : "★ Agregar a favoritos",
                "🖼 Cambiar portada (imagen)",
                "🎨 Portada automática (icono del juego)",
                "⚙ Ajustes de este juego",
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
                        case 2:
                            pendingCoverRom = rom.getName();
                            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                            i.addCategory(Intent.CATEGORY_OPENABLE);
                            i.setType("image/*");
                            startActivityForResult(i, 2);
                            break;
                        case 3: {
                            File c = new File(coversDir, base + ".png");
                            if (c.exists()) c.delete();
                            refresh(); toast("Portada automática restaurada");
                            break;
                        }
                        case 4: gameSettings(rom); break;
                        case 5: gameInfo(rom); break;
                        case 6:
                            new AlertDialog.Builder(this)
                                    .setTitle("Borrar ROM")
                                    .setMessage("¿Borrar «" + rom.getName()
                                            + "» de la biblioteca? Tu partida .sav se conserva.")
                                    .setPositiveButton("Borrar", (dd, w) -> {
                                        if (rom.delete()) { toast("ROM borrada"); refresh(); }
                                    })
                                    .setNegativeButton("Cancelar", null)
                                    .show();
                            break;
                    }
                })
                .show();
    }

    /** Ajustes por juego: se guardan con prefijo game_<rom>_ y los lee el emulador. */
    private void gameSettings(File rom) {
        String p = "game_" + rom.getName() + "_";
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), dp(8));
        Button profileBtn = new Button(this);
        Button skipBtn = new Button(this);
        Button layoutBtn = new Button(this);
        Button audioBtn = new Button(this);
        Button smoothBtn = new Button(this);
        Button clearBtn = new Button(this);
        clearBtn.setText("Usar ajustes generales (borrar los de este juego)");
        Runnable refreshLabels = () -> {
            profileBtn.setText("Perfil: " + new String[]{"Rendimiento", "Equilibrado", "Calidad"}
                    [prefs.getInt(p + "profile", prefs.getInt("profile", 0))]);
            int fs = prefs.getInt(p + "frameskip", prefs.getInt("frameskip", -1));
            skipBtn.setText("Frameskip: " + (fs < 0 ? "Automático" : fs == 0 ? "Sin saltos" : fs));
            layoutBtn.setText("Pantallas: " + (prefs.getInt(p + "layout", 0) == 0
                    ? "Arriba / Abajo" : "Abajo / Arriba"));
            audioBtn.setText("Audio: " + (prefs.getBoolean(p + "audio",
                    prefs.getBoolean("audio", true)) ? "Activado" : "Silencio"));
            smoothBtn.setText("Pantalla: " + (prefs.getBoolean(p + "smooth",
                    prefs.getBoolean("smooth", false)) ? "Suave" : "Píxel nítido"));
        };
        refreshLabels.run();
        profileBtn.setOnClickListener(v -> {
            int cur = prefs.getInt(p + "profile", prefs.getInt("profile", 0));
            prefs.edit().putInt(p + "profile", (cur + 1) % 3).apply(); refreshLabels.run();
        });
        skipBtn.setOnClickListener(v -> {
            int cur = prefs.getInt(p + "frameskip", prefs.getInt("frameskip", -1)) + 1;
            if (cur > 3) cur = -1;
            prefs.edit().putInt(p + "frameskip", cur).apply(); refreshLabels.run();
        });
        layoutBtn.setOnClickListener(v -> {
            int cur = prefs.getInt(p + "layout", 0);
            prefs.edit().putInt(p + "layout", cur == 0 ? 1 : 0).apply(); refreshLabels.run();
        });
        audioBtn.setOnClickListener(v -> {
            boolean cur = prefs.getBoolean(p + "audio", prefs.getBoolean("audio", true));
            prefs.edit().putBoolean(p + "audio", !cur).apply(); refreshLabels.run();
        });
        smoothBtn.setOnClickListener(v -> {
            boolean cur = prefs.getBoolean(p + "smooth", prefs.getBoolean("smooth", false));
            prefs.edit().putBoolean(p + "smooth", !cur).apply(); refreshLabels.run();
        });
        clearBtn.setOnClickListener(v -> {
            SharedPreferences.Editor e = prefs.edit();
            for (String k : new String[]{"profile", "frameskip", "layout", "audio", "smooth"})
                e.remove(p + k);
            e.apply(); refreshLabels.run(); toast("Ajustes del juego borrados");
        });
        box.addView(profileBtn); box.addView(skipBtn); box.addView(layoutBtn);
        box.addView(audioBtn); box.addView(smoothBtn); box.addView(clearBtn);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        new AlertDialog.Builder(this)
                .setTitle("⚙ " + baseNameOf(rom).replace('_', ' '))
                .setView(scroll)
                .setPositiveButton("Listo", null)
                .show();
    }

    private void gameInfo(File rom) {
        String base = baseNameOf(rom);
        File sav = new File(new File(getFilesDir(), "saves"), base + ".sav");
        File states = new File(getFilesDir(), "states");
        int stateCount = 0;
        for (int i = 1; i <= 3; i++)
            if (new File(states, base + ".state" + i).exists()) stateCount++;
        String code = "";
        try (RandomAccessFile raf = new RandomAccessFile(rom, "r")) {
            byte[] head = new byte[16];
            raf.readFully(head);
            String title = new String(head, 0, 12, "US-ASCII").trim();
            String gc = new String(head, 12, 4, "US-ASCII").trim();
            code = "\nTítulo interno: " + title + "\nCódigo de juego: " + gc;
        } catch (Exception ignored) {}
        new AlertDialog.Builder(this)
                .setTitle(base.replace('_', ' '))
                .setMessage("Archivo: " + rom.getName()
                        + "\nTamaño: " + (rom.length() / 1024 / 1024) + " MB" + code
                        + "\nPartida guardada: " + (sav.exists()
                            ? (sav.length() / 1024) + " KB" : "todavía no")
                        + "\nEstados guardados: " + stateCount + " de 3")
                .setPositiveButton("Cerrar", null)
                .show();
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
        try (RandomAccessFile raf = new RandomAccessFile(rom, "r")) {
            raf.seek(0x68);
            long banner = raf.read() | (raf.read() << 8) | (raf.read() << 16)
                    | ((long) raf.read() << 24);
            if (banner <= 0 || banner + 0x240 > raf.length()) return null;
            raf.seek(banner + 0x20);
            byte[] icon = new byte[512];
            raf.readFully(icon);
            raf.seek(banner + 0x220);
            int[] palette = new int[16];
            for (int i = 0; i < 16; i++) {
                int c = raf.read() | (raf.read() << 8); // BGR555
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
            // Fondo naranja oscuro detrás del icono transparente + escala nítida.
            Bitmap big = Bitmap.createBitmap(256, 192, Bitmap.Config.ARGB_8888);
            android.graphics.Canvas cv = new android.graphics.Canvas(big);
            cv.drawColor(Color.rgb(58, 36, 18));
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
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (req == 2 && pendingCoverRom != null) {
            final String romName = pendingCoverRom;
            pendingCoverRom = null;
            new Thread(() -> {
                String msg;
                try {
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
                    File tmp = new File(out.getAbsolutePath() + ".tmp");
                    try (FileOutputStream os = new FileOutputStream(tmp)) {
                        bmp.compress(Bitmap.CompressFormat.PNG, 100, os);
                    }
                    bmp.recycle();
                    if (!tmp.renameTo(out)) { tmp.delete(); throw new IOException("rename"); }
                    coverCache.evictAll();
                    msg = "Portada cambiada";
                } catch (Exception e) {
                    msg = "No se pudo poner la portada";
                }
                final String m = msg;
                runOnUiThread(() -> { toast(m); refresh(); });
            }, "cover").start();
            return;
        }
        if (req != 1) return;
        String name = "juego.nds";
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0 && c.getString(idx) != null) name = c.getString(idx);
            }
        } catch (Exception ignored) {}
        String lower = name.toLowerCase();
        if (!lower.endsWith(".nds") && !lower.endsWith(".zip") && !lower.endsWith(".rar")) {
            toast("Ese archivo no es .nds, .zip ni .rar");
            return;
        }
        final String fileName = name;
        toast(lower.endsWith(".nds") ? "Copiando ROM…" : "Descomprimiendo " + fileName + "…");
        new Thread(() -> {
            String msg;
            try {
                List<String> added = importRom(uri, fileName);
                msg = added.size() == 1
                        ? "ROM agregada: " + added.get(0)
                        : "ROMs agregadas (" + added.size() + "): " + String.join(", ", added);
            } catch (Exception e) {
                msg = "No se pudo importar: " + friendlyError(e, fileName);
            }
            final String m = msg;
            runOnUiThread(() -> { toast(m); refresh(); });
        }, "import-rom").start();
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
        if (s.contains("contraseña") || s.toLowerCase().contains("password")
                || s.toLowerCase().contains("encrypted")) {
            return "el archivo tiene contraseña; descomprímelo antes o quítale la clave";
        }
        if (s.contains("sin .nds")) return s;
        if (fileName.toLowerCase().endsWith(".rar")) {
            return "RAR no legible (" + e.getClass().getSimpleName()
                    + "); prueba con el .nds suelto o en .zip";
        }
        return s.equals("null") ? e.getClass().getSimpleName() : s;
    }

    /** Importa .nds suelto o todas las .nds dentro de un .zip/.rar. */
    private List<String> importRom(Uri uri, String name) throws Exception {
        String lower = name.toLowerCase();
        if (lower.endsWith(".nds")) {
            File out = destFile(name);
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) throw new IOException("no se pudo abrir el archivo");
                copyCapped(in, out, MAX_ROM_BYTES, 512);
            }
            return Arrays.asList(out.getName());
        }
        if (lower.endsWith(".zip")) return importZip(uri);
        return importRar(uri, name);
    }

    private List<String> importZip(Uri uri) throws Exception {
        List<String> added = new ArrayList<>();
        java.util.Set<String> usedNames = new java.util.HashSet<>();
        long total = 0;
        try (InputStream raw = getContentResolver().openInputStream(uri);
             ZipInputStream zin = new ZipInputStream(raw)) {
            ZipEntry entry;
            while ((entry = zin.getNextEntry()) != null) {
                String entryName = entry.getName();
                if (entry.isDirectory() || !entryName.toLowerCase().endsWith(".nds")) continue;
                if (entry.getSize() > MAX_ROM_BYTES
                        || (entry.getSize() > 0 && total + entry.getSize() > MAX_TOTAL_BYTES))
                    throw new IOException("archivo demasiado grande (sin .nds válida)");
                File out = destFileUnique(baseName(entryName), usedNames);
                long n = copyCapped(zin, out, MAX_ROM_BYTES, 512);
                total += n;
                if (total > MAX_TOTAL_BYTES)
                    throw new IOException("archivo demasiado grande (sin .nds válida)");
                added.add(out.getName());
            }
        }
        if (added.isEmpty()) throw new IOException("el .zip no trae ninguna .nds (sin .nds)");
        return added;
    }

    private List<String> importRar(Uri uri, String name) throws Exception {
        // junrar necesita el archivo en disco para buscar dentro del RAR.
        File tmp = new File(getCacheDir(), "import-" + System.currentTimeMillis() + ".rar");
        try {
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                copyCapped(in, tmp, MAX_TOTAL_BYTES);
            }
            List<String> added = new ArrayList<>();
            java.util.Set<String> usedNames = new java.util.HashSet<>();
            long total = 0;
            ArchiveOptions opts = ArchiveOptions.builder()
                    .maxDictionarySize(512L * 1024 * 1024)
                    .build();
            try (Archive archive = new Archive(tmp, opts)) {
                if (archive.isPasswordProtected()) {
                    throw new IOException("el RAR tiene contraseña");
                }
                for (FileHeader header : archive.getFileHeaders()) {
                    String entryName = header.getFileName();
                    if (header.isDirectory() || entryName == null
                            || !entryName.toLowerCase().endsWith(".nds")) continue;
                    if (header.isEncrypted()) throw new IOException("el RAR tiene contraseña");
                    if (header.getFullUnpackSize() > MAX_ROM_BYTES
                            || total + header.getFullUnpackSize() > MAX_TOTAL_BYTES) {
                        throw new IOException("la .nds del RAR es demasiado grande (sin .nds válida)");
                    }
                    File out = destFileUnique(baseName(entryName.replace('\\', '/')), usedNames);
                    File tmpOut = new File(out.getAbsolutePath() + ".tmp");
                    try (OutputStream os = new FileOutputStream(tmpOut)) {
                        archive.extractFile(header, os);
                    } catch (Exception e) {
                        tmpOut.delete();
                        throw e;
                    }
                    if (tmpOut.length() < 512) {
                        tmpOut.delete();
                        throw new IOException("la .nds del RAR está vacía o dañada (sin .nds válida)");
                    }
                    if (!tmpOut.renameTo(out)) {
                        tmpOut.delete();
                        throw new IOException("no se pudo guardar la ROM");
                    }
                    total += out.length();
                    added.add(out.getName());
                }
            }
            if (added.isEmpty()) throw new IOException("el .rar no trae ninguna .nds (sin .nds)");
            return added;
        } finally {
            tmp.delete();
        }
    }

    private String baseName(String path) {
        int slash = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        return slash >= 0 ? path.substring(slash + 1) : path;
    }

    private File destFile(String name) {
        String clean = baseName(name).replaceAll("[^A-Za-z0-9._-]", "_");
        if (!clean.toLowerCase().endsWith(".nds")) clean += ".nds";
        return new File(romsDir, clean);
    }

    // Dentro de un mismo .zip/.rar, dos ROMs con el mismo nombre ya no se
    // pisan entre sí: la segunda entra como «nombre (2).nds».
    private File destFileUnique(String name, java.util.Set<String> usedNames) {
        File out = destFile(name);
        if (usedNames.add(out.getName().toLowerCase(Locale.ROOT))) return out;
        String base = baseNameOf(out);
        for (int i = 2; ; i++) {
            File cand = new File(romsDir, base + "_(" + i + ").nds");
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
        File tmp = new File(out.getAbsolutePath() + ".tmp");
        long total = 0;
        try (FileOutputStream os = new FileOutputStream(tmp)) {
            byte[] buf = new byte[131072];
            int n;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > cap) throw new IOException("archivo demasiado grande");
                os.write(buf, 0, n);
            }
            os.getFD().sync();
        } catch (IOException e) {
            tmp.delete();
            throw e;
        }
        if (total < minBytes) {
            tmp.delete();
            throw new IOException("la .nds está vacía o dañada (sin .nds válida)");
        }
        if (!tmp.renameTo(out)) {
            tmp.delete();
            throw new IOException("no se pudo guardar el archivo");
        }
        return total;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
