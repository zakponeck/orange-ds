# Orange DS

Emulador de Nintendo DS/DSi para el realme C75 de Brandon, estilo Orange GBA.
La **v2.22** corrige el silencio reportado en Metal Slug (FPS 59,6 pero sin sonido) y el acomodo vertical: **audio con recuperación automática** (configuraciones en cascada frecuencia nativa/48 kHz/44,1 kHz, watchdog que recrea la pista si no avanza, aviso visible si el juego está silenciado en ajustes o el volumen multimedia está en 0, botón Probar sonido y diagnóstico con ruta/foco/pico en Ajustes), **controles verticales sin solapes** (migración única del acomodo portrait guardado, escala acotada al ancho, fila superior compacta, HUD en franja reservada sin tapar el marcador, snap al centro/bordes al arrastrar, perfiles vertical/horizontal separados y restablecer acomodo visible). Frameskip/rendimiento intactos. Créditos zakponeck + vargvikernes05@gmail.com. La **v2.21** es pulido sin tocar emulación, audio, frameskip ni la resolución honesta 1x/HD Bordes: **toques de 48 dp reales** (cerrar barra lateral, Continuar, ⋮ y campos de diálogo), **barra lateral que recalcula su ancho al rotar**, **buscador sin refrescos duplicados** al borrar o repetir la misma búsqueda y **arranque más ligero** (el resumen del equipo se calcula al abrir Ajustes, no con el panel oculto). Créditos zakponeck + vargvikernes05@gmail.com. La **v2.20** aclara resolución sin fingir: **filtro HD Bordes (GPU)** con escalado sharp-bilinear y realce de borde en OpenGL ES 3.0 (se activa la presentación GPU al elegirlo), botón visible **Resolución interna 3D: 1x (256x192), 2x/3x no disponible en Android** y **Resolución de presentación** renombrada para no confundirla con interna. Núcleo software, rendimiento y audio intactos. La **v2.19** mejora el multijugador sin servidor central ni Nintendo WFC: **invitación completa compartible/copiable** (juego, sala ODS, contraseña si la pusiste, IP local/pública/VPN y pasos para entrar), **pegar la invitación** en el campo de código rellena código, IP y contraseña solos, **reconexión automática** del invitado si se pierde la señal del anfitrión (reintenta cada 2 s, con conteo y tiempo sin señal en el estado), **aviso si el otro abrió otro juego o trae otra versión**, jugadores con ping y «sin señal Xs», y botones de compartir/copiar invitación y diagnóstico NAT/CGNAT/VPN dentro del diálogo de sala. La **v2.18** es pulido sobre v2.17 sin tocar el núcleo: **menos trabajo por frame** (relojes de playtime/.sav solo cada ~64 frames, thermal/batería cada ~600 frames a 1x, capturas GIF/MP4/TV/rebobinar solo si están activas), **audio más ligero** (remuestreo 32768→48000 en float con volumen y soft-clip en línea, mismo algoritmo y colchón anti-underrun de v2.17), **frameskip que se recupera antes** (si la escena se aligera tras una explosión, deja de saltar sin agotar el countdown), **biblioteca más fluida** (.sav y estados de una sola lectura de carpeta por refresco, sin exists()/length() por tarjeta), **barra lateral premium** (degradado del tema, borde de acento, esquinas redondeadas hacia la biblioteca, insets también a la derecha) y **toques de 48 dp** en barra superior, buscador, filas de la barra lateral y acciones de tarjeta. Créditos zakponeck + vargvikernes05@gmail.com en Ajustes/barra lateral. La **v2.17** corrige FPS/audio en acción pesada (Metal Slug bajaba a 24 FPS y el audio se distorsionaba): **frameskip real en el núcleo** (parche `ORANGE_DS_FRAMESKIP` en `build.sh`: antes el salto solo evitaba copiar el frame y melonDS renderizaba igual las dos pantallas por software; ahora el frame saltado no dibuja scanlines/sprites 2D ni el 3D que se vería en el siguiente frame si ese también se salta, con guardas para display FIFO/captura a VRAM y sincronización del renderer 3D por hilos), **salto automático más decidido** (reacciona desde 0,88x del presupuesto y llega al máximo bajo 72% de velocidad) y **audio con más colchón** (buffer 64 KB, cola objetivo ~150 ms y estiramiento asimétrico hasta -2% cuando la cola se vacía, en vez de distorsionar por underrun; +0,6% máximo al revés para no deformar el tono). La **v2.16** suma lo viable pedido sin fingir: **portadas online solo al pedirlas** (menú del juego → Descargar portada online, o barra lateral → Portadas online (faltantes) para las que no tienen portada personalizada; fuente libretro-thumbnails Nintendo DS, nada automático), **cámara DSi en vivo** (Ajustes → Consola → Cámara DSi en vivo: cámara frontal del teléfono a ~2 fps al frame que el núcleo relee; permiso de cámara solo si la activas, se apaga al pausar/salir; la foto fija de v2.13 se conserva), **filtro HD Suave+** (suavizado con respeto de bordes en shader OpenGL ES 3.0; resolución interna 3D sigue 1x por el límite GL ya explicado), **compartir progreso RetroAchievements local** como texto y **4 skins nuevas** (Menta, Atardecer, Neón y Café; 12 temas en total). La barra lateral de v2.15 se conserva tal cual. La **v2.15** ajusta el menú sobre v2.14 para que no oculte portadas ni estorbe: **biblioteca arriba de verdad** (en pantalla solo barra compacta ☰/título/+ROM y buscador; sin fila de chips ni botones de orden/vista sobre las portadas), **todo el menú en la barra lateral deslizable** (Continuar, Todos/Recientes/Favoritos/DS/DSi, etiquetas, orden, vista, Agregar ROM, Escanear, Multijugador y Ajustes), más angosta, con botón ✕, velo ligero para seguir viendo la biblioteca y **cierre al elegir**, tocando fuera, deslizando a la izquierda o con atrás; sin franja invisible de borde que trague toques (el gesto solo se intercepta si es horizontal desde el borde, así tocar portadas/☰ y hacer scroll vertical funciona normal), compacto y **sin cuadros naranjas**. La **v2.14** fue diseño compacto premium sin tocar el núcleo ni quitar funciones de v2.13: **biblioteca arriba** (barra superior chica ☰/título/+ROM, buscador y filtros compactos, cuadrícula ocupando la pantalla), **barra lateral deslizable** (☰, deslizar desde el borde izquierdo, tocar fuera o deslizarla para cerrar) con Continuar jugando, Todos/Recientes/Favoritos/DS/DSi, orden, vista, Agregar ROM, Escanear, Multijugador y Ajustes, **botones chicos neutros sin cuadros naranjas** (carbón premium; el naranja queda solo como acento en texto/borde, también en diálogos) y **ROM importada visible tras importar o escanear**: pasa sola a **Todos**, limpia búsqueda y etiqueta, avisa el nombre en una franja y la tarjeta nueva queda **resaltada con borde de acento y marca «NUEVO» arriba** de la biblioteca un rato (tocar el aviso lo oculta). La **v2.13** suma lo viable sin fingir: **4 skins nuevas** (Cereza, Océano, Carbón AMOLED y Rosa, 8 temas en total), **filtro Nitidez HD** (unsharp mask real en shader OpenGL ES 3.0; en Canvas, filtrado suave), **escalado de presentación hasta 4x**, **cámara DSi con foto** (eliges una foto en Ajustes → Consola y el parche propio `ORANGE_DS_DSI_CAM` la entrega al núcleo como frame 256x192 RGB565; sin foto, el patrón de siempre; no es cámara en vivo), **textura/marco HD por juego** (imagen propia sobre las pantallas, mantener presionado para quitar; no son texturas internas del juego, el renderer software no las soporta), **compartir invitación de sala WiFi** (código + IP local) y **progreso RetroAchievements en %**. La resolución interna 3D sigue 1x por el límite GL core 3.1/GLSL 140 ya explicado. La **v2.12** es pulido real sin tocar el núcleo ni el audio: **temas propios** (Naranja histórico, Medianoche, Bosque y Uva en Ajustes de la biblioteca; se aplican a biblioteca, tarjetas, ajustes y controles, los diálogos del sistema quedan naranjas), **área táctil mínima de 48 dp** aunque achiques un control por debajo de ese tamaño (entre vecinos gana el centro más cercano), **textos completos** en botones/ajustes/tarjetas sin corte con puntos suspensivos, **insets completos** (teclado en la biblioteca; notch/barras fuera de las pantallas, el HUD y la lupa en el juego; rotación que reaplica insets y barras), **biblioteca más fluida** (tarjetas por presupuesto de tiempo por cuadro, caché de nombres/etiquetas normalizados, estados contados con una sola lectura de carpeta) y **menos trabajo por frame** (Rect/RectF/buffers reutilizados en Canvas y en la presentación OpenGL ES 3.0, HUD medido solo cuando cambia y sin formatear texto si está oculto, batería sin consulta duplicada). Misma firma, instalación encima, APK universal. La **v2.11** suma lo viable de verdad, sin fingir: **voz real de micrófono** (PCM mono 44.1 kHz del teléfono entra al `MicInputFrame` del núcleo con parche propio `ORANGE_DS_MIC_PCM` en `build.sh`; el libretro sin parche solo generaba ruido al soplar, modo que se conserva), **presentación OpenGL ES 3.0 por GPU** opcional con filtros Píxel/Suave/LCD/CRT en shader y escalado de presentación (el OpenGL interno del núcleo pide GL core 3.1 con GLSL 140 de escritorio y Android trae OpenGL ES, así que la resolución interna 3D sigue 1x: portar esos shaders sin probarlo en el teléfono sería fingir), **RetroAchievements en juego local** (descarga la lista oficial por API con el ID del juego, evalúa su lógica MemAddr en vivo contra MainRAM y desbloquea solo en el teléfono con aviso/puntos; sin rcheevos no se envía ni cuenta oficial, y la lógica no soportada se marca como tal), **diagnóstico online STUN/NAT** (IP pública, CGNAT, NAT simétrico vs amable y qué reenviar, solo al tocar el botón) e **intento guardado de estados DSi** (respaldo fechado del `.sav`, archivo `.dsistate` con CRC y carga solo si el núcleo acepta; hoy el núcleo rechaza serialize en DSi porque ni guarda los 16 MB de RAM ni los subsistemas DSi, así que avisa sin tocar la partida). La **v2.10** suma compatibilidad/optimización real sin duplicar lo de v2.7: librerías nativas de 64 bits alineadas a página de 16 KB (equipos Android 15+ con página de 16 KB; en 4 KB igual), ABI efectiva (la primera soportada que el APK universal trae, no solo la primaria, para no apagar el JIT por error), tamaño de página y gama en Ajustes, caché de RAM/núcleos/gama, perfil Automático adaptativo de verdad (gama baja: sin renderer por hilos, bloque JIT 16 y audio ligero; media/alta: hilos, bloque 32 y audio lineal), Apache Commons Compress 1.27.1 + Commons IO 2.22.0 para `.7z` (la 1.28.0 de Compress se descartó probando: su lector 7z exige commons-lang3 y sin él falla; meter otra librería solo para eso engorda el APK) y créditos en Ajustes. La **v2.9** pule biblioteca, controles y pantallas: cruceta/ABXY de 48 dp, insets con cutout, texto en máximo dos líneas donde puede crecer, rotación que reaplica insets/layout y columnas, y menos despertares para HUD/batería/audio en pausa sin tocar el ritmo del núcleo. La **v2.8** pule el editor de controles: arrastrar grupos o botones individuales a cualquier punto de la pantalla, pellizcar o usar −/+ para tamaño de grupo/botón, opacidad por grupo/botón y general, 3 perfiles guardados por orientación, restablecer seleccionado o perfil, y límites calculados con el rectángulo visual completo para que al aumentar ya no se recorte ni se borre parte del control; la raíz entrega multitouch a botones movidos fuera de su barra y la pantalla táctil inferior no se mueve al editar. La **v2.7** es APK universal para más celulares: arm64-v8a y x86_64 con JIT melonDS, armeabi-v7a y x86 con intérprete (melonDS no tiene JIT de 32 bits, va más lento), detección de arquitectura/RAM/núcleos/gama en ajustes por juego, defaults seguros en gama baja (sin renderer por hilos si hay poca RAM o pocos núcleos) y manifiesto para celulares/tablets/TV/plegables sin exigir pantalla táctil. La **v2.6** mejora la página de inicio y la biblioteca: tarjeta Continuar jugando con portada/tiempo/estados/.sav, accesos visibles Recientes, Favoritos, Escanear, Multijugador y Ajustes, búsqueda por nombre o etiqueta, filtros Todos/Recientes/Favoritos/DS/DSi y por etiquetas editables por juego, orden guardado, vista cuadrícula/lista guardada, menú ⋮ visible en cada tarjeta, escaneo de una carpeta y subcarpetas para importar copias .nds/.dsi/.ids o .zip/.rar/.7z sin tocar originales ni duplicar ROM sueltas ya presentes, estados vacío/carga claros y tarjetas por tandas para bibliotecas grandes. El acceso Multijugador abre la sala dentro del último juego. La **v2.5** corrige rendimiento/audio en el C75: frameskip automático anticipado (salta desde 0,92x del tiempo de frame en vez de esperar a ir lento), audio con ajuste de reloj fino de ±0,6% (antes deformaba el tono hasta -16%), remuestreo lineal ligero sin filtro de presencia, buffer de audio menor con modo de baja latencia, una sola conversión de color por frame en el puente y perfiles Rendimiento/Batería con audio del núcleo más ligero. La **v2.4** agrega multijugador con código de sala y contraseña: mismo Wi-Fi sin escribir IP (descubrimiento UDP 47631, jugadores/ping/errores) e internet/VPN con el anfitrión como relay gratis entre invitados y LAN (invitado por IP pública con UDP 7064/47631 reenviados o IP VPN tipo Tailscale); los paquetes NiFi del núcleo se filtran por hash de sala/contraseña. La **v2.3** corrige el sonido (foco de audio, ruta altavoz/auriculares/Bluetooth, reanudar/recrear la pista si el sistema la pausa, audio a 0.5x/2x con tono cambiado y silencio claro a 4x/8x) y el tamaño de pantallas (base horizontal lado a lado que llena el ancho, pellizco y botón hasta 400%, presets doble/lado a lado/grande+pequeña/solo una, guardado por juego y orientación), con la misma firma e instalación encima. La **v2.2** agrega lo demás viable sobre v2.1 con la misma firma e
instalación encima: MP4 de 10 s (video H.264 sin audio), pantalla
externa/TV por Presentation API (superior o ambas), escalado de
presentación 1x/2x/3x, protección por calor/batería con temperatura en
HUD y salto automático más agresivo, notas/guía offline por juego con
importación .txt, sincronización del respaldo ZIP por WebDAV,
RetroAchievements (perfil/recientes por API oficial) y editor hex de
`.sav` con búsqueda y respaldo fechado antes de escribir.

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
- **Biblioteca**: inicio con Continuar jugando y accesos Recientes/Favoritos/
  Escanear/Multijugador/Ajustes; portadas automáticas/personalizadas,
  búsqueda por nombre/etiqueta, filtros DS/DSi/favoritos/recientes/etiquetas,
  orden por recientes/nombre/tamaño/favoritos/tiempo jugado, vista
  cuadrícula/lista, menú ⋮ visible, tiempo jugado, estados `x/10`, presencia
  de `.sav` e información del juego. Escanear una carpeta importa copias y
  salta ROM sueltas ya presentes.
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
- **Micrófono**: modo soplido (detecta el soplido y activa el ruido del
  núcleo) y modo **voz real** v2.11 (PCM 44.1 kHz del teléfono al juego).
