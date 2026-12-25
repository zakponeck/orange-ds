package com.zakponeck.orangeds;

import android.content.Context;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Lee la ROM DS desde su archivo original. La biblioteca guarda solo una
 * referencia ligera (RomRef); el núcleo melonDS carga por ruta, así que al
 * jugar se materializa UN temporal en caché con el juego elegido y se
 * borra al salir. Nunca se descomprime la biblioteca entera ni se guarda
 * una copia permanente en datos (eso hacía crecer Orange DS a GBs).
 * RAR necesita además un temporal del contenedor solo mientras extrae el
 * juego elegido; se borra enseguida. ZIP/7z se leen por flujo/canal.
 */
final class RomLoader {
    static final long MAX_CONTAINER_BYTES = 1536L * 1024 * 1024;
    private static volatile boolean romTempInUse = false;

    private RomLoader() {}

    private interface Sink {
        void write(byte[] buf, int off, int len) throws Exception;
        long total();
        long crc();
    }

    private static final class FileSink implements Sink {
        private final OutputStream out;
        private final CRC32 crc = new CRC32();
        private long total;
        FileSink(OutputStream out) { this.out = out; }
        public void write(byte[] buf, int off, int len) throws Exception {
            total += len;
            if (total > RomRef.MAX_ROM_BYTES)
                throw new IOException("ROM demasiado grande");
            crc.update(buf, off, len);
            out.write(buf, off, len);
        }
        public long total() { return total; }
        public long crc() { return crc.getValue(); }
    }

    private static final class SliceSink implements Sink {
        private final long offset;
        private final byte[] data;
        private long pos;
        private int filled;
        SliceSink(long offset, int len) {
            this.offset = offset;
            this.data = new byte[len];
        }
        public void write(byte[] buf, int off, int len) {
            long start = pos;
            pos += len;
            long from = Math.max(start, offset);
            long to = Math.min(pos, offset + data.length);
            if (to > from) {
                int src = off + (int) (from - start);
                int dst = (int) (from - offset);
                int n = (int) (to - from);
                System.arraycopy(buf, src, data, dst, n);
                filled = Math.max(filled, dst + n);
            }
        }
        public long total() { return pos; }
        public long crc() { return -1; }
        byte[] result() {
            if (filled < data.length) return null;
            return data;
        }
    }

    private static InputStream open(Context ctx, Uri uri) throws Exception {
        InputStream in = ctx.getContentResolver().openInputStream(uri);
        if (in == null)
            throw new IOException("sin acceso al archivo original; "
                    + "vuelve a agregarlo o escanea su carpeta");
        return in;
    }

    private static void pump(InputStream in, Sink sink) throws Exception {
        byte[] buf = new byte[131072];
        int zero = 0;
        int n;
        while ((n = in.read(buf)) >= 0) {
            if (n == 0) {
                if (++zero > 1000) throw new IOException("lectura detenida");
                continue;
            }
            zero = 0;
            sink.write(buf, 0, n);
        }
    }

    private static boolean entryMatches(String entry, String wanted) {
        return entry != null && (entry.equals(wanted)
                || RomRef.baseName(entry.replace('\\', '/'))
                        .equalsIgnoreCase(RomRef.baseName(wanted)));
    }

