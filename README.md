# Orange DS

Emulador de Nintendo DS para el realme C75 de Brandon, estilo Orange GBA.
La v1.7 pule fluidez y seguridad sin tocar el núcleo: la biblioteca ya no
se reconstruye al volver si nada cambió, buscar espera 140 ms entre letras,
cada portada se decodifica una sola vez aunque se refresque, estados
vacíos con botón directo (agregar ROM / borrar búsqueda), ajustes por
juego con el mismo diseño naranja y botones de 48dp, insets reales para
que la barra de navegación (botones o gestos) no tape biblioteca ni
controles, importación con botón bloqueado mientras trabaja (sin dobles
importaciones), tamaños legibles (KB/MB con decimal), estados manuales
guardados con cabecera + CRC32 como el automático (los antiguos sin
cabecera se siguen cargando), lectura de estados/.sav con tope de tamaño,
y si el audio del sistema falla al abrir, el juego sigue en silencio en
vez de cerrarse. Ningún botón queda pintado como presionado tras pausa
o ajustes, y cruceta/botones tienen descripción de accesibilidad.
Instala encima de v1.6 conservando partidas, estados y preferencias.
La v1.6 pule la biblioteca: título correcto, buscador sin acentos y por palabras en cualquier orden con botón ✕ para borrar, conteo de resultados, portadas decodificadas en segundo plano para que abrir/buscar no congele la interfaz y descripciones de accesibilidad en tarjetas y controles. Conserva el audio de v1.5, que corrige el audio apagado: volumen real 100% por defecto (antes
todo iba atenuado a 78% con el techo comprimido a ~74%), presencia suave
en agudos, limitador solo para picos y corrección de tono continua como
en v1.3, con opción visible 🔊 Volumen 70–130% en ⚙. Sobre la v1.4,
pulido de estabilidad y rendimiento: partida `.sav` atómica con
respaldo periódico si cambió, audio cúbico sin trozos viejos al
pausar/cambiar velocidad, frameskip
automático por costo sostenido (un pico suelto ya no salta), botones que
no quedan pegados ni fuera de pantalla, stylus que se sujeta en el borde,
pellizco de pantallas sin salto al soltar un dedo, biblioteca con portadas
cacheadas/acotadas y columnas según ancho, importación atómica que no deja
ROMs a medias ni pisa duplicadas del mismo .zip/.rar, y ajustes agrupados
por secciones. Instala encima de v1.4 conservando partidas, estados y
preferencias. Sobre la v1.3, que mueve las pantallas superior e inferior
**por separado**, cada
una con su propio tamaño (40–180%): en ⚙ hay «Mover pantalla superior»
y «Mover pantalla inferior», tamaños independientes y, en edición, tocar
la otra pantalla la elige sin salir. Posición/tamaño se guardan por
orientación y heredan el acomodo conjunto de v1.1/v1.2. Sobre la v1.2
(estado automático seguro, sin pantalla blanca ni letras raras), la v1.1
(audio más suave en bajones) y la v1.0 completa (biblioteca con
portadas, estados, controles movibles y ajustes por juego), con el
rendimiento ya probado (Mario Kart DS a ~60 FPS en el C75, bajones a
54 FPS, frameskip automático).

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
- **Pantallas movibles por separado** (⚙ → Mover pantalla superior /
  inferior): arrastrar cada una y pellizcar con dos dedos para su tamaño
  independiente (40–180%), tocar la otra en edición para cambiarla,
  guardado por orientación, con tamaños rápidos por pantalla y
  restablecer.
- **Ajustes por juego**: perfil Rendimiento/Equilibrado/Calidad, frameskip
  automático o fijo (0–3), pantallas arriba/abajo o abajo/arriba, audio y
  filtro de pantalla; velocidad x1/x2 y contador de FPS visible.
- Audio remuestreado correctamente de 32768 Hz a 48000 Hz (cúbico), con
  volumen real y opción 🔊 Volumen 70–130% en ⚙, presencia suave en
  agudos para que no se oiga apagado, corrección continua según la cola
  (estira en bajones para no distorsionar con huecos) y reintento de
  escrituras parciales; pantalla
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
