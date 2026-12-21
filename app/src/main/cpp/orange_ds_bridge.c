// Orange DS — puente libretro propio hacia el núcleo melonDS (GPL-3.0).
// El núcleo se carga con dlopen desde libmelonds.so incluido en el APK.
#include <jni.h>
#include <dlfcn.h>
#include <stdlib.h>
#include <string.h>
#include <stdint.h>
#include <stdbool.h>
#include <pthread.h>
#include <stdio.h>
#include <android/bitmap.h>

struct retro_game_info { const char* path; const void* data; size_t size; const char* meta; };
struct retro_system_info { const char* library_name; const char* library_version; const char* valid_extensions; bool need_fullpath; bool block_extract; };
struct retro_game_geometry { unsigned base_width, base_height, max_width, max_height; float aspect_ratio; };
struct retro_system_timing { double fps; double sample_rate; };
struct retro_system_av_info { struct retro_game_geometry geometry; struct retro_system_timing timing; };
struct retro_variable { const char* key; const char* value; };

#define RETRO_ENVIRONMENT_GET_CAN_DUPE 3
#define RETRO_ENVIRONMENT_SET_MESSAGE 6
#define RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY 9
#define RETRO_ENVIRONMENT_SET_PIXEL_FORMAT 10
#define RETRO_ENVIRONMENT_SET_INPUT_DESCRIPTORS 11
#define RETRO_ENVIRONMENT_GET_VARIABLE 15
#define RETRO_ENVIRONMENT_SET_VARIABLES 16
#define RETRO_ENVIRONMENT_GET_VARIABLE_UPDATE 17
#define RETRO_ENVIRONMENT_GET_CORE_ASSETS_DIRECTORY 30
#define RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY 31
#define RETRO_ENVIRONMENT_SET_SYSTEM_AV_INFO 32
#define RETRO_ENVIRONMENT_SET_GEOMETRY 37
#define RETRO_ENVIRONMENT_GET_LANGUAGE 39
#define RETRO_ENVIRONMENT_GET_CORE_OPTIONS_VERSION 53
#define RETRO_ENVIRONMENT_SET_CORE_OPTIONS 54
#define RETRO_ENVIRONMENT_SET_CORE_OPTIONS_INTL 55
#define RETRO_ENVIRONMENT_SET_CORE_OPTIONS_DISPLAY 56
#define RETRO_ENVIRONMENT_SET_CORE_OPTIONS_V2 68
#define RETRO_ENVIRONMENT_SET_CORE_OPTIONS_V2_INTL 69
#define RETRO_MEMORY_SAVE_RAM 0

typedef bool (*retro_environment_t)(unsigned, void*);
typedef void (*retro_video_refresh_t)(const void*, unsigned, unsigned, size_t);
typedef void (*retro_audio_sample_t)(int16_t, int16_t);
typedef size_t (*retro_audio_sample_batch_t)(const int16_t*, size_t);
typedef void (*retro_input_poll_t)(void);
typedef int16_t (*retro_input_state_t)(unsigned, unsigned, unsigned, unsigned);

static void* core_handle = NULL;
static struct {
    void (*set_environment)(retro_environment_t);
    void (*set_video_refresh)(retro_video_refresh_t);
    void (*set_audio_sample)(retro_audio_sample_t);
    void (*set_audio_sample_batch)(retro_audio_sample_batch_t);
    void (*set_input_poll)(retro_input_poll_t);
    void (*set_input_state)(retro_input_state_t);
    void (*init)(void);
    void (*deinit)(void);
    void (*get_system_av_info)(struct retro_system_av_info*);
    void (*set_controller_port_device)(unsigned, unsigned);
    void (*reset)(void);
    void (*run)(void);
    bool (*load_game)(const struct retro_game_info*);
    void (*unload_game)(void);
    void* (*get_memory_data)(unsigned);
    size_t (*get_memory_size)(unsigned);
    size_t (*serialize_size)(void);
    bool (*serialize)(void*, size_t);
    bool (*unserialize)(const void*, size_t);
} R;

