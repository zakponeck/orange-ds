# Orange DS

Emulador de Nintendo DS en construcción para el realme C75 de Brandon, estilo
Orange GBA. La v0.2 corrige color y audio del prototipo y agrega frameskip.

## Qué trae

- Núcleo **melonDS** (libretro) con **JIT arm64** y renderer de software por hilos,
  resolución original 1x, arranque directo (sin BIOS/firmware).
- **Contador de FPS visible** con velocidad y frames mostrados (meta: 59.8).
- **Frameskip** automático o fijo (0–3), perfiles Rendimiento/Equilibrado/Calidad.
- Audio remuestreado correctamente de 32768 Hz a 48000 Hz.
- Dos pantallas apiladas, pantalla inferior táctil, controles compactos
  multitáctil (cruceta, A/B/X/Y, L/R, SELECT/START), menú ⚙ y guardado `.sav`.
- Sin juegos ni archivos de Nintendo incluidos: agrega tu ROM `.nds`.

## Cómo probar

1. Instala el APK (solo arm64-v8a; el JIT de melonDS es de 64 bits).
2. Agrega una ROM `.nds` 2D (p. ej. tipo Pokémon) y anota los FPS.
3. Agrega una ROM 3D pesada y anota los FPS.
4. Con esos números se decide si vale la pena la app completa.

## Crédito y licencia

El núcleo de emulación es **melonDS, de Arisotura y colaboradores**, bajo
**GPL-3.0** (ver `docs/LICENCIAS.md`). Orange DS aporta la interfaz, el puente
libretro propio y el empaquetado. Todo el proyecto se publica con código fuente
abierto bajo GPL-3.0, como exige la licencia del núcleo.

Compilar: `./build.sh` con JDK 17, NDK r26d y SDK 35 (ver cabecera del script).
