package com.zakponeck.orangeds;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Build;

import java.util.Locale;

// Orange DS v2.7: compatibilidad por arquitectura/celular.
// JIT melonDS solo existe en 64 bits (arm64-v8a y x86_64); en
// armeabi-v7a/x86 el núcleo corre con intérprete, más lento pero
// instalable en celulares/tablets/TV de 32 bits.
final class DeviceCompat {
    private DeviceCompat() {}

    static String primaryAbi() {
        String[] abis = Build.SUPPORTED_ABIS;
        return abis != null && abis.length > 0 ? abis[0] : "desconocida";
    }

    static boolean is64Bit() {
        return Build.SUPPORTED_64_BIT_ABIS != null
                && Build.SUPPORTED_64_BIT_ABIS.length > 0;
    }

    static boolean jitAvailable() {
        String abi = primaryAbi();
        return "arm64-v8a".equals(abi) || "x86_64".equals(abi);
    }

    static boolean lowRam(Context ctx) {
        try {
            ActivityManager am = (ActivityManager)
                    ctx.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return false;
            if (am.isLowRamDevice()) return true;
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            return mi.totalMem > 0 && mi.totalMem < 2_500_000_000L;
        } catch (Exception e) {
            return false;
        }
    }

    static long totalRamMb(Context ctx) {
        try {
            ActivityManager am = (ActivityManager)
                    ctx.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return 0;
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            return mi.totalMem / (1024 * 1024);
        } catch (Exception e) {
            return 0;
        }
    }

    static int cores() {
        return Math.max(1, Runtime.getRuntime().availableProcessors());
    }

    // Gama estimada solo para defaults seguros (no bloquea nada):
    // baja = 32 bits, RAM baja o pocos núcleos.
    static String tierLabel(Context ctx) {
        if (!is64Bit() || lowRam(ctx) || cores() <= 4) return "baja";
        if (totalRamMb(ctx) >= 6000 && cores() >= 8) return "alta";
        return "media";
    }

    static String summary(Context ctx) {
        return String.format(Locale.US,
                "%s · Android %s · %d núcleos · RAM %d MB · gama %s · %s",
                primaryAbi(), Build.VERSION.RELEASE, cores(),
                totalRamMb(ctx), tierLabel(ctx),
                jitAvailable() ? "JIT 64 bits" : "intérprete 32 bits (sin JIT)");
    }
}
