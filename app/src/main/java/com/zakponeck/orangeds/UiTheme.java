package com.zakponeck.orangeds;

import android.content.SharedPreferences;
import android.graphics.Color;

// Orange DS v2.15: temas propios de la interfaz (biblioteca, tarjetas,
// ajustes y controles). Todos oscuros a propósito: el texto blanco y los
// controles semitransparentes sobre el juego se leen igual en cualquiera.
// El tema 0 ya no es el naranja histórico de cuadros: es carbón neutro
// premium y el naranja queda solo como acento (texto/borde), sin
// rellenos naranjas. Los demás temas/skins de v2.13 se conservan.
final class UiTheme {
    static final String[] NAMES = {
            "Naranja", "Medianoche", "Bosque", "Uva", "Cereza", "Océano",
            "Carbón AMOLED", "Rosa", "Menta", "Atardecer",
            "Neón", "Café", "Grafito", "Azul hielo",
            "Lima", "Magenta"};

    final int index;
    final int bg;         // fondo de biblioteca
    final int gameBg;     // fondo alrededor de las pantallas del juego
    final int surface;    // tarjetas y paneles
    final int surfaceAlt; // portadas vacías y tarjeta Continuar
    final int button;     // botones de biblioteca
    final int settingsBtn;// botones de ajustes del juego
    final int accent;
    final int accentSoft;
    final int textMuted;
    final int textFaint;
    final int onAccent;

    private UiTheme(int index, int bg, int gameBg, int surface,
                    int surfaceAlt, int button, int settingsBtn, int accent,
                    int accentSoft, int textMuted, int textFaint,
                    int onAccent) {
        this.index = index;
        this.bg = bg;
        this.gameBg = gameBg;
        this.surface = surface;
        this.surfaceAlt = surfaceAlt;
        this.button = button;
        this.settingsBtn = settingsBtn;
        this.accent = accent;
        this.accentSoft = accentSoft;
        this.textMuted = textMuted;
        this.textFaint = textFaint;
        this.onAccent = onAccent;
    }