    /** Vuelca el juego referenciado al sink. Devuelve bytes escritos. */
    private static long dump(Context ctx, RomRef ref, Sink sink) throws Exception {
        Uri source = Uri.parse(ref.source);
        switch (ref.kind) {
            case "zip": {
                try (InputStream raw = open(ctx, source);
                     ZipInputStream zip = new ZipInputStream(raw)) {
                    ZipEntry entry;
                    while ((entry = zip.getNextEntry()) != null) {
                        if (entry.isDirectory()
                                || !entryMatches(entry.getName(), ref.entry))
                            continue;
                        if (entry.getSize() > RomRef.MAX_ROM_BYTES)
                            throw new IOException("ROM demasiado grande en el ZIP");
                        pump(zip, sink);
                        return sink.total();
                    }
                }
                throw new IOException("no se encontró el juego dentro del ZIP original");
            }
            case "7z": {
                ParcelFileDescriptor pfd =
                        ctx.getContentResolver().openFileDescriptor(source, "r");
                if (pfd == null)
                    throw new IOException("sin acceso al archivo original; "
                            + "vuelve a agregarlo o escanea su carpeta");
                try (ParcelFileDescriptor closeMe = pfd;
                     FileInputStream in = new FileInputStream(pfd.getFileDescriptor());
                     org.apache.commons.compress.archivers.sevenz.SevenZFile seven =
                             new org.apache.commons.compress.archivers.sevenz.SevenZFile(
                                     in.getChannel())) {
                    org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry entry;
                    while ((entry = seven.getNextEntry()) != null) {
                        if (entry.isDirectory()
                                || !entryMatches(entry.getName(), ref.entry))
                            continue;
                        if (entry.getSize() > RomRef.MAX_ROM_BYTES)
                            throw new IOException("ROM demasiado grande en el 7z");
                        try (InputStream entryIn = seven.getInputStream(entry)) {
                            pump(entryIn, sink);
                        }
                        return sink.total();
                    }
                } catch (LinkageError e) {
                    throw new IOException("el soporte .7z está incompleto en esta "
                            + "compilación; usa .zip o la ROM suelta");
                }
                throw new IOException("no se encontró el juego dentro del 7z original");
            }
            case "rar": {
                File tmp = copyContainerToCache(ctx, source, ".rar");
                try {
                    com.github.junrar.ArchiveOptions opts =
                            com.github.junrar.ArchiveOptions.builder()
                                    .maxDictionarySize(512L * 1024 * 1024).build();
                    try (com.github.junrar.Archive rar =
                                 new com.github.junrar.Archive(tmp, opts)) {
                        if (rar.isPasswordProtected())
                            throw new IOException("el RAR tiene contraseña");
                        for (com.github.junrar.rarfile.FileHeader header
                                : rar.getFileHeaders()) {
                            if (header.isDirectory() || header.isEncrypted()
                                    || !entryMatches(header.getFileName(), ref.entry))
                                continue;
                            if (header.getFullUnpackSize() > RomRef.MAX_ROM_BYTES)
                                throw new IOException("ROM demasiado grande en el RAR");
                            rar.extractFile(header, new OutputStream() {
                                @Override public void write(int b) throws IOException {
                                    try { sink.write(new byte[]{(byte) b}, 0, 1); }
                                    catch (IOException e) { throw e; }
                                    catch (Exception e) { throw new IOException(e); }
                                }
                                @Override public void write(byte[] b, int off, int len)
                                        throws IOException {
                                    try { sink.write(b, off, len); }
                                    catch (IOException e) { throw e; }
                                    catch (Exception e) { throw new IOException(e); }
                                }
                            });
                            return sink.total();
                        }
                    }
                } finally {
                    tmp.delete();
                }
                throw new IOException("no se encontró el juego dentro del RAR original");
            }
            default: {
                try (InputStream in = open(ctx, source)) {
                    pump(in, sink);
                }
                return sink.total();
            }
        }
    }

    private static File copyContainerToCache(Context ctx, Uri source, String suffix)
            throws Exception {
        File tmp = File.createTempFile("orange-archive", suffix, ctx.getCacheDir());
        try (InputStream in = open(ctx, source);
             FileOutputStream out = new FileOutputStream(tmp)) {
            byte[] buf = new byte[131072];
            long total = 0;
            int n;
            while ((n = in.read(buf)) >= 0) {
                if (n == 0) continue;
                total += n;
                if (total > MAX_CONTAINER_BYTES) {
                    tmp.delete();
                    throw new IOException("archivo demasiado grande");
                }
                out.write(buf, 0, n);
            }
            out.getFD().sync();
        } catch (Exception e) {
            tmp.delete();
            throw e;
        }
        return tmp;
    }

