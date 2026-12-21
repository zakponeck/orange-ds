package com.zakponeck.orangeds;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.github.junrar.Archive;
import com.github.junrar.ArchiveOptions;
import com.github.junrar.rarfile.FileHeader;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class MainActivity extends Activity {
    private LinearLayout list;
    private File romsDir;
    // Una ROM de DS pesa como máximo 512 MB; el tope evita bombas ZIP/RAR.
    private static final long MAX_ROM_BYTES = 1024L * 1024 * 1024;
    private static final long MAX_TOTAL_BYTES = 1536L * 1024 * 1024;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        romsDir = new File(getFilesDir(), "roms");
        romsDir.mkdirs();
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(24, 16, 10));
        root.setPadding(40, 48, 40, 40);

        TextView title = new TextView(this);
        title.setText("🍊 Orange DS v0.3");
        title.setTextColor(Color.rgb(255, 150, 40));
        title.setTextSize(26);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("Núcleo melonDS (GPL-3.0), JIT + renderer por hilos, resolución 1x, "
                + "color y audio corregidos, FPS visibles y frameskip automático. "
                + "Sin juegos ni BIOS incluidos: agrega tu ROM .nds, o un .zip/.rar "
                + "que la contenga, y juega. "
                + "En el juego, ⚙ abre perfil, frameskip, audio y pantalla.");
        sub.setTextColor(Color.rgb(230, 220, 210));
        sub.setTextSize(15);
        sub.setPadding(0, 16, 0, 24);
        root.addView(sub);

        Button add = new Button(this);
        add.setText("➕ Agregar ROM (.nds, .zip o .rar)");
        add.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            startActivityForResult(i, 1);
        });
        root.addView(add);

        ScrollView scroll = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, 24, 0, 0);
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));

        TextView credit = new TextView(this);
        credit.setText("Núcleo: melonDS de Arisotura y colaboradores (GPL-3.0). "
                + "RAR con junrar (licencia UnRAR). "
                + "Orange DS aporta la interfaz. Código fuente en el repo del proyecto.");
        credit.setTextColor(Color.rgb(170, 160, 150));
        credit.setTextSize(12);
        credit.setGravity(Gravity.CENTER);
        root.addView(credit);

        setContentView(root);
        refresh();
    }

    private void refresh() {
        list.removeAllViews();
        File[] files = romsDir.listFiles((d, n) -> n.toLowerCase().endsWith(".nds"));
        if (files == null || files.length == 0) {
            TextView empty = new TextView(this);
            empty.setText("Todavía no hay ROMs. Toca «Agregar ROM (.nds, .zip o .rar)».");
            empty.setTextColor(Color.rgb(200, 190, 180));
            list.addView(empty);
            return;
        }
        Arrays.sort(files);
        for (File f : files) {
            Button b = new Button(this);
            b.setText("🎮 " + f.getName() + "  (" + (f.length() / 1024 / 1024) + " MB)");
            b.setAllCaps(false);
            b.setOnClickListener(v -> {
                Intent i = new Intent(this, EmulatorActivity.class);
                i.putExtra("rom", f.getAbsolutePath());
                startActivity(i);
            });
            b.setOnLongClickListener(v -> {
                if (f.delete()) { toast("ROM borrada de la biblioteca"); refresh(); }
                return true;
            });
            list.addView(b);
        }
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != 1 || res != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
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
                copyCapped(in, out, MAX_ROM_BYTES);
            }
            return Arrays.asList(out.getName());
        }
        if (lower.endsWith(".zip")) return importZip(uri);
        return importRar(uri, name);
    }

    private List<String> importZip(Uri uri) throws Exception {
        List<String> added = new ArrayList<>();
        long total = 0;
        try (InputStream raw = getContentResolver().openInputStream(uri);
             ZipInputStream zin = new ZipInputStream(raw)) {
            ZipEntry entry;
            while ((entry = zin.getNextEntry()) != null) {
                String entryName = entry.getName();
                if (entry.isDirectory() || !entryName.toLowerCase().endsWith(".nds")) continue;
                File out = destFile(baseName(entryName));
                long n = copyCapped(zin, out, MAX_ROM_BYTES);
                total += n;
                if (total > MAX_TOTAL_BYTES) {
                    out.delete();
                    throw new IOException("archivo demasiado grande (sin .nds válida)");
                }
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
                    if (header.getFullUnpackSize() > MAX_ROM_BYTES) {
                        throw new IOException("la .nds del RAR es demasiado grande (sin .nds válida)");
                    }
                    File out = destFile(baseName(entryName.replace('\\', '/')));
                    try (OutputStream os = new FileOutputStream(out)) {
                        archive.extractFile(header, os);
                    } catch (Exception e) {
                        out.delete();
                        throw e;
                    }
                    total += out.length();
                    if (total > MAX_TOTAL_BYTES) {
                        out.delete();
                        throw new IOException("archivo demasiado grande (sin .nds válida)");
                    }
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

    private long copyCapped(InputStream in, File out, long cap) throws IOException {
        long total = 0;
        try (OutputStream os = new FileOutputStream(out)) {
            byte[] buf = new byte[131072];
            int n;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > cap) {
                    os.close();
                    out.delete();
                    throw new IOException("archivo demasiado grande");
                }
                os.write(buf, 0, n);
            }
        } catch (IOException e) {
            if (out.exists() && total == 0) out.delete();
            throw e;
        }
        return total;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