- **DSi**: modo DSi y SD virtual si Brandon importa sus propios archivos de
  sistema. Sin ellos avisa cuáles faltan y arranca esa sesión como DS.
- **Multijugador con código de sala**: crear/unirse en el mismo Wi-Fi sin IP,
  contraseña opcional, jugadores/ping/errores; internet/VPN por IP del
  anfitrión, que actúa de relay. No es Nintendo WFC oficial.
- **Slot GBA**: asignar un `.gba` (suelto o dentro de ZIP/RAR/7z) como cartucho
  de la ranura 2 para juegos DS compatibles.
- **Capturas**: PNG en `Imágenes/Orange DS`, GIF animado de unos 5 segundos
  y MP4 de 10 s en `Películas/Orange DS` (video sin audio).
- **TV externa**: Presentation API para pantalla secundaria/TV, solo
  superior o ambas pantallas, si Android la detecta.
- **Notas/guía**: notas y checklist offline por juego, importación .txt.
- **WebDAV**: subir/bajar el respaldo ZIP del juego; al bajar se guarda
  antes un respaldo local fechado.
- **RetroAchievements**: perfil/recientes por API oficial y, en juego,
  evaluación local en vivo de la lista oficial (desbloqueo solo local).
- **Editor .sav**: vista hex, búsqueda de patrón y escritura con respaldo.

