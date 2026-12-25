package com.zakponeck.orangeds;

/** Resolución de PRESENTACIÓN (v2.30). Lógica pura, sin Android, para
 *  probarla en JVM (tests/PresentationModeTest.java).
 *
 *  Honesto: melonDS sigue dibujando en software 1x (256x192 por
 *  pantalla, cuadro completo 256x384 con ambas). Su renderer OpenGL
 *  interno pide GL core 3.1/GLSL 140 de escritorio y Android trae
 *  OpenGL ES, así que NO hay resolución interna 2x/3x en Android.
 *  Original/480p/720p/1080p solo reescalan ese cuadro ya dibujado
 *  con suavizado bilineal antes de mostrarlo (Canvas: bitmap
 *  intermedio reutilizado; GPU: filtrado lineal en shader/textura):
 *  no es render interno HD, no crea detalle nuevo y 1080p mueve más
 *  píxeles por fotograma y gasta más batería que 720p/480p.
 *  Original muestra el cuadro nativo sin suavizar por este selector
 *  (el Filtro de imagen sigue mandando aparte). */
public final class PresentationMode {
    private PresentationMode() {}

    /** Preferencia general (biblioteca). Por juego se guarda con el
     *  prefijo game_<rom>_ y -1 = usar la general. */
    public static final String PREF_KEY = "presentation_mode";
    /** Por defecto Original: conserva el aspecto de v2.29 sin imponer
     *  el gasto de reescalar. */
    public static final int DEFAULT = 0;
    public static final String[] NAMES = {
            "Original · píxel perfecto", "480p suave",
            "720p suave", "1080p suave"};
    public static final String[] LABELS = {
            "Original · píxel perfecto (sin suavizar por este selector)",
            "480p suave (bilineal · ahorra batería)",
            "720p suave (bilineal · recomendado)",
            "1080p suave (bilineal · más batería)"};
    public static final int[] HEIGHTS = {0, 480, 720, 1080};
    public static final String NOTE =
            "La DS se sigue dibujando en interno 1x (256x192 por "
            + "pantalla); 480p/720p/1080p solo suavizan la presentación "
            + "(bilineal), no es render interno 2x/3x ni HD. "
            + "1080p gasta más batería.";

    public static int clamp(int mode) {
        return Math.max(0, Math.min(NAMES.length - 1, mode));
    }

    public static int targetHeight(int mode) {
        return HEIGHTS[clamp(mode)];
    }

    private static long pack(int w, int h) {
        return ((long) w << 32) | (h & 0xffffffffL);
    }

    public static int widthOf(long packed) { return (int) (packed >> 32); }
    public static int heightOf(long packed) { return (int) packed; }

    /** Tamaño del cuadro intermedio de presentación, con el ancho
     *  proporcional al cuadro nativo (sin deformar). Devuelve 0 si no
     *  hace falta intermedio: modo Original, datos inválidos, o el
     *  cuadro nativo ya alcanza/supera el alto destino (bajarlo y
     *  volver a subirlo perdería detalle). Para el cuadro DS completo
     *  256x384: 480p = 320x480, 720p = 480x720, 1080p = 720x1080. */
    public static long scaledSize(int frameW, int frameH, int mode) {
        int target = targetHeight(mode);
        if (frameW <= 0 || frameH <= 0 || target <= 0 || frameH >= target)
            return 0;
        int w = Math.max(1, Math.round(target * (float) frameW / frameH));
        return pack(w, target);
    }
}
