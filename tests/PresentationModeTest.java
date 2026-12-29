package com.zakponeck.orangeds;

public class PresentationModeTest {
    static void check(boolean ok, String msg) {
        if (!ok) throw new AssertionError(msg);
    }

    public static void main(String[] a) {
        check(PresentationMode.NAMES.length == 4
                && PresentationMode.LABELS.length == 4
                && PresentationMode.HEIGHTS.length == 4, "cuatro modos");
        check(PresentationMode.DEFAULT == 0
                && PresentationMode.targetHeight(PresentationMode.DEFAULT) == 0,
                "defecto Original");
        check(PresentationMode.clamp(-5) == 0 && PresentationMode.clamp(99) == 3,
                "clamp");
        check(PresentationMode.targetHeight(1) == 480
                && PresentationMode.targetHeight(2) == 720
                && PresentationMode.targetHeight(3) == 1080, "altos destino");

        // Cuadro DS completo 256x384 (ambas pantallas 256x192).
        long s = PresentationMode.scaledSize(256, 384, 1);
        check(PresentationMode.widthOf(s) == 320
                && PresentationMode.heightOf(s) == 480, "DS 480p " + s);
        s = PresentationMode.scaledSize(256, 384, 2);
        check(PresentationMode.widthOf(s) == 480
                && PresentationMode.heightOf(s) == 720, "DS 720p " + s);
        s = PresentationMode.scaledSize(256, 384, 3);
        check(PresentationMode.widthOf(s) == 720
                && PresentationMode.heightOf(s) == 1080, "DS 1080p " + s);

        // Original e inválidos: sin intermedio.
        check(PresentationMode.scaledSize(256, 384, 0) == 0,
                "original sin intermedio");
        check(PresentationMode.scaledSize(0, 384, 2) == 0
                && PresentationMode.scaledSize(256, 0, 2) == 0,
                "inválido sin intermedio");
        // Cuadro ya mayor que el destino: no bajar y resubir.
        check(PresentationMode.scaledSize(512, 768, 1) == 0,
                "cuadro mayor no se degrada a 480p");
        check(PresentationMode.scaledSize(256, 480, 1) == 0,
                "igual al destino: directo");
        // v2.31: guarda anti doble-toque.
        TapGate gate = new TapGate();
        check(gate.tryAcquire("play", 1000, 1500), "primer toque pasa");
        check(!gate.tryAcquire("play", 1100, 1500), "doble toque bloqueado");
        check(gate.tryAcquire("menu", 1100, 700), "otra clave no bloqueada");
        check(gate.tryAcquire("play", 2500, 1500), "tras ventana pasa");
        gate.reset("play");
        check(gate.tryAcquire("play", 2600, 1500), "reset libera la clave");
        // v2.32: posiciones restauradas saneadas.
        check(PrefSanitize.clampOffset(120f) == 120f, "offset normal intacto");
        check(PrefSanitize.clampOffset(Float.NaN) == 0f, "NaN a cero");
        check(PrefSanitize.clampOffset(Float.POSITIVE_INFINITY) == 0f,
                "infinito a cero");
        check(PrefSanitize.clampOffset(99999f) == PrefSanitize.MAX_OFFSET_PX,
                "enorme acotado");
        check(PrefSanitize.clampOffset(-99999f) == -PrefSanitize.MAX_OFFSET_PX,
                "enorme negativo acotado");
        System.out.println("PresentationModeTest OK");
    }
}
