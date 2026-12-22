# Licencias — Orange DS

- **melonDS** (núcleo de emulación, vía libretro/melonds, commit
  `4081e8358e66f1ea11879560be6b813dfeaab75a`): **GPL-3.0**.
  Autoría: Arisotura y colaboradores de melonDS; núcleo libretro de la
  comunidad libretro. Código fuente: https://github.com/libretro/melonds y
  https://github.com/melonDS-emu/melonDS. La licencia completa va en el APK
  como `assets/LICENSE-melonDS-GPL3.txt`.
- Como el núcleo es GPL-3.0, **Orange DS completo se distribuye bajo GPL-3.0**
  con su código fuente público en este repositorio.
- Ajustes de compilación Android aplicados a nuestra copia del núcleo
  (sin cambios de comportamiento):
  - `core/jni/Android.mk`: `ROOT_DIR` absoluto para que ndk-build resuelva
    las rutas de fuentes.
  - `core/src/dolphin/CommonFuncs.cpp`: bionic (Android) usa la variante
    GNU de `strerror_r`, igual que glibc.
  Ambos ajustes están automatizados en `build.sh`.
- Sin juegos, BIOS ni firmware de Nintendo incluidos. El arranque directo
  de melonDS no los requiere.
- Nintendo DS es marca de Nintendo; Orange DS es un proyecto independiente
  sin afiliación.

- **junrar 8.1.2** (`app/libs/junrar-8.1.2.jar`, de
  https://github.com/junrar/junrar): extracción RAR4/RAR5 en Java puro,
  bajo la **licencia UnRAR** de Alexander Roshal (uso libre para manejar
  archivos RAR; no puede usarse para recrear el algoritmo de compresión
  RAR ni desarrollar un archivador compatible con WinRAR). Licencia
  completa en el APK como `assets/LICENSE-junrar.txt`.
- **slf4j-api 2.0.17** (`app/libs/slf4j-api-2.0.17.jar`, dependencia de
  junrar): **MIT**. Licencia en el APK como `assets/LICENSE-slf4j.txt`.

- **Apache Commons Compress 1.27.1** (`app/libs/commons-compress-1.27.1.jar`,
  de https://commons.apache.org/proper/commons-compress/): extracción `.7z`,
  bajo **Apache License 2.0**. Licencia y aviso completos en el APK como
  `assets/LICENSE-commons-compress.txt` y `assets/NOTICE-commons-compress.txt`.
- **XZ for Java 1.10** (`app/libs/xz-1.10.jar`, de
  https://tukaani.org/xz/java.html): LZMA/LZMA2 para `.7z`, bajo
  **Zero-Clause BSD (0BSD)** según el manifiesto del JAR. Texto en el APK
  como `assets/LICENSE-xz-java.txt`.
- Ajuste Android adicional en nuestra copia del núcleo:
  `core/jni/Android.mk` activa `HAVE_WIFI=1` para el multijugador local UDP
  de melonDS. No incluye Nintendo WFC ni archivos de Nintendo.

- **Apache Commons IO 2.22.0** (`app/libs/commons-io-2.22.0.jar`, de
  https://commons.apache.org/proper/commons-io/): dependencia de Commons
  Compress para `.7z`, bajo **Apache License 2.0**. Licencia y aviso en el
  APK como `assets/LICENSE-commons-io.txt` y `assets/NOTICE-commons-io.txt`.

- Nota v2.10: Commons Compress 1.28.0 no se usa porque su lector `.7z`
  requiere commons-lang3 en tiempo de ejecución (probado:
  `NoClassDefFoundError: org/apache/commons/lang3/ArrayUtils` sin él);
  1.27.1 + Commons IO 2.22.0 leen `.7z` con solo XZ for Java, como antes.
- Orange DS (interfaz y puente) es de zakponeck
  (vargvikernes05@gmail.com), publicado bajo GPL-3.0 como el núcleo.

- Parches Orange DS a la copia del núcleo (automatizados en `build.sh`,
  código GPL-3.0 como el resto):
  - Sala multijugador (v2.4): `core/src/libretro/platform.cpp` filtra los
    paquetes NiFi por hash de sala/contraseña y agrega relay del
    anfitrión e invitado unicast internet/VPN.
  - Voz real (v2.11): `core/src/libretro/libretro.cpp` agrega un anillo
    PCM y el símbolo `orange_ds_mic_feed` (exportado en `link.T`) para
    entregar el micrófono del teléfono a `NDS::MicInputFrame`; sin el
    parche, libretro solo genera ruido Blow/White.
