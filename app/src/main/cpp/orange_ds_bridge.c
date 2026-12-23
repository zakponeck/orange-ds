// Orange DS — puente libretro propio hacia el núcleo melonDS (GPL-3.0).
// El núcleo se carga con dlopen desde libmelonds.so incluido en el APK.
// v2.0: framebuffer dinámico (híbrido 772x384 y más), opciones con
// variable-update, username/language en español, analógico derecho,
// botones 12 mic / 13 swap / 14 lid / 15 touch, trucos seguros y
// loadGameSpecial (DS + GBA en slot 2). Renderer software 1x: no hay
// OpenGL ni resolución interna en esta ruta (el OpenGL del núcleo es
// GLSL 140 / GL core 3.1 de escritorio, no GLES de Android; la GPU se
// usa en la presentación OpenGL ES 3.0 de Java, v2.11).
// v2.11: feedMicPcm (voz real 44.1 kHz al MicInputFrame del núcleo vía
// símbolo orange_ds_mic_feed del parche en build.sh) y readSystemRam
// (MainRAM solo lectura para RetroAchievements local en juego).
#include <jni.h>
#include <dlfcn.h>
#include <stdlib.h>
#include <string.h>
#include <stdint.h>
#include <stdbool.h>
#include <pthread.h>
#include <stdio.h>
#include <stdarg.h>
#include <ctype.h>
#include <android/bitmap.h>
#include <android/log.h>

struct retro_game_info { const char* path; const void* data; size_t size; const char* meta; };
struct retro_system_info { const char* library_name; const char* library_version; const char* valid_extensions; bool need_fullpath; bool block_extract; };
struct retro_game_geometry { unsigned base_width, base_height, max_width, max_height; float aspect_ratio; };
struct retro_system_timing { double fps; double sample_rate; };
struct retro_system_av_info { struct retro_game_geometry geometry; struct retro_system_timing timing; };
struct retro_variable { const char* key; const char* value; };
struct retro_log_callback { void (*log)(unsigned level, const char* fmt, ...); };

#define RETRO_ENVIRONMENT_GET_CAN_DUPE 3
#define RETRO_ENVIRONMENT_SET_MESSAGE 6
#define RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY 9
#define RETRO_ENVIRONMENT_SET_PIXEL_FORMAT 10
#define RETRO_ENVIRONMENT_SET_INPUT_DESCRIPTORS 11
#define RETRO_ENVIRONMENT_GET_VARIABLE 15
#define RETRO_ENVIRONMENT_SET_VARIABLES 16
#define RETRO_ENVIRONMENT_GET_VARIABLE_UPDATE 17
#define RETRO_ENVIRONMENT_GET_LOG_INTERFACE 27
#define RETRO_ENVIRONMENT_GET_CORE_ASSETS_DIRECTORY 30
#define RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY 31
#define RETRO_ENVIRONMENT_SET_SYSTEM_AV_INFO 32
#define RETRO_ENVIRONMENT_SET_SUBSYSTEM_INFO 34
#define RETRO_ENVIRONMENT_SET_CONTROLLER_INFO 35
#define RETRO_ENVIRONMENT_SET_GEOMETRY 37
#define RETRO_ENVIRONMENT_GET_USERNAME 38
#define RETRO_ENVIRONMENT_GET_LANGUAGE 39
#define RETRO_ENVIRONMENT_GET_CORE_OPTIONS_VERSION 53
#define RETRO_ENVIRONMENT_SET_CORE_OPTIONS 54
#define RETRO_ENVIRONMENT_SET_CORE_OPTIONS_INTL 55
#define RETRO_ENVIRONMENT_SET_CORE_OPTIONS_DISPLAY 56
#define RETRO_ENVIRONMENT_GET_MESSAGE_INTERFACE_VERSION 59
#define RETRO_ENVIRONMENT_SET_MESSAGE_EXT 60
#define RETRO_ENVIRONMENT_SET_CORE_OPTIONS_V2 68
#define RETRO_ENVIRONMENT_SET_CORE_OPTIONS_V2_INTL 69
#define RETRO_ENVIRONMENT_GET_INPUT_BITMASKS (51 | 0x10000)
#define RETRO_MEMORY_SAVE_RAM 0
#define RETRO_MEMORY_SYSTEM_RAM 2
#define RETRO_LANGUAGE_SPANISH 3
#define SLOT_1_2_BOOT 1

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
    bool (*load_game_special)(unsigned, const struct retro_game_info*, size_t);
    void (*unload_game)(void);
    void* (*get_memory_data)(unsigned);
    size_t (*get_memory_size)(unsigned);
    size_t (*serialize_size)(void);
    bool (*serialize)(void*, size_t);
    bool (*unserialize)(const void*, size_t);
    void (*cheat_reset)(void);
    void (*cheat_set)(unsigned, bool, const char*);
} R;