## Límites honestos

- El renderer incluido es software a 1x. El OpenGL interno del núcleo
  libretro pide contexto GL core 3.1 y shaders GLSL 140 de escritorio
  (`core/src/libretro/opengl.cpp`, `shaders.h`); Android trae OpenGL ES,
  así que no hay resolución interna 3D. La presentación OpenGL ES 3.0
  v2.11 escala/filtra en GPU el frame 1x (apagada por defecto; si el
  contexto falla, vuelve al Canvas y avisa).
- RetroAchievements en juego es local: sin rcheevos no hay envío ni
  desbloqueo oficial. Se evalúa un subconjunto MemAddr (core/alt, hits,
  delta/prior, tamaños/bits/nibbles); lo demás se marca no soportado.
- Nintendo WFC oficial no va: la sala Orange DS es entre teléfonos con el
  mismo juego; internet necesita VPN o reenvío UDP en el router del
  anfitrión (CGNAT sin VPN puede bloquearlo). melonAP/libslirp no va.
- DSi necesita archivos de sistema propios del usuario. Estados en DSi:
  el núcleo rechaza serialize (no guarda RAM DSi completa ni
  subsistemas); v2.11 lo intenta con respaldo y guardas y avisa del
  rechazo sin tocar la partida. Rebobinar sigue sin ir en DSi.
