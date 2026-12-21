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