// Framebuffer dinámico: mínimo 772x416 (híbrido ratio 2 = 772x384, con
// margen), crece si el núcleo entrega algo mayor y se acota a un máximo
// sano para que un tamaño corrupto no agote la memoria.
#define FB_MIN_W 772
#define FB_MIN_H 416
#define FB_MAX_W 4096
#define FB_MAX_H 4096
#define FB_MAX_PIXELS (16u * 1024u * 1024u)
static uint32_t* framebuf = NULL;
static size_t framebuf_cap = 0; // píxeles
static unsigned frame_w = 256, frame_h = 384;
static pthread_mutex_t frame_lock = PTHREAD_MUTEX_INITIALIZER;

// Botones libretro: 0 B,1 Y,2 Select,3 Start,4-7 cruceta,8 A,9 X,
// 10 L,11 R,12 L2 micrófono,13 R2 swap,14 L3 tapa,15 R3 touch.
static volatile int buttons[16];
static volatile int touch_pressed = 0;
static volatile int skip_video = 0;
static volatile int touch_x = 0, touch_y = 0; // -32768..32767 sobre todo el frame
static volatile int analog_rx = 0, analog_ry = 0; // analógico derecho
static volatile int analog_lx = 0, analog_ly = 0; // izquierdo (por si acaso)
static char system_dir[1024] = "";
#define MAX_OPTS 48
static char opt_keys[MAX_OPTS][64];
static char opt_vals[MAX_OPTS][128];
static int opt_count = 0;
static volatile int variable_update = 0;
static char save_dir[1024] = "";
static int core_initialized = 0;
// v2.11: puente PCM opcional del núcleo parcheado (build.sh). Si el
// núcleo no lo trae, feedMicPcm devuelve false y Java cae a soplido.
static bool (*mic_feed_fn)(const int16_t*, int) = NULL;
static int game_loaded = 0;

#define AUDIO_CAP (65536 * 2)
static int16_t audio_buf[AUDIO_CAP];
static volatile size_t audio_head = 0, audio_tail = 0;
static pthread_mutex_t audio_lock = PTHREAD_MUTEX_INITIALIZER;

static void core_log(unsigned level, const char* fmt, ...) {
    (void)level;
    char buf[1024];
    va_list ap;
    va_start(ap, fmt);
    vsnprintf(buf, sizeof(buf), fmt, ap);
    va_end(ap);
    __android_log_print(ANDROID_LOG_INFO, "OrangeDS-core", "%s", buf);
}