- El multijugador depende de la red, del juego y de que ambos entren al
  modo multijugador dentro del juego; no revive Nintendo WFC.
- La voz real depende del parche PCM del núcleo incluido; con un núcleo
  sin parche la app avisa y cae a modo soplido.
- Rebobinar guarda estados comprimidos cada 2 segundos y puede causar un
  tirón breve en juegos pesados.
- Sin juegos, BIOS, firmware ni NAND de Nintendo incluidos.

## Crédito y licencia

Orange DS es de **zakponeck** (vargvikernes05@gmail.com).
El núcleo de emulación es **melonDS, de Arisotura y colaboradores**, bajo
**GPL-3.0** (ver `docs/LICENCIAS.md`). Orange DS aporta la interfaz, el puente
libretro propio y el empaquetado. Todo el proyecto se publica con código fuente
abierto bajo GPL-3.0, como exige la licencia del núcleo. DraStic no aporta
código a este proyecto; solo sirvió como referencia general de funciones.

Compilar: `./build.sh` con JDK 17, NDK r26d y SDK 35 (ver cabecera del script).
APK universal arm64-v8a + armeabi-v7a + x86_64 + x86 en un solo archivo: JIT solo en 64 bits, intérprete en 32 bits. Android 8.0+ (API 26). GPU Mali/Adreno/PowerVR no manda porque el renderer es software 1x; manda CPU/RAM.