#define MAX_W 256
#define MAX_H 384
static uint32_t framebuf[MAX_W * MAX_H];
static unsigned frame_w = MAX_W, frame_h = MAX_H;
static volatile int buttons[16];
static volatile int touch_pressed = 0;
static volatile int skip_video = 0;
static volatile int touch_x = 0, touch_y = 0; // -32768..32767 sobre todo el frame
static char system_dir[1024] = "";
#define MAX_OPTS 16
static char opt_keys[MAX_OPTS][64];
static char opt_vals[MAX_OPTS][64];
static int opt_count = 0;
static char save_dir[1024] = "";
static int core_initialized = 0;
static int game_loaded = 0;

#define AUDIO_CAP (65536 * 2)
static int16_t audio_buf[AUDIO_CAP];
static volatile size_t audio_head = 0, audio_tail = 0;
static pthread_mutex_t audio_lock = PTHREAD_MUTEX_INITIALIZER;

static bool env_cb(unsigned cmd, void* data) {
    switch (cmd) {
        case RETRO_ENVIRONMENT_SET_PIXEL_FORMAT: {
            unsigned fmt = *(unsigned*)data; // 1 = XRGB8888
            return fmt == 1;
        }
        case RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY:
        case RETRO_ENVIRONMENT_GET_CORE_ASSETS_DIRECTORY:
            *(const char**)data = system_dir; return true;
        case RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY:
            *(const char**)data = save_dir; return true;
        case RETRO_ENVIRONMENT_GET_VARIABLE: {
            struct retro_variable* var = (struct retro_variable*)data;
            if (!var->key) { var->value = NULL; return false; }
            for (int i = 0; i < opt_count; i++)
                if (!strcmp(var->key, opt_keys[i])) { var->value = opt_vals[i]; return true; }
            // Perfil Rendimiento del prototipo: JIT + renderer por hilos, 1x, arranque directo.
            if (!strcmp(var->key, "melonds_jit_enable")) var->value = "enabled";
            else if (!strcmp(var->key, "melonds_threaded_renderer")) var->value = "enabled";
            else if (!strcmp(var->key, "melonds_boot_directly")) var->value = "enabled";
            else if (!strcmp(var->key, "melonds_screen_layout")) var->value = "Top/Bottom";
            else if (!strcmp(var->key, "melonds_touch_mode")) var->value = "Touch";
            else if (!strcmp(var->key, "melonds_opengl_renderer")) var->value = "disabled";
            else if (!strcmp(var->key, "melonds_console_mode")) var->value = "DS";
            else if (!strcmp(var->key, "melonds_jit_block_size")) var->value = "32";
            else if (!strcmp(var->key, "melonds_jit_branch_optimisations")) var->value = "enabled";
            else if (!strcmp(var->key, "melonds_jit_literal_optimisations")) var->value = "enabled";
            else if (!strcmp(var->key, "melonds_jit_fast_memory")) var->value = "enabled";
            else if (!strcmp(var->key, "melonds_audio_bitrate")) var->value = "Automatic";
            else if (!strcmp(var->key, "melonds_audio_interpolation")) var->value = "Linear";
            else if (!strcmp(var->key, "melonds_screen_gap")) var->value = "0";
            else if (!strcmp(var->key, "melonds_language")) var->value = "Spanish";
            else if (!strcmp(var->key, "melonds_use_fw_settings")) var->value = "disabled";
            else if (!strcmp(var->key, "melonds_dsi_sdcard")) var->value = "disabled";
            else if (!strcmp(var->key, "melonds_randomize_mac_address")) var->value = "disabled";
            else { var->value = NULL; return false; }
            return true;
        }
        case RETRO_ENVIRONMENT_GET_VARIABLE_UPDATE:
            *(bool*)data = false; return true;
        case RETRO_ENVIRONMENT_GET_CAN_DUPE:
            *(bool*)data = true; return true;
        case RETRO_ENVIRONMENT_GET_CORE_OPTIONS_VERSION:
            *(unsigned*)data = 0; return true;
        case RETRO_ENVIRONMENT_GET_LANGUAGE:
            *(unsigned*)data = 0; return true;
        case RETRO_ENVIRONMENT_SET_VARIABLES:
        case RETRO_ENVIRONMENT_SET_CORE_OPTIONS:
        case RETRO_ENVIRONMENT_SET_CORE_OPTIONS_INTL:
        case RETRO_ENVIRONMENT_SET_CORE_OPTIONS_V2:
        case RETRO_ENVIRONMENT_SET_CORE_OPTIONS_V2_INTL:
        case RETRO_ENVIRONMENT_SET_CORE_OPTIONS_DISPLAY:
        case RETRO_ENVIRONMENT_SET_INPUT_DESCRIPTORS:
        case RETRO_ENVIRONMENT_SET_GEOMETRY:
        case RETRO_ENVIRONMENT_SET_SYSTEM_AV_INFO:
        case RETRO_ENVIRONMENT_SET_MESSAGE:
            return true;
        default:
            return false;
    }
}

