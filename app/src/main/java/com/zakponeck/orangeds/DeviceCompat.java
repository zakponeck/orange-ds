package com.zakponeck.orangeds;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Build;
import android.system.Os;
import android.system.OsConstants;

import java.util.Locale;

// Orange DS v2.7: compatibilidad por arquitectura/celular.
// JIT melonDS solo existe en 64 bits (arm64-v8a y x86_64); en
// armeabi-v7a/x86 el núcleo corre con intérprete, más lento pero
// instalable en celulares/tablets/TV de 32 bits.
// v2.10: ABI efectiva = la primera soportada por el equipo que el APK
// universal realmente trae (no solo la primaria: un equipo puede listar
// primero una ABI que no empaquetamos y aun así instalar la de 64 bits
// con JIT), tamaño de página del sistema (equipos Android 15+ de 16 KB;
// las .so de 64 bits van alineadas a 16 KB desde esta versión) y caché
// de RAM/núcleos/gama para no consultar ActivityManager en cada refresco
// de Ajustes ni en cada carga de preferencias.
final class DeviceCompat {
    private DeviceCompat() {}

    // Arquitecturas incluidas en el APK universal (ver build.sh).
    private static final String[] SHIPPED_ABIS =
            {"arm64-v8a", "armeabi-v7a", "x86_64", "x86"};

    private static volatile long cachedTotalRamMb = -1;
    private static volatile boolean cachedLowRam;
    private static volatile boolean lowRamKnown;
    private static volatile int cachedCores;
    private static volatile long cachedPageSizeKb = -1;

    static String primaryAbi() {
        String[] abis = Build.SUPPORTED_ABIS;
        return abis != null && abis.length > 0 ? abis[0] : "desconocida";
    }

    // ABI que Android elige de este APK: la primera de SUPPORTED_ABIS
    // que sí viene empaquetada. Si ninguna coincide (no debería poder
    // instalarse), se devuelve la primaria para el mensaje de error.
    static String effectiveAbi() {
        String[] abis = Build.SUPPORTED_ABIS;
        if (abis != null) {
            for (String abi : abis) {
                for (String shipped : SHIPPED_ABIS) {
                    if (shipped.equals(abi)) return abi;
                }
            }
        }
        return primaryAbi();
    }

    static boolean is64Bit() {
        return Build.SUPPORTED_64_BIT_ABIS != null
                && Build.SUPPORTED_64_BIT_ABIS.length > 0;
    }

    static boolean jitAvailable() {
        String abi = effectiveAbi();
        return "arm64-v8a".equals(abi) || "x86_64".equals(abi);
    }

    // Tamaño de página del kernel en KB (4 en casi todo; 16 en equipos
    // Android 15+ configurados así). 0 si no se puede leer.
    static long pageSizeKb() {
        long cached = cachedPageSizeKb;
        if (cached >= 0) return cached;
        long kb = 0;
        try {
            long bytes = Os.sysconf(OsConstants._SC_PAGESIZE);
            if (bytes > 0) kb = bytes / 1024;
        } catch (Exception ignored) {
        }
        cachedPageSizeKb = kb;
        return kb;
    }

    private static ActivityManager.MemoryInfo memoryInfo(Context ctx) {
        try {
            ActivityManager am = (ActivityManager)
                    ctx.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return null;
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            return mi;
        } catch (Exception e) {
            return null;
        }
    }

    static boolean lowRam(Context ctx) {
        if (lowRamKnown) return cachedLowRam;
        boolean low = false;
        try {
            ActivityManager am = (ActivityManager)
                    ctx.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null && am.isLowRamDevice()) {
                low = true;
            } else {
                ActivityManager.MemoryInfo mi = memoryInfo(ctx);
                low = mi != null && mi.totalMem > 0
                        && mi.totalMem < 2_500_000_000L;
            }
        } catch (Exception ignored) {
        }
        cachedLowRam = low;
        lowRamKnown = true;
        return low;
    }

    static long totalRamMb(Context ctx) {
        long cached = cachedTotalRamMb;
        if (cached >= 0) return cached;
        ActivityManager.MemoryInfo mi = memoryInfo(ctx);
        long mb = mi == null ? 0 : mi.totalMem / (1024 * 1024);
        cachedTotalRamMb = mb;
        return mb;
    }

    static int cores() {
        int cached = cachedCores;
        if (cached > 0) return cached;
        int n = Math.max(1, Runtime.getRuntime().availableProcessors());
        cachedCores = n;
        return n;
    }

    // Gama estimada solo para defaults seguros (no bloquea nada):
    // baja = 32 bits, RAM baja o pocos núcleos.
    static String tierLabel(Context ctx) {
        if (!jitAvailable() || lowRam(ctx) || cores() <= 4) return "baja";
        if (totalRamMb(ctx) >= 6000 && cores() >= 8) return "alta";
        return "media";
    }

    static boolean lowTier(Context ctx) {
        return "baja".equals(tierLabel(ctx));
    }

    static String summary(Context ctx) {
        long pageKb = pageSizeKb();
        return String.format(Locale.US,
                "%s · Android %s · %d núcleos · RAM %d MB · gama %s · %s%s",
                effectiveAbi(), Build.VERSION.RELEASE, cores(),
                totalRamMb(ctx), tierLabel(ctx),
                jitAvailable() ? "JIT 64 bits" : "intérprete 32 bits (sin JIT)",
                pageKb > 0 ? " · página " + pageKb + " KB" : "");
    }
}
