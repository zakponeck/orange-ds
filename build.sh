#!/usr/bin/env bash
# Orange DS — compila núcleo melonDS libretro (GPL-3.0, JIT arm64)
# + puente propio + APK firmado. Solo arm64-v8a: el JIT de melonDS es de 64 bits.
# Requiere: JDK 17 (JAVA_HOME), Android NDK (ANDROID_NDK_HOME), SDK 35 (ANDROID_HOME).
set -euo pipefail
cd "$(dirname "$0")"
ROOT="$PWD"
MELONDS_COMMIT="4081e8358e66f1ea11879560be6b813dfeaab75a"
WORK="${WORK:-$ROOT/.build}"
mkdir -p "$WORK"
export PATH="$JAVA_HOME/bin:$PATH"

# 1) Núcleo melonDS fijado por commit (GPL-3.0, ver docs/LICENCIAS.md)
if [ ! -d "$ROOT/core/.git" ]; then
  git clone https://github.com/libretro/melonds.git "$ROOT/core"
  git -C "$ROOT/core" checkout -q "$MELONDS_COMMIT"
  git -C "$ROOT/core" submodule update --init --recursive --depth 1
fi
# Ajustes de compilación Android en nuestra copia (documentados en docs/LICENCIAS.md):
# - jni/Android.mk: ROOT_DIR absoluto para que ndk-build resuelva las fuentes.
# - src/dolphin/CommonFuncs.cpp: bionic usa la variante GNU de strerror_r.
# - jni/Android.mk: HAVE_WIFI=1 para multijugador local UDP de melonDS.
python3 - <<'PY'
p = 'core/jni/Android.mk'; s = open(p).read()
s = s.replace('ROOT_DIR     := $(LOCAL_PATH)/..', 'ROOT_DIR     := $(abspath $(LOCAL_PATH)/..)')
if 'HAVE_WIFI' not in s:
    s = s.replace('HAVE_THREADS := 1', 'HAVE_THREADS := 1\nHAVE_WIFI := 1')
open(p, 'w').write(s)
p = 'core/src/dolphin/CommonFuncs.cpp'; s = open(p).read()
if '__ANDROID__' not in s:
    s = s.replace('#if defined(__GLIBC__)', '#if defined(__ANDROID__) || defined(__GLIBC__)', 1)
    open(p, 'w').write(s)
PY
(cd core && "$ANDROID_NDK_HOME/ndk-build" -j"$(nproc)" APP_ABI=arm64-v8a \
  APP_PLATFORM=android-26 APP_OPTIM=release)
mkdir -p "$WORK/apk/lib/arm64-v8a"
cp core/libs/arm64-v8a/libretro.so "$WORK/apk/lib/arm64-v8a/libmelonds.so"
"$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" \
  --strip-unneeded "$WORK/apk/lib/arm64-v8a/libmelonds.so" || true

echo "=== Puente Orange DS arm64-v8a ==="
"$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/clang" \
  --target=aarch64-linux-android26 -O3 -DNDEBUG -fPIC -shared \
  -march=armv8-a+simd -ffunction-sections -fdata-sections \
  -Wl,--gc-sections \
  -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/linux" \
  app/src/main/cpp/orange_ds_bridge.c \
  -o "$WORK/apk/lib/arm64-v8a/liborangeds.so" -ldl -llog -ljnigraphics
"$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" \
  --strip-unneeded "$WORK/apk/lib/arm64-v8a/liborangeds.so" || true

# 2) Recursos + manifiesto
BT="$ANDROID_HOME/build-tools/35.0.0"
PLATFORM="$ANDROID_HOME/platforms/android-35/android.jar"
"$BT/aapt2" compile --dir app/src/main/res -o "$WORK/res.zip"
"$BT/aapt2" link -o "$WORK/unsigned.apk" -I "$PLATFORM" \
  --manifest app/src/main/AndroidManifest.xml -A app/src/main/assets "$WORK/res.zip" \
  --java "$WORK/gen" --min-sdk-version 26 --target-sdk-version 35

# 3) Java -> dex
mkdir -p "$WORK/classes"
find app/src/main/java "$WORK/gen" -name '*.java' > "$WORK/sources.txt"
# junrar (RAR4/RAR5, UnRAR) + slf4j-api (MIT) + Commons Compress (Apache-2.0)
# XZ for Java (0BSD) y Commons IO (Apache-2.0) para .7z, en app/libs/
LIBS="$ROOT/app/libs/junrar-8.1.2.jar:$ROOT/app/libs/slf4j-api-2.0.17.jar:$ROOT/app/libs/commons-compress-1.26.1.jar:$ROOT/app/libs/xz-1.10.jar:$ROOT/app/libs/commons-io-2.16.1.jar"
javac -encoding UTF-8 -g:none -source 17 -target 17 -cp "$PLATFORM:$LIBS" -d "$WORK/classes" @"$WORK/sources.txt"
"$BT/d8" --lib "$PLATFORM" --min-api 26 --output "$WORK" $(find "$WORK/classes" -name '*.class') "$ROOT/app/libs/junrar-8.1.2.jar" "$ROOT/app/libs/slf4j-api-2.0.17.jar" "$ROOT/app/libs/commons-compress-1.26.1.jar" "$ROOT/app/libs/xz-1.10.jar" "$ROOT/app/libs/commons-io-2.16.1.jar"

# 4) Empaquetar, alinear y firmar
cp "$WORK/unsigned.apk" "$WORK/orange.apk"
cd "$WORK"
zip -q orange.apk classes.dex
zip -q -r orange.apk apk/lib
python3 - <<'PY'
import zipfile, shutil
src = zipfile.ZipFile('orange.apk')
out = zipfile.ZipFile('orange2.apk', 'w', zipfile.ZIP_DEFLATED)
for item in src.infolist():
    data = src.read(item.filename)
    name = item.filename
    if name.startswith('apk/lib/'):
        name = name[len('apk/'):]
    # Librerías y resources.arsc sin comprimir: Android 11+ rechaza
    # instalar APKs con resources.arsc comprimido (targetSdk >= 30).
    compress = zipfile.ZIP_STORED if name.endswith('.so') or name == 'resources.arsc' else zipfile.ZIP_DEFLATED
    out.writestr(zipfile.ZipInfo(name), data, compress_type=compress)
out.close(); src.close()
shutil.move('orange2.apk', 'orange.apk')
PY
cd "$ROOT"
"$BT/zipalign" -f -p 4 "$WORK/orange.apk" "$WORK/orange-aligned.apk"
KEYSTORE="${ORANGE_DS_KEYSTORE:-$HOME/workspace/orange-ds-signing/orange-ds.p12}"
if [ -n "${ORANGE_DS_KEYSTORE_PASSWORD:-}" ]; then
  PASS="$ORANGE_DS_KEYSTORE_PASSWORD"
else
  PASS="$(cat "$HOME/workspace/orange-ds-signing/password.txt")"
fi
VERSION="$(grep -o 'android:versionName="[^"]*"' app/src/main/AndroidManifest.xml | cut -d'"' -f2)"
OUT="$ROOT/Orange-DS-v$VERSION.apk"
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-type PKCS12 \
  --ks-pass "pass:$PASS" --key-pass "pass:$PASS" \
  --out "$OUT" "$WORK/orange-aligned.apk"
"$BT/apksigner" verify --print-certs "$OUT" | grep -E "DN:|SHA-256" || true
ls -lh "$OUT"
echo "APK listo: $OUT"