// Valores por defecto de las opciones del núcleo (software 1x, sin GL).
// Java fija las suyas con setOption antes de cargar; esto solo cubre lo
// que Java no toque.
static const struct { const char* key; const char* value; } OPT_DEFAULTS[] = {
    { "melonds_console_mode", "DS" },
    { "melonds_boot_directly", "enabled" },
    { "melonds_use_fw_settings", "disabled" },
    { "melonds_language", "Spanish" },
    { "melonds_randomize_mac_address", "disabled" },
    { "melonds_dsi_sdcard", "disabled" },
    { "melonds_threaded_renderer", "enabled" },
    { "melonds_opengl_renderer", "disabled" },
    { "melonds_opengl_resolution", "1x native (256x192)" },
    { "melonds_opengl_better_polygons", "disabled" },
    { "melonds_opengl_filtering", "nearest" },
    { "melonds_mic_input", "Blow Noise" },
    { "melonds_audio_bitrate", "Automatic" },
    { "melonds_audio_interpolation", "Linear" },
    { "melonds_touch_mode", "Touch" },
    { "melonds_swapscreen_mode", "Toggle" },
    { "melonds_screen_layout", "Top/Bottom" },
    { "melonds_screen_gap", "0" },
    { "melonds_hybrid_small_screen", "Bottom" },
    { "melonds_hybrid_ratio", "2" },
    { "melonds_jit_enable", "enabled" },
    { "melonds_jit_block_size", "32" },
    { "melonds_jit_branch_optimisations", "enabled" },
    { "melonds_jit_literal_optimisations", "enabled" },
    { "melonds_jit_fast_memory", "enabled" },
    { NULL, NULL },
};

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
        case RETRO_ENVIRONMENT_GET_USERNAME:
            *(const char**)data = "Brandon"; return true;
        case RETRO_ENVIRONMENT_GET_LANGUAGE:
            *(unsigned*)data = RETRO_LANGUAGE_SPANISH; return true;
        case RETRO_ENVIRONMENT_GET_LOG_INTERFACE:
            ((struct retro_log_callback*)data)->log = core_log; return true;
        case RETRO_ENVIRONMENT_GET_INPUT_BITMASKS:
            return true; // input_state_cb responde al id 256 (máscara)
        case RETRO_ENVIRONMENT_GET_VARIABLE: {
            struct retro_variable* var = (struct retro_variable*)data;
            if (!var->key) { var->value = NULL; return false; }
            for (int i = 0; i < opt_count; i++)
                if (!strcmp(var->key, opt_keys[i])) { var->value = opt_vals[i]; return true; }
            for (int i = 0; OPT_DEFAULTS[i].key; i++)
                if (!strcmp(var->key, OPT_DEFAULTS[i].key)) {
                    var->value = OPT_DEFAULTS[i].value; return true;
                }
            var->value = NULL; return false;
        }
        case RETRO_ENVIRONMENT_GET_VARIABLE_UPDATE:
            // El núcleo pregunta cada frame; solo se avisa una vez por
            // cambio para que relea opciones (layout, mic, etc.).
            *(bool*)data = variable_update ? true : false;
            variable_update = 0;
            return true;
        case RETRO_ENVIRONMENT_GET_CAN_DUPE:
            *(bool*)data = true; return true;
        case RETRO_ENVIRONMENT_GET_CORE_OPTIONS_VERSION:
            *(unsigned*)data = 2; return true;
        case RETRO_ENVIRONMENT_GET_MESSAGE_INTERFACE_VERSION:
            *(unsigned*)data = 1; return true;
        case RETRO_ENVIRONMENT_SET_VARIABLES:
        case RETRO_ENVIRONMENT_SET_CORE_OPTIONS:
        case RETRO_ENVIRONMENT_SET_CORE_OPTIONS_INTL:
        case RETRO_ENVIRONMENT_SET_CORE_OPTIONS_V2:
        case RETRO_ENVIRONMENT_SET_CORE_OPTIONS_V2_INTL:
        case RETRO_ENVIRONMENT_SET_CORE_OPTIONS_DISPLAY:
        case RETRO_ENVIRONMENT_SET_INPUT_DESCRIPTORS:
        case RETRO_ENVIRONMENT_SET_GEOMETRY:
        case RETRO_ENVIRONMENT_SET_SYSTEM_AV_INFO:
        case RETRO_ENVIRONMENT_SET_SUBSYSTEM_INFO:
        case RETRO_ENVIRONMENT_SET_CONTROLLER_INFO:
        case RETRO_ENVIRONMENT_SET_MESSAGE:
        case RETRO_ENVIRONMENT_SET_MESSAGE_EXT:
            return true;
        default:
            return false;
    }
}

