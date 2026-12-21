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

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Arrays;

public class MainActivity extends Activity {
    private LinearLayout list;
    private File romsDir;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        romsDir = new File(getFilesDir(), "roms");
        romsDir.mkdirs();
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(24, 16, 10));
        root.setPadding(40, 48, 40, 40);

        TextView title = new TextView(this);
        title.setText("🍊 Orange DS v0.2");
        title.setTextColor(Color.rgb(255, 150, 40));
        title.setTextSize(26);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("Núcleo melonDS (GPL-3.0), JIT + renderer por hilos, resolución 1x, "
                + "color y audio corregidos, FPS visibles y frameskip automático. "
                + "Sin juegos ni BIOS incluidos: agrega tu ROM .nds y juega. "
                + "En el juego, ⚙ abre perfil, frameskip, audio y pantalla.");
        sub.setTextColor(Color.rgb(230, 220, 210));
        sub.setTextSize(15);
        sub.setPadding(0, 16, 0, 24);
        root.addView(sub);

        Button add = new Button(this);
        add.setText("➕ Agregar ROM .nds");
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
            empty.setText("Todavía no hay ROMs. Toca «Agregar ROM .nds».");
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
        if (!name.toLowerCase().endsWith(".nds")) {
            toast("Ese archivo no es .nds");
            return;
        }
        File out = new File(romsDir, name.replaceAll("[^A-Za-z0-9._-]", "_"));
        try (InputStream in = getContentResolver().openInputStream(uri);
             FileOutputStream os = new FileOutputStream(out)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
            toast("ROM agregada: " + out.getName());
            refresh();
        } catch (Exception e) {
            toast("No se pudo copiar la ROM");
        }
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