    /**
     * Ruta física para el núcleo: la copia interna antigua se usa tal cual;
     * una referencia se materializa como UN temporal en caché (borrado al
     * salir con releaseTemp y en la limpieza de la biblioteca).
     */
    static File materializeTemp(Context ctx, File rom) throws Exception {
        RomRef ref = RomRef.read(rom);
        if (ref == null) return rom;
        // ROM suelta accesible por ruta real: se lee en sitio, sin temporal.
        if ("raw".equals(ref.kind)) {
            Uri source = Uri.parse(ref.source);
            if ("file".equals(source.getScheme()) && source.getPath() != null) {
                File original = new File(source.getPath());
                if (original.isFile() && original.length() > 0) return original;
            }
        }
        File dir = new File(ctx.getCacheDir(), "romtemp");
        dir.mkdirs();
        // Máximo un juego temporal: fuera cualquier resto anterior.
        File[] old = dir.listFiles();
        if (old != null) for (File f : old) f.delete();
        File dst = new File(dir, rom.getName());
        File tmp = new File(dir, rom.getName() + ".tmp-" + System.nanoTime());
        try {
            FileSink sink;
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                sink = new FileSink(out);
                dump(ctx, ref, sink);
                out.getFD().sync();
            }
            if (sink.total() < 512)
                throw new IOException("la ROM está vacía o dañada");
            if (ref.size > 0 && sink.total() != ref.size)
                throw new IOException("el archivo original cambió de tamaño; "
                        + "vuelve a agregarlo");
            if (ref.crc >= 0 && sink.crc() != ref.crc)
                throw new IOException("el archivo original no coincide (CRC); "
                        + "vuelve a agregarlo");
            if (!tmp.renameTo(dst) || dst.length() != sink.total())
                throw new IOException("no se pudo preparar el juego en caché");
            romTempInUse = true;
            return dst;
        } catch (Exception e) {
            tmp.delete();
            dst.delete();
            throw e;
        }
    }

    /** Borra el temporal de juego al salir; nunca toca el original. */
    static void releaseTemp(File file) {
        if (file == null) return;
        String path = file.getAbsolutePath();
        if (path.contains("/cache/romtemp/") || path.contains("\\cache\\romtemp\\")) {
            file.delete();
            romTempInUse = false;
        }
    }

    /** Lee un tramo de la ROM (cabecera/icono) sin materializarla entera. */
    static byte[] readSlice(Context ctx, File rom, long offset, int len) {
        if (len <= 0) return null;
        RomRef ref = RomRef.read(rom);
        try {
            if (ref == null) {
                try (RandomAccessFile raf = new RandomAccessFile(rom, "r")) {
                    if (offset < 0 || offset + len > raf.length()) return null;
                    byte[] data = new byte[len];
                    raf.seek(offset);
                    raf.readFully(data);
                    return data;
                }
            }
            if (ref.size > 0 && offset + len > ref.size) return null;
            SliceSink sink = new SliceSink(offset, len);
            dump(ctx, ref, sink);
            return sink.result();
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Limpieza de temporales viejos (juego en caché, contenedores de
     * importación v2.26 y staging abandonado). No toca partidas, estados,
     * portadas ni originales. Si un juego está en curso, su temporal se
     * respeta hasta salir.
     */
    static long cleanupTemps(Context ctx) {
        long freed = 0;
        File cache = ctx.getCacheDir();
        File[] files = cache == null ? null : cache.listFiles();
        if (files != null) for (File f : files) {
            String n = f.getName();
            if (f.isDirectory() && n.equals("romtemp")) {
                if (!romTempInUse) freed += deleteRec(f);
            } else if (n.startsWith("orange-archive")
                    || n.startsWith("import-")) {
                long len = f.length();
                if (f.delete()) freed += len;
            }
        }
        File filesDir = ctx.getFilesDir();
        File[] internal = filesDir == null ? null : filesDir.listFiles();
        if (internal != null) for (File f : internal) {
            String n = f.getName();
            if (f.isDirectory() && n.startsWith("staging-"))
                freed += deleteRec(f);
        }
        return freed;
    }

    private static long deleteRec(File f) {
        long freed = 0;
        File[] children = f.listFiles();
        if (children != null) for (File c : children) freed += deleteRec(c);
        long len = f.isFile() ? f.length() : 0;
        if (f.delete()) freed += len;
        return freed;
    }
}
