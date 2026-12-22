package com.zakponeck.orangeds;

import android.content.SharedPreferences;
import android.graphics.Color;

// Orange DS v2.12: temas propios de la interfaz (biblioteca, tarjetas,
// ajustes y controles). Todos oscuros a propósito: el texto blanco y los
// controles semitransparentes sobre el juego se leen igual en cualquiera.
// El tema 0 es el naranja histórico, color por color, para que quien no
// toque nada vea exactamente la misma app de siempre. Los diálogos del
// sistema conservan el estilo naranja de styles.xml.
final class UiTheme {
    static final String[] NAMES = {
            "Naranja", "Medianoche", "Bosque", "Uva"};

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
            default: // 0 Naranja histórico, sin cambios
                return new UiTheme(0,
                        Color.rgb(24, 16, 10), Color.rgb(16, 10, 6),
                        Color.rgb(43, 30, 20), Color.rgb(58, 36, 18),
                        Color.rgb(74, 44, 18), Color.rgb(52, 36, 22),
                        Color.rgb(255, 150, 40), Color.rgb(255, 190, 120),
                        Color.rgb(220, 205, 190), Color.rgb(170, 155, 140),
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