static bool ensure_framebuf(unsigned width, unsigned height) {
    size_t need = (size_t)width * height;
    size_t min_cap = (size_t)FB_MIN_W * FB_MIN_H;
    if (need < min_cap) need = min_cap;
    if (framebuf && framebuf_cap >= need) return true;
    uint32_t* nb = (uint32_t*)realloc(framebuf, need * sizeof(uint32_t));
    if (!nb) return false;
    framebuf = nb;
    framebuf_cap = need;
    return true;
}

static void video_cb(const void* data, unsigned width, unsigned height, size_t pitch) {
    if (!data || width == 0 || height == 0) return;
    if (width > FB_MAX_W || height > FB_MAX_H) return;
    if ((size_t)width * height > FB_MAX_PIXELS) return;
    if (pitch < (size_t)width * 4) return;
    pthread_mutex_lock(&frame_lock);
    if (!ensure_framebuf(width, height)) {
        pthread_mutex_unlock(&frame_lock);
        return;
    }
    frame_w = width; frame_h = height;
    if (!skip_video) { // frameskip: el núcleo sigue, solo no copiamos
        // Convertir una sola vez XRGB8888 -> RGBA8888 (memoria Android);
        // antes se copiaba y luego se convertía al pasar al Bitmap.
        const uint8_t* src = (const uint8_t*)data;
        for (unsigned y = 0; y < height; y++) {
            const uint32_t* __restrict__ in =
                (const uint32_t*)(src + y * pitch);
            uint32_t* __restrict__ out = framebuf + (size_t)y * width;
            for (unsigned x = 0; x < width; x++) {
                uint32_t px = in[x];
                out[x] = 0xFF000000u | ((px & 0x000000FFu) << 16) |
                         (px & 0x0000FF00u) | ((px >> 16) & 0x000000FFu);
            }
        }
    }
    pthread_mutex_unlock(&frame_lock);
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
    if (port != 0) return 0;
    if (device == 1) { // JOYPAD
        if (id == 256) { // máscara completa (GET_INPUT_BITMASKS)
            int mask = 0;
            for (int i = 0; i < 16; i++) if (buttons[i]) mask |= (1 << i);
            return (int16_t)mask;
        }
        if (id < 16) return buttons[id] ? 1 : 0;
        return 0;
    }
    if (device == 5) { // ANALOG: índice 0 izquierdo, 1 derecho
        if (index == 1) {
            if (id == 0) return (int16_t)analog_rx;
            if (id == 1) return (int16_t)analog_ry;
        } else if (index == 0) {
            if (id == 0) return (int16_t)analog_lx;
            if (id == 1) return (int16_t)analog_ly;
        }
        return 0;
    }
    if (device == 6) { // POINTER
        if (id == 0) return (int16_t)touch_x;
        if (id == 1) return (int16_t)touch_y;
        if (id == 2) return touch_pressed ? 1 : 0;
    }
    return 0;
}

#define SYM(name) do { R.name = dlsym(core_handle, "retro_" #name); if (!R.name) return JNI_FALSE; } while (0)
#define SYM_OPT(name) do { R.name = dlsym(core_handle, "retro_" #name); } while (0)