static void video_cb(const void* data, unsigned width, unsigned height, size_t pitch) {
    if (!data || width == 0 || height == 0) return;
    if (width > MAX_W) width = MAX_W;
    if (height > MAX_H) height = MAX_H;
    frame_w = width; frame_h = height;
    if (skip_video) return; // frameskip: el núcleo sigue, solo no copiamos el frame
    const uint8_t* src = (const uint8_t*)data;
    if (width == MAX_W && pitch == (size_t)width * 4) {
        memcpy(framebuf, src, (size_t)width * height * 4);
        return;
    }
    for (unsigned y = 0; y < height; y++)
        memcpy(framebuf + y * MAX_W, src + y * pitch, width * 4);
}

static void audio_push(const int16_t* samples, size_t frames) {
    if (!samples || frames == 0) return;
    size_t count = frames * 2;
    if (count >= AUDIO_CAP) { // conservar solo lo más reciente, alineado a estéreo
        samples += count - (AUDIO_CAP - 2);
        count = AUDIO_CAP - 2;
    }
    pthread_mutex_lock(&audio_lock);
    size_t used = (audio_head + AUDIO_CAP - audio_tail) % AUDIO_CAP;
    size_t free_space = AUDIO_CAP - 1 - used;
    if (count > free_space) {
        // Descartar audio viejo (no el nuevo) para no acumular latencia ni
        // reproducir sonido atrasado cuando la emulación va lenta.
        size_t drop = count - free_space;
        if (drop & 1) drop++;
        audio_tail = (audio_tail + drop) % AUDIO_CAP;
    }
    size_t first = AUDIO_CAP - audio_head;
    if (first > count) first = count;
    memcpy(audio_buf + audio_head, samples, first * sizeof(int16_t));
    if (count > first)
        memcpy(audio_buf, samples + first, (count - first) * sizeof(int16_t));
    audio_head = (audio_head + count) % AUDIO_CAP;
    pthread_mutex_unlock(&audio_lock);
}
static void audio_cb(int16_t l, int16_t r) { int16_t s[2] = {l, r}; audio_push(s, 1); }
static size_t audio_batch_cb(const int16_t* data, size_t frames) { audio_push(data, frames); return frames; }
static void input_poll_cb(void) {}
static int16_t input_state_cb(unsigned port, unsigned device, unsigned index, unsigned id) {
    (void)index;
    if (port != 0) return 0;
    if (device == 1 && id < 16) return buttons[id] ? 1 : 0; // JOYPAD
    if (device == 6) { // POINTER
        if (id == 0) return (int16_t)touch_x;
        if (id == 1) return (int16_t)touch_y;
        if (id == 2) return touch_pressed ? 1 : 0;
    }
    return 0;
}

#define SYM(name) do { R.name = dlsym(core_handle, "retro_" #name); if (!R.name) return JNI_FALSE; } while (0)