    static UiTheme of(int index) {
        switch (index) {
            case 1: // Medianoche: azul profundo, acento celeste
                return new UiTheme(1,
                        Color.rgb(10, 14, 26), Color.rgb(6, 8, 16),
                        Color.rgb(22, 30, 48), Color.rgb(30, 42, 66),
                        Color.rgb(36, 52, 82), Color.rgb(28, 40, 62),
                        Color.rgb(84, 172, 255), Color.rgb(168, 212, 255),
                        Color.rgb(198, 210, 228), Color.rgb(150, 164, 188),
                        Color.rgb(6, 18, 34));
            case 2: // Bosque: verde oscuro, acento lima suave
                return new UiTheme(2,
                        Color.rgb(10, 20, 14), Color.rgb(6, 12, 8),
                        Color.rgb(22, 38, 28), Color.rgb(30, 50, 36),
                        Color.rgb(38, 62, 44), Color.rgb(30, 48, 36),
                        Color.rgb(120, 220, 130), Color.rgb(190, 240, 195),
                        Color.rgb(202, 224, 206), Color.rgb(154, 178, 158),
                        Color.rgb(8, 26, 12));
            case 3: // Uva: morado oscuro, acento violeta claro
                return new UiTheme(3,
                        Color.rgb(20, 12, 30), Color.rgb(12, 7, 20),
                        Color.rgb(38, 26, 56), Color.rgb(50, 34, 72),
                        Color.rgb(62, 42, 88), Color.rgb(48, 34, 68),
                        Color.rgb(186, 140, 255), Color.rgb(222, 200, 255),
                        Color.rgb(218, 206, 234), Color.rgb(172, 156, 196),
                        Color.rgb(26, 12, 44));
            case 4: // Cereza: vino oscuro, acento rojo rosado
                return new UiTheme(4,
                        Color.rgb(26, 10, 14), Color.rgb(16, 6, 9),
                        Color.rgb(46, 20, 28), Color.rgb(60, 26, 36),
                        Color.rgb(76, 32, 44), Color.rgb(58, 26, 36),
                        Color.rgb(255, 110, 140), Color.rgb(255, 180, 198),
                        Color.rgb(232, 208, 214), Color.rgb(186, 152, 160),
                        Color.rgb(40, 8, 16));
            case 5: // Océano: petróleo, acento turquesa
                return new UiTheme(5,
                        Color.rgb(6, 22, 26), Color.rgb(4, 14, 17),
                        Color.rgb(14, 40, 46), Color.rgb(20, 54, 60),
                        Color.rgb(26, 68, 76), Color.rgb(20, 52, 58),
                        Color.rgb(64, 224, 208), Color.rgb(170, 245, 238),
                        Color.rgb(204, 232, 230), Color.rgb(150, 188, 186),
                        Color.rgb(4, 34, 32));
            case 6: // Carbón AMOLED: negro puro, acento ámbar
                return new UiTheme(6,
                        Color.rgb(0, 0, 0), Color.rgb(0, 0, 0),
                        Color.rgb(18, 18, 18), Color.rgb(28, 28, 28),
                        Color.rgb(38, 38, 38), Color.rgb(30, 30, 30),
                        Color.rgb(255, 193, 7), Color.rgb(255, 224, 130),
                        Color.rgb(226, 226, 226), Color.rgb(168, 168, 168),
                        Color.rgb(30, 22, 0));
            case 7: // Rosa: ciruela oscuro, acento rosa
                return new UiTheme(7,
                        Color.rgb(28, 12, 24), Color.rgb(18, 7, 15),
                        Color.rgb(50, 24, 42), Color.rgb(64, 30, 54),
                        Color.rgb(80, 38, 66), Color.rgb(62, 30, 52),
                        Color.rgb(255, 138, 216), Color.rgb(255, 200, 238),
                        Color.rgb(236, 214, 230), Color.rgb(192, 160, 184),
                        Color.rgb(42, 8, 32));
            case 8: // Menta
                return new UiTheme(8, Color.rgb(8,22,18), Color.rgb(5,14,11),
                        Color.rgb(18,42,34), Color.rgb(26,56,45),
                        Color.rgb(34,72,58), Color.rgb(26,56,45),
                        Color.rgb(94,234,180), Color.rgb(178,248,216),
                        Color.rgb(206,236,222), Color.rgb(150,190,170),
                        Color.rgb(6,32,22));
            case 9: // Atardecer
                return new UiTheme(9, Color.rgb(28,14,20), Color.rgb(18,8,13),
                        Color.rgb(52,26,36), Color.rgb(68,34,46),
                        Color.rgb(86,42,56), Color.rgb(66,34,46),
                        Color.rgb(255,150,110), Color.rgb(255,205,170),
                        Color.rgb(240,218,210), Color.rgb(196,160,150),
                        Color.rgb(44,16,8));
            case 10: // Neón
                return new UiTheme(10, Color.rgb(5,8,20), Color.rgb(3,5,13),
                        Color.rgb(14,20,44), Color.rgb(20,28,60),
                        Color.rgb(26,38,78), Color.rgb(20,30,62),
                        Color.rgb(0,240,255), Color.rgb(170,250,255),
                        Color.rgb(210,230,250), Color.rgb(150,175,210),
                        Color.rgb(0,26,32));
            case 11: // Café
                return new UiTheme(11, Color.rgb(24,17,12), Color.rgb(15,10,7),
                        Color.rgb(46,34,24), Color.rgb(60,45,32),
                        Color.rgb(76,57,40), Color.rgb(58,43,30),
                        Color.rgb(230,180,120), Color.rgb(248,220,180),
                        Color.rgb(238,224,204), Color.rgb(196,172,146),
                        Color.rgb(40,26,10));
            case 12: // Grafito: gris frío, acento plata
                return new UiTheme(12, Color.rgb(14,15,17), Color.rgb(8,9,10),
                        Color.rgb(28,30,34), Color.rgb(38,41,46),
                        Color.rgb(46,50,56), Color.rgb(34,37,42),
                        Color.rgb(205,215,225), Color.rgb(235,242,248),
                        Color.rgb(215,220,226), Color.rgb(155,163,172),
                        Color.rgb(18,22,26));
            case 13: // Azul hielo
                return new UiTheme(13, Color.rgb(8,18,28), Color.rgb(5,12,19),
                        Color.rgb(18,36,52), Color.rgb(26,48,68),
                        Color.rgb(34,60,82), Color.rgb(26,48,68),
                        Color.rgb(125,211,252), Color.rgb(186,230,253),
                        Color.rgb(214,232,244), Color.rgb(155,185,205),
                        Color.rgb(8,32,48));
            case 14: // Lima
                return new UiTheme(14, Color.rgb(16,22,8), Color.rgb(10,14,5),
                        Color.rgb(34,44,18), Color.rgb(46,58,24),
                        Color.rgb(58,72,30), Color.rgb(44,56,24),
                        Color.rgb(190,242,100), Color.rgb(217,249,157),
                        Color.rgb(228,240,205), Color.rgb(175,195,145),
                        Color.rgb(32,44,8));
            case 15: // Magenta
                return new UiTheme(15, Color.rgb(26,8,24), Color.rgb(17,5,16),
                        Color.rgb(50,18,46), Color.rgb(66,26,60),
                        Color.rgb(82,34,74), Color.rgb(62,26,57),
                        Color.rgb(240,171,252), Color.rgb(245,208,254),
                        Color.rgb(242,218,246), Color.rgb(205,165,212),
                        Color.rgb(52,10,48));
            default: // 0 Naranja: carbón neutro, naranja solo de acento
                return new UiTheme(0,
                        Color.rgb(16, 16, 19), Color.rgb(10, 10, 12),
                        Color.rgb(27, 27, 32), Color.rgb(36, 36, 42),
                        Color.rgb(35, 35, 41), Color.rgb(30, 30, 36),
                        Color.rgb(255, 150, 40), Color.rgb(255, 190, 120),
                        Color.rgb(201, 201, 207), Color.rgb(142, 142, 150),
                        Color.rgb(35, 20, 8));
        }
    }

    static UiTheme load(SharedPreferences prefs) {
        int i = prefs != null ? prefs.getInt("ui_theme", 0) : 0;
        if (i < 0 || i >= NAMES.length) i = 0;
        return of(i);
    }

    String name() { return NAMES[index]; }

    /** Acento con alfa, para bordes de tarjetas y botones. */
    int accentArgb(int alpha) {
        return Color.argb(alpha, Color.red(accent), Color.green(accent),
                Color.blue(accent));
    }

    /** Fondo semitransparente de control táctil, teñido del tema. */
    int controlBgArgb(int alpha) {
        return Color.argb(alpha, Color.red(surface),
                Color.green(surface), Color.blue(surface));
    }
}
