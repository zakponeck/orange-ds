package com.zakponeck.orangeds;

import android.graphics.Bitmap;

import java.nio.ByteBuffer;

// Puente JNI hacia orange_ds_bridge.c (libretro/melonDS, software 1x).
// Botones: 0 B, 1 Y, 2 Select, 3 Start, 4-7 cruceta, 8 A, 9 X, 10 L,
// 11 R, 12 micrófono (L2), 13 swap pantallas (R2), 14 tapa (L3),
// 15 touch joystick (R3).
public final class Native {
    static { System.loadLibrary("orangeds"); }
    private Native() {}
    public static native boolean loadCore(String corePath, String sysDir, String saveDir);
    public static native boolean loadGame(String romPath);
    /** DS en slot 1 + GBA en slot 2; sin GBA válida cae a loadGame. */
    public static native boolean loadGameSpecial(String romPath, String gbaPath);
    public static native void runFrame();
    public static native int copyFrame(ByteBuffer buffer);
    public static native int copyFrameToBitmap(Bitmap bitmap);
    public static native void setSkipVideo(boolean skip);
    public static native int getSampleRate();
    public static native double getFps();
    public static native int drainAudio(short[] out);
    public static native void setButton(int id, boolean pressed);
    public static native void setTouch(boolean pressed, int x, int y);
    /** Analógico derecho (-32767..32767); el núcleo lo usa en modo Joystick. */
    public static native void setAnalogRight(int x, int y);
    public static native void setAnalogLeft(int x, int y);
    public static native void reset();
    public static native byte[] getSaveRam();
    public static native void setSaveRam(byte[] data);
    public static native void unload();
    public static native void setOption(String key, String value);
    public static native int serializeSize();
    public static native byte[] serializeState();
    public static native boolean unserializeState(byte[] data);
    public static native void cheatReset();
    /**
     * Truco Action Replay validado en el bridge (pares hex de 8 dígitos,
     * máx. 128 palabras, buffer con padding). false = código inválido.
     * El núcleo lo ejecuta al instante; hay que reaplicarlo cada frame.
     */
    public static native boolean cheatSet(int index, boolean enabled, String code);
    /**
     * Sala multijugador Orange DS. mode: 0 legacy broadcast, 1 sala LAN,
     * 2 anfitrión/relay, 3 invitado unicast a peerIp. Hashes hex de 8
     * dígitos; el núcleo filtra paquetes NiFi de otra sala/contraseña.
     */
    public static native void setMultiplayerRoom(String roomHash, String passHash,
                                                 int mode, String peerIp);
}
