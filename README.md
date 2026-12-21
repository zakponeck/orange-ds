# Orange DS

Emulador de Nintendo DS para el realme C75 de Brandon, estilo Orange GBA.
La v1.2 corrige la pantalla blanca/letras raras al volver con el estado
automático: el guardado ya no corre a la vez que la descarga del núcleo
al salir, el estado lleva cabecera y CRC (si está dañado se descarta y se
entra con la partida `.sav`) y el estado anterior de v1.0/v1.1 se aparta
como `.bak`. Sobre la v1.1 (pantallas movibles/redimensionables y audio
más suave en bajones) y la v1.0 completa (biblioteca con portadas,
estados, controles movibles y ajustes por juego), con el rendimiento ya
probado (Mario Kart DS a ~60 FPS en el C75, frameskip automático en
bajones).

## Qué trae

- Núcleo **melonDS** (libretro) con **JIT arm64** y renderer de software por
  hilos, resolución original 1x, arranque directo (sin BIOS/firmware).
- **Biblioteca** en tarjetas: portada automática desde el icono interno de
  cada ROM, portada personalizada (imagen o captura del juego), favoritos,
  recientes, búsqueda y orden (recientes/nombre/tamaño/favoritos).
  Toque largo: jugar, favorito, portada, ajustes del juego, información, borrar.
- **Estados**: 3 ranuras guardar/cargar + estado automático al salir y
  carga automática al volver (activable).
- **Controles movibles** a voluntad (arrastrar cruceta, ABXY, L/R,
  SELECT/START), tamaño chico/mediano/grande, opacidad, posiciones guardadas
  por orientación y restablecer.
- **Pantallas movibles** (⚙ → Mover pantallas): arrastrar para ubicarlas y
  pellizcar con dos dedos para el tamaño (55–145%), guardado por
  orientación, con tamaños rápidos y restablecer.
- **Ajustes por juego**: perfil Rendimiento/Equilibrado/Calidad, frameskip
  automático o fijo (0–3), pantallas arriba/abajo o abajo/arriba, audio y
  filtro de pantalla; velocidad x1/x2 y contador de FPS visible.
- Audio remuestreado correctamente de 32768 Hz a 48000 Hz, con corrección
  continua suavizada según la cola (estira en bajones para no distorsionar
  con huecos) y reintento de escrituras parciales; pantalla
  inferior táctil, guardado `.sav`.
- Sin juegos ni archivos de Nintendo incluidos: agrega tu ROM `.nds`, o un
  `.zip`/`.rar` (RAR4 y RAR5, sin contraseña) que la contenga; se
  descomprime sola a la biblioteca. Si trae varias `.nds`, se agregan todas.

## Crédito y licencia

El núcleo de emulación es **melonDS, de Arisotura y colaboradores**, bajo
**GPL-3.0** (ver `docs/LICENCIAS.md`). Orange DS aporta la interfaz, el puente
libretro propio y el empaquetado. Todo el proyecto se publica con código fuente
abierto bajo GPL-3.0, como exige la licencia del núcleo.

Compilar: `./build.sh` con JDK 17, NDK r26d y SDK 35 (ver cabecera del script).
Solo arm64-v8a: el JIT de melonDS es de 64 bits.
