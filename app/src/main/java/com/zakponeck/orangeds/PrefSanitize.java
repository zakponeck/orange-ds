package com.zakponeck.orangeds;

/**
 * Saneado de preferencias restauradas (v2.32): posiciones de controles y
 * pantallas guardadas como float. Un valor NaN/Infinito o enorme (respaldo
 * de otro equipo, dato corrupto) dejaba el control o la pantalla fuera de
 * la vista sin forma de recuperarlo tocando. Lógica pura, sin Android,
 * para probarla en JVM.
 */
final class PrefSanitize {
    /** Tope de desplazamiento en px: más que cualquier pantalla real. */
    static final float MAX_OFFSET_PX = 4000f;

    private PrefSanitize() {}

    /** Desplazamiento finito y acotado; NaN/Infinito vuelve a 0. */
    static float clampOffset(float value) {
        if (Float.isNaN(value) || Float.isInfinite(value)) return 0f;
        if (value > MAX_OFFSET_PX) return MAX_OFFSET_PX;
        if (value < -MAX_OFFSET_PX) return -MAX_OFFSET_PX;
        return value;
    }
}
