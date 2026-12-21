package com.zakponeck.orangeds;

import android.graphics.Bitmap;

import java.nio.ByteBuffer;

public final class Native {
    static { System.loadLibrary("orangeds"); }
    private Native() {}
    public static native boolean loadCore(String corePath, String sysDir, String saveDir);
    public static native boolean loadGame(String romPath);
    public static native void runFrame();
    public static native int copyFrame(ByteBuffer buffer);
    public static native int copyFrameToBitmap(Bitmap bitmap);
    public static native void setSkipVideo(boolean skip);
    public static native int getSampleRate();
    public static native double getFps();
    public static native int drainAudio(short[] out);
    public static native void setButton(int id, boolean pressed);
    public static native void setTouch(boolean pressed, int x, int y);
    public static native void reset();
    public static native byte[] getSaveRam();
    public static native void setSaveRam(byte[] data);
    public static native void unload();
    public static native void setOption(String key, String value);
    public static native int serializeSize();
    public static native byte[] serializeState();
    public static native boolean unserializeState(byte[] data);
}
