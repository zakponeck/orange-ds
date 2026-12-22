# Orange DS

Emulador de Nintendo DS/DSi para el realme C75 de Brandon, estilo Orange GBA.
La **v2.1** pule la v2.0 con la misma firma e instalación encima,
conservando partidas, estados y preferencias: tema Orange propio en
biblioteca/ajustes/diálogos, botones de menú de 52 dp y de diálogo de
48 dp, textos completos y legibles, Atrás seguro en biblioteca y juego,
controles superiores/SELECT/START de 48 dp, estados accesibles,
caché de portadas acotada por memoria y menos despertares en pausa.
También corrige el nombre base de `.sav`/estados para ROM `.dsi`/`.ids`.

## Qué trae v2.0

- Núcleo **melonDS** (libretro) con **JIT arm64** y renderer de software por
  hilos a resolución original 1x. Arranque directo DS sin BIOS/firmware.
- **Rendimiento por juego**: perfiles Rendimiento, Equilibrado, Calidad,
  Batería y Automático; JIT sí/no y bloque 8/16/32, renderer por hilos,
  frameskip automático o fijo 0–3, audio/volumen, filtros Píxel, Suave, LCD
  y CRT, HUD de FPS y batería opcional.
- **Pantallas**: doble pantalla con paneles movibles por separado, libro,
  solo superior, solo inferior táctil, híbrida superior e híbrida inferior;
  intercambio, tapa/cerrar DS, lupa de stylus 2.5x y touch mapeado por modo.
- **Tiempo**: cámara lenta 0.5x, normal, avance 2x/4x/8x y rebobinar hasta
  30 segundos en DS (acciones de 2 y 10 segundos).
- **Trucos Action Replay** por juego: agregar, editar, activar/desactivar y
  borrar códigos con pares hexadecimales validados.
- **Biblioteca**: portadas automáticas/personalizadas, favoritos, recientes,
  búsqueda, orden por recientes/nombre/tamaño/favoritos/tiempo jugado,
  tiempo jugado, estados `x/10`, presencia de `.sav` e información del juego.
  Importa `.nds`, `.dsi` e `.ids`, sueltos o dentro de `.zip`, `.rar` y
  `.7z`; si un archivo trae varias ROMs, se agregan todas con límites y
  escritura atómica.
- **Partidas y respaldo**: 10 ranuras de estado con miniatura, fecha y tamaño,
  estado automático, exportar/importar `.sav`, respaldo completo del juego en
  ZIP (`.sav`, estados/miniaturas, automático y portada) e importación con
  respaldo previo. Todo por selector de archivos de Android, útil también
  para guardar en SD.
- **Controles**: botones táctiles movibles, vibración, turbo A/B, macro
  visible/grabable/editable, mando físico remapeable con analógicos, gatillos
  para micrófono/intercambio y stylus virtual con analógico derecho.
- **Micrófono**: detecta soplido real con el micrófono del teléfono y activa el
  ruido de soplido/ruido blanco que acepta el núcleo. No envía la voz al juego.
- **DSi**: modo DSi y SD virtual si Brandon importa sus propios archivos de
  sistema. Sin ellos avisa cuáles faltan y arranca esa sesión como DS.
- **Wi-Fi local** del núcleo para multijugador en la misma red cuando el juego
  lo negocia. No es Nintendo WFC ni juego en línea por internet.
- **Slot GBA**: asignar un `.gba` (suelto o dentro de ZIP/RAR/7z) como cartucho
  de la ranura 2 para juegos DS compatibles.
- **Capturas**: PNG en `Imágenes/Orange DS` y GIF animado de unos 5 segundos.

## Límites honestos

- El renderer incluido es software a 1x; esta compilación Android no trae
  OpenGL, así que no se promete resolución interna mayor. Los filtros LCD/CRT
  son de presentación en pantalla.
- DSi necesita archivos de sistema propios del usuario y este núcleo no
  soporta estados guardados/rebobinar en DSi.
- Wi-Fi es local, depende de la red y del juego; no revive Nintendo WFC.
- El micrófono detecta soplido y dispara ruido generado; el núcleo no recibe
  voz real.
- Rebobinar guarda estados comprimidos cada 2 segundos y puede causar un
  tirón breve en juegos pesados.
- Sin juegos, BIOS, firmware ni NAND de Nintendo incluidos.

## Crédito y licencia

El núcleo de emulación es **melonDS, de Arisotura y colaboradores**, bajo
**GPL-3.0** (ver `docs/LICENCIAS.md`). Orange DS aporta la interfaz, el puente
libretro propio y el empaquetado. Todo el proyecto se publica con código fuente
abierto bajo GPL-3.0, como exige la licencia del núcleo. DraStic no aporta
código a este proyecto; solo sirvió como referencia general de funciones.

Compilar: `./build.sh` con JDK 17, NDK r26d y SDK 35 (ver cabecera del script).
Solo arm64-v8a: el JIT de melonDS es de 64 bits.