JNIEXPORT jboolean JNICALL
Java_com_zakponeck_orangeds_Native_loadCore(JNIEnv* env, jclass clazz, jstring corePath, jstring sysDir, jstring saveDir) {
    (void)clazz;
    if (!corePath || !sysDir || !saveDir) return JNI_FALSE;
    const char* path = (*env)->GetStringUTFChars(env, corePath, NULL);
    const char* sd = (*env)->GetStringUTFChars(env, sysDir, NULL);
    const char* vd = (*env)->GetStringUTFChars(env, saveDir, NULL);
    if (!path || !sd || !vd) {
        if (path) (*env)->ReleaseStringUTFChars(env, corePath, path);
        if (sd) (*env)->ReleaseStringUTFChars(env, sysDir, sd);
        if (vd) (*env)->ReleaseStringUTFChars(env, saveDir, vd);
        return JNI_FALSE;
    }
    strncpy(system_dir, sd, sizeof(system_dir) - 1);
    system_dir[sizeof(system_dir) - 1] = 0;
    strncpy(save_dir, vd, sizeof(save_dir) - 1);
    save_dir[sizeof(save_dir) - 1] = 0;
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
    SYM_OPT(load_game_special); SYM_OPT(cheat_reset); SYM_OPT(cheat_set);
    mic_feed_fn = (bool (*)(const int16_t*, int))
        dlsym(core_handle, "orange_ds_mic_feed");
    pthread_mutex_lock(&frame_lock);
    ensure_framebuf(FB_MIN_W, FB_MIN_H);
    pthread_mutex_unlock(&frame_lock);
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

// Lee un archivo completo con tope de tamaño; NULL si falla.
static void* read_whole_file(const char* path, long min_size, long max_size, long* out_size) {
    FILE* f = fopen(path, "rb");
    if (!f) return NULL;
    if (fseek(f, 0, SEEK_END) != 0) { fclose(f); return NULL; }
    long size = ftell(f);
    if (size < min_size || size > max_size || fseek(f, 0, SEEK_SET) != 0) {
        fclose(f); return NULL;
    }
    void* data = malloc(size > 0 ? size : 1);
    if (!data || fread(data, 1, size, f) != (size_t)size) {
        fclose(f); free(data); return NULL;
    }
    fclose(f);
    *out_size = size;
    return data;
}

JNIEXPORT jboolean JNICALL
Java_com_zakponeck_orangeds_Native_loadGame(JNIEnv* env, jclass clazz, jstring romPath) {
    (void)clazz;
    if (!core_initialized || !R.load_game || !romPath) return JNI_FALSE;
    const char* path = (*env)->GetStringUTFChars(env, romPath, NULL);
    if (!path) return JNI_FALSE;
    long size = 0;
    void* data = read_whole_file(path, 512, 1024L * 1024 * 1024, &size);
    if (!data) { (*env)->ReleaseStringUTFChars(env, romPath, path); return JNI_FALSE; }
    struct retro_game_info info = { path, data, (size_t)size, NULL };
    bool ok = R.load_game(&info);
    game_loaded = ok ? 1 : 0;
    free(data);
    (*env)->ReleaseStringUTFChars(env, romPath, path);
    return ok ? JNI_TRUE : JNI_FALSE;
}

// DS en slot 1 + GBA en slot 2 (subsystem SLOT_1_2_BOOT del núcleo).
// Si no hay GBA o el núcleo no trae el símbolo, cae a loadGame normal.
JNIEXPORT jboolean JNICALL
Java_com_zakponeck_orangeds_Native_loadGameSpecial(JNIEnv* env, jclass clazz,
        jstring romPath, jstring gbaPath) {
    (void)clazz;
    if (!core_initialized || !romPath) return JNI_FALSE;
    if (!gbaPath || !R.load_game_special)
        return Java_com_zakponeck_orangeds_Native_loadGame(env, clazz, romPath);
    const char* path = (*env)->GetStringUTFChars(env, romPath, NULL);
    const char* gba = (*env)->GetStringUTFChars(env, gbaPath, NULL);
    if (!path || !gba || !gba[0]) {
        if (path) (*env)->ReleaseStringUTFChars(env, romPath, path);
        if (gba) (*env)->ReleaseStringUTFChars(env, gbaPath, gba);
        return Java_com_zakponeck_orangeds_Native_loadGame(env, clazz, romPath);
    }
    long ds_size = 0, gba_size = 0;
    void* ds_data = read_whole_file(path, 512, 1024L * 1024 * 1024, &ds_size);
    void* gba_data = ds_data
        ? read_whole_file(gba, 256, 64L * 1024 * 1024, &gba_size) : NULL;
    if (!ds_data || !gba_data) {
        free(ds_data); free(gba_data);
        (*env)->ReleaseStringUTFChars(env, romPath, path);
        (*env)->ReleaseStringUTFChars(env, gbaPath, gba);
        return JNI_FALSE;
    }
    struct retro_game_info infos[2] = {
        { path, ds_data, (size_t)ds_size, NULL },
        { gba, gba_data, (size_t)gba_size, NULL },
    };
    bool ok = R.load_game_special(SLOT_1_2_BOOT, infos, 2);
    game_loaded = ok ? 1 : 0;
    free(ds_data);
    free(gba_data);
    (*env)->ReleaseStringUTFChars(env, romPath, path);
    (*env)->ReleaseStringUTFChars(env, gbaPath, gba);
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
    jlong cap = (*env)->GetDirectBufferCapacity(env, buffer);
    pthread_mutex_lock(&frame_lock);
    if (!framebuf || cap < (jlong)frame_w * frame_h * 4) {
        pthread_mutex_unlock(&frame_lock);
        return 0;
    }
    memcpy(dst, framebuf, (size_t)frame_w * frame_h * 4); // ya RGBA
    jint wh = (jint)(frame_w | (frame_h << 16));
    pthread_mutex_unlock(&frame_lock);
    return wh;
}

JNIEXPORT jint JNICALL
Java_com_zakponeck_orangeds_Native_drainAudio(JNIEnv* env, jclass clazz, jshortArray out) {
    (void)clazz;
    if (!out) return 0;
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

static int clamp_axis(jint v) {
    if (v < -32767) return -32767;
    if (v > 32767) return 32767;
    return v;
}

JNIEXPORT void JNICALL
Java_com_zakponeck_orangeds_Native_setAnalogRight(JNIEnv* env, jclass clazz, jint x, jint y) {
    (void)env; (void)clazz;
    analog_rx = clamp_axis(x);
    analog_ry = clamp_axis(y);
}

JNIEXPORT void JNICALL
Java_com_zakponeck_orangeds_Native_setAnalogLeft(JNIEnv* env, jclass clazz, jint x, jint y) {
    (void)env; (void)clazz;
    analog_lx = clamp_axis(x);
    analog_ly = clamp_axis(y);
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
    if (arr) (*env)->SetByteArrayRegion(env, arr, 0, (jsize)size, (jbyte*)data);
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
    pthread_mutex_lock(&frame_lock);
    jint wh = 0;
    if (framebuf) {
        unsigned w = frame_w < info.width ? frame_w : info.width;
        unsigned h = frame_h < info.height ? frame_h : info.height;
        for (unsigned y = 0; y < h; y++) {
            const uint32_t* __restrict__ src = framebuf + (size_t)y * frame_w;
            uint32_t* __restrict__ row = (uint32_t*)((uint8_t*)pixels + y * info.stride);
            memcpy(row, src, (size_t)w * 4); // ya RGBA8888
        }
        wh = (jint)(frame_w | (frame_h << 16));
    }
    pthread_mutex_unlock(&frame_lock);
    AndroidBitmap_unlockPixels(env, bitmap);
    return wh;
}

JNIEXPORT void JNICALL
Java_com_zakponeck_orangeds_Native_setSkipVideo(JNIEnv* env, jclass clazz, jboolean skip) {
    (void)env; (void)clazz; skip_video = skip ? 1 : 0;
    // v2.17: frameskip real en el núcleo (parche ORANGE_DS_FRAMESKIP).
    // Antes solo se evitaba copiar el frame y el núcleo renderizaba
    // igual las dos pantallas: por eso el salto no recuperaba FPS.
    setenv("ORANGE_DS_SKIP_RENDER", skip ? "1" : "0", 1);
    setenv("ORANGE_DS_SKIP_RENDER_3D", skip ? "1" : "0", 1);
}

JNIEXPORT void JNICALL
Java_com_zakponeck_orangeds_Native_setSkipRender(JNIEnv* env, jclass clazz,
                                                 jboolean skip2d, jboolean skip3d) {
    (void)env; (void)clazz; skip_video = skip2d ? 1 : 0;
    setenv("ORANGE_DS_SKIP_RENDER", skip2d ? "1" : "0", 1);
    setenv("ORANGE_DS_SKIP_RENDER_3D", skip3d ? "1" : "0", 1);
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
    analog_rx = analog_ry = analog_lx = analog_ly = 0;
    skip_video = 0;
    setenv("ORANGE_DS_SKIP_RENDER", "0", 1);
    setenv("ORANGE_DS_SKIP_RENDER_3D", "0", 1);
    variable_update = 0;
    pthread_mutex_lock(&audio_lock);
    audio_head = audio_tail = 0;
    pthread_mutex_unlock(&audio_lock);
}

JNIEXPORT void JNICALL
Java_com_zakponeck_orangeds_Native_setOption(JNIEnv* env, jclass clazz, jstring key, jstring value) {
    (void)clazz;
    if (!key || !value) return;
    const char* k = (*env)->GetStringUTFChars(env, key, NULL);
    const char* v = (*env)->GetStringUTFChars(env, value, NULL);
    if (k && v && k[0]) {
        int slot = -1;
        for (int i = 0; i < opt_count; i++) if (!strcmp(k, opt_keys[i])) slot = i;
        if (slot < 0 && opt_count < MAX_OPTS) slot = opt_count++;
        if (slot >= 0) {
            char new_val[128];
            strncpy(new_val, v, sizeof(new_val) - 1);
            new_val[sizeof(new_val) - 1] = 0;
            if (strcmp(opt_keys[slot], k) != 0 || strcmp(opt_vals[slot], new_val) != 0) {
                strncpy(opt_keys[slot], k, 63); opt_keys[slot][63] = 0;
                strcpy(opt_vals[slot], new_val);
                variable_update = 1; // el núcleo relee en el próximo frame
            }
        }
    }
    if (k) (*env)->ReleaseStringUTFChars(env, key, k);
    if (v) (*env)->ReleaseStringUTFChars(env, value, v);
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
    if (len <= 0) return JNI_FALSE;
    void* buf = malloc(len);
    if (!buf) return JNI_FALSE;
    (*env)->GetByteArrayRegion(env, data, 0, len, (jbyte*)buf);
    bool ok = R.unserialize(buf, (size_t)len);
    free(buf);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_zakponeck_orangeds_Native_cheatReset(JNIEnv* env, jclass clazz) {
    (void)env; (void)clazz;
    if (core_initialized && game_loaded && R.cheat_reset) R.cheat_reset();
}

// Truco Action Replay seguro. El núcleo hace memcpy(Name, code, 128) y
// mete cada token en Code[128] sin validar: aquí se valida todo antes y
// se le pasa un buffer con padding de ceros de sobra.
// Formato aceptado: palabras hex de 1..8 dígitos separadas por espacio,
// '+' o salto de línea, en pares (dirección valor). Máx. 128 palabras.
// Devuelve false si el código no es válido (no se aplica nada).
JNIEXPORT jboolean JNICALL
Java_com_zakponeck_orangeds_Native_cheatSet(JNIEnv* env, jclass clazz,
        jint index, jboolean enabled, jstring code) {
    (void)clazz;
    if (!core_initialized || !game_loaded || !R.cheat_set || !code) return JNI_FALSE;
    if (index < 0 || index > 1024) return JNI_FALSE;
    const char* src = (*env)->GetStringUTFChars(env, code, NULL);
    if (!src) return JNI_FALSE;
    // Buffer normalizado con padding: el núcleo lee 128 bytes fijos.
    static const size_t NORM_CAP = 128 * 9 + 256;
    char* norm = (char*)calloc(1, NORM_CAP);
    if (!norm) {
        (*env)->ReleaseStringUTFChars(env, code, src);
        return JNI_FALSE;
    }
    int words = 0;
    size_t out = 0;
    bool valid = true;
    const char* p = src;
    while (valid && *p) {
        while (*p && (isspace((unsigned char)*p) || *p == '+')) p++;
        if (!*p) break;
        const char* start = p;
        while (*p && isxdigit((unsigned char)*p)) p++;
        size_t len = (size_t)(p - start);
        if (len == 0 || len > 8) { valid = false; break; }
        if (*p && !isspace((unsigned char)*p) && *p != '+') { valid = false; break; }
        if (words >= 128) { valid = false; break; }
        if (words > 0) norm[out++] = '+';
        for (size_t i = len; i < 8; i++) norm[out++] = '0'; // padding a 8 dígitos
        for (size_t i = 0; i < len; i++)
            norm[out++] = (char)toupper((unsigned char)start[i]);
        words++;
    }
    norm[out] = 0;
    if (words == 0 || (words & 1)) valid = false; // pares dirección/valor
    if (valid) R.cheat_set((unsigned)index, enabled ? true : false, norm);
    free(norm);
    (*env)->ReleaseStringUTFChars(env, code, src);
    return valid ? JNI_TRUE : JNI_FALSE;
}


// Sala multijugador: el núcleo melonDS lee estas variables en MP_Init y
// al enviar/recibir, así la sala puede fijarse antes de entrar al modo
// multijugador del juego sin reiniciar la partida.
JNIEXPORT void JNICALL
Java_com_zakponeck_orangeds_Native_setMultiplayerRoom(JNIEnv* env, jclass clazz,
        jstring roomHash, jstring passHash, jint mode, jstring peerIp) {
    (void)clazz;
    const char* room = roomHash ? (*env)->GetStringUTFChars(env, roomHash, NULL) : NULL;
    const char* pass = passHash ? (*env)->GetStringUTFChars(env, passHash, NULL) : NULL;
    const char* peer = peerIp ? (*env)->GetStringUTFChars(env, peerIp, NULL) : NULL;
    char modeBuf[16];
    snprintf(modeBuf, sizeof(modeBuf), "%d", (int)mode);
    setenv("ORANGE_DS_MP_ROOM", room ? room : "", 1);
    setenv("ORANGE_DS_MP_PASS", pass ? pass : "", 1);
    setenv("ORANGE_DS_MP_MODE", modeBuf, 1);
    setenv("ORANGE_DS_MP_PEER", peer ? peer : "", 1);
    if (room) (*env)->ReleaseStringUTFChars(env, roomHash, room);
    if (pass) (*env)->ReleaseStringUTFChars(env, passHash, pass);
    if (peer) (*env)->ReleaseStringUTFChars(env, peerIp, peer);
}


// v2.11 voz real: entrega PCM mono 44.1 kHz al anillo del núcleo, que
// lo consume a 735 muestras por frame en NDS::MicInputFrame. Sin el
// símbolo (núcleo sin parche) devuelve false, sin fingir.
JNIEXPORT jboolean JNICALL
Java_com_zakponeck_orangeds_Native_feedMicPcm(JNIEnv* env, jclass clazz,
        jshortArray samples, jint count) {
    (void)clazz;
    if (!mic_feed_fn || !samples || count <= 0) return JNI_FALSE;
    jsize len = (*env)->GetArrayLength(env, samples);
    if (count > len) count = len;
    if (count > 8192) count = 8192;
    int16_t tmp[8192];
    (*env)->GetShortArrayRegion(env, samples, 0, count, tmp);
    return mic_feed_fn(tmp, (int)count) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_zakponeck_orangeds_Native_micPcmSupported(JNIEnv* env, jclass clazz) {
    (void)env; (void)clazz;
    return mic_feed_fn ? JNI_TRUE : JNI_FALSE;
}

// v2.11 RetroAchievements local: copia de solo lectura de MainRAM
// (RETRO_MEMORY_SYSTEM_RAM; el núcleo expone 4 MB aunque DSi tenga 16).
JNIEXPORT jbyteArray JNICALL
Java_com_zakponeck_orangeds_Native_readSystemRam(JNIEnv* env, jclass clazz,
        jint address, jint length) {
    (void)clazz;
    if (!core_initialized || !game_loaded || !R.get_memory_data
            || !R.get_memory_size) return NULL;
    if (address < 0 || length <= 0 || length > 1024 * 1024) return NULL;
    size_t size = R.get_memory_size(RETRO_MEMORY_SYSTEM_RAM);
    uint8_t* data = (uint8_t*)R.get_memory_data(RETRO_MEMORY_SYSTEM_RAM);
    if (!size || !data) return NULL;
    if ((size_t)address >= size) return NULL;
    if ((size_t)address + (size_t)length > size)
        length = (jint)(size - (size_t)address);
    jbyteArray arr = (*env)->NewByteArray(env, length);
    if (arr) (*env)->SetByteArrayRegion(env, arr, 0, length,
                                        (jbyte*)(data + address));
    return arr;
}