JNIEXPORT jboolean JNICALL
Java_com_zakponeck_orangeds_Native_loadCore(JNIEnv* env, jclass clazz, jstring corePath, jstring sysDir, jstring saveDir) {
    (void)clazz;
    const char* path = (*env)->GetStringUTFChars(env, corePath, NULL);
    const char* sd = (*env)->GetStringUTFChars(env, sysDir, NULL);
    const char* vd = (*env)->GetStringUTFChars(env, saveDir, NULL);
    strncpy(system_dir, sd, sizeof(system_dir) - 1);
    strncpy(save_dir, vd, sizeof(save_dir) - 1);
    if (!core_handle) core_handle = dlopen(path, RTLD_NOW | RTLD_LOCAL);
    (*env)->ReleaseStringUTFChars(env, corePath, path);
    (*env)->ReleaseStringUTFChars(env, sysDir, sd);
    (*env)->ReleaseStringUTFChars(env, saveDir, vd);
    if (!core_handle) return JNI_FALSE;
    SYM(set_environment); SYM(set_video_refresh); SYM(set_audio_sample);
    SYM(set_audio_sample_batch); SYM(set_input_poll); SYM(set_input_state);
    SYM(init); SYM(deinit); SYM(get_system_av_info);
    SYM(set_controller_port_device); SYM(reset); SYM(run);
    SYM(load_game); SYM(unload_game); SYM(get_memory_data); SYM(get_memory_size);
    SYM(serialize_size); SYM(serialize); SYM(unserialize);
    if (core_initialized) return JNI_TRUE; // ya inicializado: no re-init
    R.set_environment(env_cb);
    R.set_video_refresh(video_cb);
    R.set_audio_sample(audio_cb);
    R.set_audio_sample_batch(audio_batch_cb);
    R.set_input_poll(input_poll_cb);
    R.set_input_state(input_state_cb);
    R.init();
    core_initialized = 1;
    R.set_controller_port_device(0, 1);
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_zakponeck_orangeds_Native_loadGame(JNIEnv* env, jclass clazz, jstring romPath) {
    (void)clazz;
    if (!core_initialized || !R.load_game) return JNI_FALSE;
    const char* path = (*env)->GetStringUTFChars(env, romPath, NULL);
    if (!path) return JNI_FALSE;
    FILE* f = fopen(path, "rb");
    if (!f) { (*env)->ReleaseStringUTFChars(env, romPath, path); return JNI_FALSE; }
    if (fseek(f, 0, SEEK_END) != 0) {
        fclose(f); (*env)->ReleaseStringUTFChars(env, romPath, path); return JNI_FALSE;
    }
    long size = ftell(f);
    if (size < 512 || size > 1024L * 1024 * 1024 || fseek(f, 0, SEEK_SET) != 0) {
        fclose(f); (*env)->ReleaseStringUTFChars(env, romPath, path); return JNI_FALSE;
    }
    void* data = malloc(size);
    if (!data || fread(data, 1, size, f) != (size_t)size) {
        fclose(f); free(data);
        (*env)->ReleaseStringUTFChars(env, romPath, path);
        return JNI_FALSE;
    }
    fclose(f);
    struct retro_game_info info = { path, data, (size_t)size, NULL };
    bool ok = R.load_game(&info);
    game_loaded = ok ? 1 : 0;
    free(data);
    (*env)->ReleaseStringUTFChars(env, romPath, path);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_zakponeck_orangeds_Native_runFrame(JNIEnv* env, jclass clazz) {
    (void)env; (void)clazz;
    if (core_initialized && game_loaded && R.run) R.run();
}

JNIEXPORT jint JNICALL
Java_com_zakponeck_orangeds_Native_copyFrame(JNIEnv* env, jclass clazz, jobject buffer) {
    (void)clazz;
    void* dst = (*env)->GetDirectBufferAddress(env, buffer);
    if (!dst) return 0;
    uint32_t* out = (uint32_t*)dst;
    for (unsigned y = 0; y < frame_h; y++) {
        const uint32_t* src = framebuf + y * MAX_W;
        uint32_t* row = out + y * frame_w;
        for (unsigned x = 0; x < frame_w; x++) {
            uint32_t p = src[x]; // XRGB8888 del núcleo
            // Android ARGB_8888 en memoria es RGBA: hay que intercambiar R/B.
            row[x] = 0xFF000000u | ((p & 0x000000FFu) << 16) |
                     (p & 0x0000FF00u) | ((p >> 16) & 0x000000FFu);
        }
    }
    return (jint)(frame_w | (frame_h << 16));
}

JNIEXPORT jint JNICALL
Java_com_zakponeck_orangeds_Native_drainAudio(JNIEnv* env, jclass clazz, jshortArray out) {
    (void)clazz;
    jsize cap = (*env)->GetArrayLength(env, out);
    int16_t tmp[8192];
    size_t want = (size_t)cap;
    if (want > sizeof(tmp) / sizeof(tmp[0])) want = sizeof(tmp) / sizeof(tmp[0]);
    if (want & 1) want--;
    pthread_mutex_lock(&audio_lock);
    size_t avail = (audio_head + AUDIO_CAP - audio_tail) % AUDIO_CAP;
    size_t n = avail < want ? avail : want;
    if (n & 1) n--;
    size_t first = AUDIO_CAP - audio_tail;
    if (first > n) first = n;
    memcpy(tmp, audio_buf + audio_tail, first * sizeof(int16_t));
    if (n > first) memcpy(tmp + first, audio_buf, (n - first) * sizeof(int16_t));
    audio_tail = (audio_tail + n) % AUDIO_CAP;
    pthread_mutex_unlock(&audio_lock);
    if (n) (*env)->SetShortArrayRegion(env, out, 0, (jsize)n, tmp);
    return (jint)n;
}

JNIEXPORT void JNICALL
Java_com_zakponeck_orangeds_Native_setButton(JNIEnv* env, jclass clazz, jint id, jboolean pressed) {
    (void)env; (void)clazz;
    if (id >= 0 && id < 16) buttons[id] = pressed ? 1 : 0;
}

JNIEXPORT void JNICALL
Java_com_zakponeck_orangeds_Native_setTouch(JNIEnv* env, jclass clazz, jboolean pressed, jint x, jint y) {
    (void)env; (void)clazz;
    touch_pressed = pressed ? 1 : 0;
    if (x < -32767) x = -32767; else if (x > 32767) x = 32767;
    if (y < -32767) y = -32767; else if (y > 32767) y = 32767;
    touch_x = x; touch_y = y;
}

JNIEXPORT void JNICALL
Java_com_zakponeck_orangeds_Native_reset(JNIEnv* env, jclass clazz) {
    (void)env; (void)clazz;
    if (core_initialized && game_loaded && R.reset) R.reset();
}

JNIEXPORT jbyteArray JNICALL
Java_com_zakponeck_orangeds_Native_getSaveRam(JNIEnv* env, jclass clazz) {
    (void)clazz;
    if (!core_initialized || !game_loaded || !R.get_memory_size) return NULL;
    size_t size = R.get_memory_size(RETRO_MEMORY_SAVE_RAM);
    void* data = R.get_memory_data(RETRO_MEMORY_SAVE_RAM);
    if (!size || !data) return NULL;
    jbyteArray arr = (*env)->NewByteArray(env, (jsize)size);
    (*env)->SetByteArrayRegion(env, arr, 0, (jsize)size, (jbyte*)data);
    return arr;
}

JNIEXPORT void JNICALL
Java_com_zakponeck_orangeds_Native_setSaveRam(JNIEnv* env, jclass clazz, jbyteArray data) {
    (void)clazz;
    if (!core_initialized || !game_loaded || !R.get_memory_size || !data) return;
    size_t size = R.get_memory_size(RETRO_MEMORY_SAVE_RAM);
    void* dst = R.get_memory_data(RETRO_MEMORY_SAVE_RAM);
    if (!size || !dst) return;
    jsize len = (*env)->GetArrayLength(env, data);
    if ((size_t)len > size) len = (jsize)size;
    (*env)->GetByteArrayRegion(env, data, 0, len, (jbyte*)dst);
}


JNIEXPORT jint JNICALL
Java_com_zakponeck_orangeds_Native_copyFrameToBitmap(JNIEnv* env, jclass clazz, jobject bitmap) {
    (void)clazz;
    AndroidBitmapInfo info;
    void* pixels = NULL;
    if (AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS) return 0;
    if (info.format != ANDROID_BITMAP_FORMAT_RGBA_8888) return 0;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS) return 0;
    unsigned w = frame_w < info.width ? frame_w : info.width;
    unsigned h = frame_h < info.height ? frame_h : info.height;
    for (unsigned y = 0; y < h; y++) {
        const uint32_t* __restrict__ src = framebuf + y * MAX_W;
        uint32_t* __restrict__ row = (uint32_t*)((uint8_t*)pixels + y * info.stride);
        for (unsigned x = 0; x < w; x++) {
            uint32_t p = src[x]; // XRGB8888 -> RGBA8888 en memoria Android
            row[x] = 0xFF000000u | ((p & 0x000000FFu) << 16) |
                     (p & 0x0000FF00u) | ((p >> 16) & 0x000000FFu);
        }
    }
    AndroidBitmap_unlockPixels(env, bitmap);
    return (jint)(frame_w | (frame_h << 16));
}

JNIEXPORT void JNICALL
Java_com_zakponeck_orangeds_Native_setSkipVideo(JNIEnv* env, jclass clazz, jboolean skip) {
    (void)env; (void)clazz; skip_video = skip ? 1 : 0;
}

JNIEXPORT jint JNICALL
Java_com_zakponeck_orangeds_Native_getSampleRate(JNIEnv* env, jclass clazz) {
    (void)env; (void)clazz;
    if (!core_initialized || !R.get_system_av_info) return 32768;
    struct retro_system_av_info info;
    memset(&info, 0, sizeof(info));
    R.get_system_av_info(&info);
    return info.timing.sample_rate > 0 ? (jint)(info.timing.sample_rate + 0.5) : 32768;
}

JNIEXPORT jdouble JNICALL
Java_com_zakponeck_orangeds_Native_getFps(JNIEnv* env, jclass clazz) {
    (void)env; (void)clazz;
    if (!core_initialized || !R.get_system_av_info) return 59.826;
    struct retro_system_av_info info;
    memset(&info, 0, sizeof(info));
    R.get_system_av_info(&info);
    return info.timing.fps > 0 ? info.timing.fps : 59.826;
}

JNIEXPORT void JNICALL
Java_com_zakponeck_orangeds_Native_unload(JNIEnv* env, jclass clazz) {
    (void)env; (void)clazz;
    // Descarga idempotente: un doble unload ya no llama al núcleo dos veces.
    if (game_loaded && R.unload_game) R.unload_game();
    game_loaded = 0;
    if (core_initialized && R.deinit) R.deinit();
    core_initialized = 0;
    memset((void*)buttons, 0, sizeof(buttons));
    touch_pressed = 0;
    pthread_mutex_lock(&audio_lock);
    audio_head = audio_tail = 0;
    pthread_mutex_unlock(&audio_lock);
}

JNIEXPORT void JNICALL
Java_com_zakponeck_orangeds_Native_setOption(JNIEnv* env, jclass clazz, jstring key, jstring value) {
    (void)clazz;
    const char* k = (*env)->GetStringUTFChars(env, key, NULL);
    const char* v = (*env)->GetStringUTFChars(env, value, NULL);
    int slot = -1;
    for (int i = 0; i < opt_count; i++) if (!strcmp(k, opt_keys[i])) slot = i;
    if (slot < 0 && opt_count < MAX_OPTS) slot = opt_count++;
    if (slot >= 0) {
        strncpy(opt_keys[slot], k, 63); opt_keys[slot][63] = 0;
        strncpy(opt_vals[slot], v, 63); opt_vals[slot][63] = 0;
    }
    (*env)->ReleaseStringUTFChars(env, key, k);
    (*env)->ReleaseStringUTFChars(env, value, v);
}

JNIEXPORT jint JNICALL
Java_com_zakponeck_orangeds_Native_serializeSize(JNIEnv* env, jclass clazz) {
    (void)env; (void)clazz;
    if (!core_initialized || !game_loaded || !R.serialize_size) return 0;
    size_t size = R.serialize_size();
    return size > 0x7fffffff ? 0 : (jint)size;
}

JNIEXPORT jbyteArray JNICALL
Java_com_zakponeck_orangeds_Native_serializeState(JNIEnv* env, jclass clazz) {
    (void)clazz;
    if (!core_initialized || !game_loaded || !R.serialize_size || !R.serialize) return NULL;
    size_t size = R.serialize_size();
    if (!size || size > 64 * 1024 * 1024) return NULL;
    void* data = malloc(size);
    if (!data) return NULL;
    if (!R.serialize(data, size)) { free(data); return NULL; }
    jbyteArray arr = (*env)->NewByteArray(env, (jsize)size);
    if (arr) (*env)->SetByteArrayRegion(env, arr, 0, (jsize)size, (jbyte*)data);
    free(data);
    return arr;
}

JNIEXPORT jboolean JNICALL
Java_com_zakponeck_orangeds_Native_unserializeState(JNIEnv* env, jclass clazz, jbyteArray data) {
    (void)clazz;
    if (!core_initialized || !game_loaded || !R.unserialize || !data) return JNI_FALSE;
    jsize len = (*env)->GetArrayLength(env, data);
    void* buf = malloc(len > 0 ? len : 1);
    if (!buf) return JNI_FALSE;
    (*env)->GetByteArrayRegion(env, data, 0, len, (jbyte*)buf);
    bool ok = R.unserialize(buf, (size_t)len);
    free(buf);
    return ok ? JNI_TRUE : JNI_FALSE;
}
