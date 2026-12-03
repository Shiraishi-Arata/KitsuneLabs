/*
 * ビルトインレコーダーのフレーム読み取りブリッジ。
 *
 * 描画スレッドではフレーム取得だけを行い、RGBA→NV12 変換と Java 側の
 * エンコード呼び出しは別スレッドへ渡す。変換が詰まったら新しい方ではなく
 * 今のフレームを落として、ゲーム側を無限に待たせない。
 *
 * フレームには CLOCK_MONOTONIC の取得時刻を付ける。音声も同じ時計にして、
 * 時刻合わせの変更や読み出しスレッドの遅れで再生速度が狂わないようにする。
 */

#include <jni.h>
#include <dlfcn.h>
#include <pthread.h>
#include <stdbool.h>
#include <stdatomic.h>
#include <stddef.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include <EGL/egl.h>
#include <android/log.h>

#include "ctxbridges/egl_loader.h"
#include "ctxbridges/osm_bridge.h"
#include "ctxbridges/osmesa_loader.h"
#include "ctxbridges/renderer_config.h"
#include "environ/environ.h"
#include "recorder_bridge.h"

#define RECORDER_LOG_TAG "KitsuneRecorder"

/* nativeGetLastError() で Java に返すエラーコード。 */
#define RECORDER_ERR_NONE 0
#define RECORDER_ERR_NO_BRIDGE 1
#define RECORDER_ERR_NO_SURFACE 3
#define RECORDER_ERR_NO_GL_FUNCTION 4
#define RECORDER_ERR_JNI 5

/* GLES ヘッダを読まなくて済むように、GL の定数は数値で持ってる。 */
#define GL_RGBA 0x1908
#define GL_UNSIGNED_BYTE 0x1401
#define GL_NO_ERROR 0

/* 読み取りバッファの数。詰まったらフレームを捨てる。 */
#define RECORDER_SLOTS 3

typedef void (*recorder_read_pixels_fn)(int x, int y, int w, int h,
                                        unsigned int format, unsigned int type,
                                        void *pixels);
typedef unsigned int (*recorder_get_error_fn)(void);
typedef EGLBoolean (*recorder_query_surface_fn)(EGLDisplay display, EGLSurface surface,
                                                EGLint attribute, EGLint *value);

typedef struct {
    uint8_t *rgba;
    size_t rgba_capacity;
    int width;
    int height;
    bool flip_vertical;
    bool swap_red_blue;
    int64_t timestamp_ns;
} recorder_slot_t;

static pthread_mutex_t g_lock = PTHREAD_MUTEX_INITIALIZER;
static atomic_bool g_recording = false;
static atomic_int g_last_error = RECORDER_ERR_NONE;
static atomic_int g_max_dimension = 720;
static atomic_int g_fps = 30;

static jclass g_bridge_class = NULL;      /* RecorderBridge の global ref */
static jmethodID g_on_frame = NULL;       /* onFrame([BIIJ)V */
static jbyteArray g_frame_array = NULL;   /* global ref。毎フレーム使い回す */
static int g_frame_array_size = 0;

static uint8_t *g_nv12 = NULL;            /* 縮小・反転済みの NV12 出力 */
static size_t g_nv12_capacity = 0;
static int g_out_width = 0;
static int g_out_height = 0;

static recorder_read_pixels_fn g_read_pixels = NULL;
static recorder_get_error_fn g_get_error = NULL;
static recorder_query_surface_fn g_query_surface = NULL;
static recorder_get_proc_fn g_get_proc = NULL;
static int g_gl_functions_resolved_for = -1;
static EGLDisplay g_recorder_display = NULL;

static recorder_slot_t g_slots[RECORDER_SLOTS];
static pthread_mutex_t g_queue_lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t g_queue_cond = PTHREAD_COND_INITIALIZER;
static int g_write_index = 0;
static int g_read_index = 0;
static int g_queued = 0;

static pthread_t g_worker_thread;
static atomic_bool g_worker_running = false;
static atomic_bool g_worker_stop = false;

static atomic_llong g_last_frame_ns = 0;
static atomic_int g_captured_frames = 0;

static int64_t recorder_clock_ns(void) {
    struct timespec ts;
    if (clock_gettime(CLOCK_MONOTONIC, &ts) != 0) return 0;
    return (int64_t)ts.tv_sec * 1000000000LL + (int64_t)ts.tv_nsec;
}

static int clamp_int(int v, int lo, int hi) {
    return v < lo ? lo : (v > hi ? hi : v);
}

static void recorder_set_error(int code) {
    atomic_store(&g_last_error, code);
}

static void recorder_free_buffers(void) {
    for (int i = 0; i < RECORDER_SLOTS; i++) {
        free(g_slots[i].rgba);
        g_slots[i].rgba = NULL;
        g_slots[i].rgba_capacity = 0;
        g_slots[i].width = g_slots[i].height = 0;
    }
    free(g_nv12);
    g_nv12 = NULL;
    g_nv12_capacity = 0;
    g_out_width = g_out_height = 0;
    atomic_store(&g_last_frame_ns, 0);
}

/* EGL/GLES のシンボルはレンダラのコンテキストが立ってからじゃないと使えないから遅延解決。
 * VirGL は OSMesa 経由、それ以外は EGL の GLES コンテキスト。 */
static void recorder_resolve_gl_functions(int renderer, recorder_get_proc_fn get_proc) {
    if (g_gl_functions_resolved_for == renderer && g_get_proc == get_proc) return;

    g_read_pixels = NULL;
    g_get_error = NULL;
    g_query_surface = NULL;

    if (renderer == RENDERER_VIRGL) {
        g_read_pixels = (recorder_read_pixels_fn)glReadPixels_p;
        /* OSMesa 側に glGetError が無い環境もあるから、そのときは検査は飛ばす。 */
        g_get_error = NULL;
    } else {
        recorder_get_proc_fn resolver = get_proc != NULL
            ? get_proc : (recorder_get_proc_fn)eglGetProcAddress_p;
        if (resolver != NULL) {
            /* SDL+SFPEW と MobileGlues 直結では別 EGL を使う。必ず swap 元ので解決する。 */
            g_read_pixels = (recorder_read_pixels_fn)resolver("glReadPixels");
            g_get_error = (recorder_get_error_fn)resolver("glGetError");
            g_query_surface = (recorder_query_surface_fn)resolver("eglQuerySurface");
        }
        if (g_read_pixels == NULL) {
            g_read_pixels = (recorder_read_pixels_fn)dlsym(RTLD_DEFAULT, "glReadPixels");
        }
        if (g_query_surface == NULL) g_query_surface = eglQuerySurface_p;
        if (eglGetDisplay_p != NULL) {
            g_recorder_display = eglGetDisplay_p(EGL_DEFAULT_DISPLAY);
        }
    }

    g_get_proc = get_proc;
    g_gl_functions_resolved_for = renderer;
}

/* RGBA/BGRA を NV12（BT.601 リミテッド）へ落とす。stride と上下方向は
 * 供給元ごとに違うので、ここで一律に直す。 */
static void rgba_to_nv12(const uint8_t *src, int sw, int sh, int stride,
                         uint8_t *dst, int dw, int dh,
                         bool flip_vertical, bool swap_red_blue) {
    uint8_t *uv_plane = dst + (size_t)dw * (size_t)dh;
    const int ri = swap_red_blue ? 2 : 0;
    const int bi = swap_red_blue ? 0 : 2;
    for (int by = 0; by < dh / 2; by++) {
        int top = (int)(((int64_t)(by * 2) * sh) / dh);
        int bottom = (int)(((int64_t)(by * 2 + 1) * sh) / dh);
        int sy_top = flip_vertical ? sh - 1 - top : top;
        int sy_bottom = flip_vertical ? sh - 1 - bottom : bottom;
        const uint8_t *row_top = src + (size_t)sy_top * (size_t)stride;
        const uint8_t *row_bottom = src + (size_t)sy_bottom * (size_t)stride;

        for (int bx = 0; bx < dw / 2; bx++) {
            int sx0 = (int)(((int64_t)(bx * 2) * sw) / dw);
            int sx1 = (int)(((int64_t)(bx * 2 + 1) * sw) / dw);
            const uint8_t *p00 = row_top + (size_t)sx0 * 4;
            const uint8_t *p01 = row_top + (size_t)sx1 * 4;
            const uint8_t *p10 = row_bottom + (size_t)sx0 * 4;
            const uint8_t *p11 = row_bottom + (size_t)sx1 * 4;

            int y00 = (66 * p00[ri] + 129 * p00[1] + 25 * p00[bi] + 128) >> 8;
            int y01 = (66 * p01[ri] + 129 * p01[1] + 25 * p01[bi] + 128) >> 8;
            int y10 = (66 * p10[ri] + 129 * p10[1] + 25 * p10[bi] + 128) >> 8;
            int y11 = (66 * p11[ri] + 129 * p11[1] + 25 * p11[bi] + 128) >> 8;

            uint8_t *yrow0 = dst + (size_t)(by * 2) * (size_t)dw;
            uint8_t *yrow1 = dst + (size_t)(by * 2 + 1) * (size_t)dw;
            yrow0[bx * 2] = (uint8_t)clamp_int(y00 + 16, 16, 235);
            yrow0[bx * 2 + 1] = (uint8_t)clamp_int(y01 + 16, 16, 235);
            yrow1[bx * 2] = (uint8_t)clamp_int(y10 + 16, 16, 235);
            yrow1[bx * 2 + 1] = (uint8_t)clamp_int(y11 + 16, 16, 235);

            int r = (p00[ri] + p01[ri] + p10[ri] + p11[ri]) >> 2;
            int g = (p00[1] + p01[1] + p10[1] + p11[1]) >> 2;
            int b = (p00[bi] + p01[bi] + p10[bi] + p11[bi]) >> 2;
            int u = ((-38 * r - 74 * g + 112 * b + 128) >> 8) + 128;
            int v = ((112 * r - 94 * g - 18 * b + 128) >> 8) + 128;
            uint8_t *uv = uv_plane + (size_t)by * (size_t)dw + (size_t)bx * 2;
            uv[0] = (uint8_t)clamp_int(u, 16, 240);
            uv[1] = (uint8_t)clamp_int(v, 16, 240);
        }
    }
}

/* 変換スレッド。ネイティブのキューは待つ間だけ持って、Java 呼び出し中は放す。 */
static void *recorder_worker(void *arg) {
    JavaVM *vm = (JavaVM *)arg;
    JNIEnv *env = NULL;
    if ((*vm)->AttachCurrentThread(vm, &env, NULL) != JNI_OK || env == NULL) {
        recorder_set_error(RECORDER_ERR_JNI);
        atomic_store(&g_worker_running, false);
        return NULL;
    }

    for (;;) {
        pthread_mutex_lock(&g_queue_lock);
        while (g_queued == 0 && !atomic_load(&g_worker_stop)) {
            pthread_cond_wait(&g_queue_cond, &g_queue_lock);
        }
        if (atomic_load(&g_worker_stop) && g_queued == 0) {
            pthread_mutex_unlock(&g_queue_lock);
            break;
        }
        int idx = g_read_index;
        recorder_slot_t *slot = &g_slots[idx];
        int src_w = slot->width;
        int src_h = slot->height;
        bool flip_vertical = slot->flip_vertical;
        bool swap_red_blue = slot->swap_red_blue;
        int64_t timestamp_ns = slot->timestamp_ns;
        pthread_mutex_unlock(&g_queue_lock);

        if (src_w >= 2 && src_h >= 2 && slot->rgba != NULL && g_on_frame != NULL) {
            int max_dimension = atomic_load(&g_max_dimension);
            int out_w = src_w, out_h = src_h;
            if (g_out_width >= 2 && g_out_height >= 2) {
                /* MP4 の途中で codec 寸法を替えられない。回転後も最初の出力へ合わせる。 */
                out_w = g_out_width;
                out_h = g_out_height;
            } else {
                if (max_dimension > 0 && (out_w > max_dimension || out_h > max_dimension)) {
                    double scale = (double)max_dimension / (double)(out_w > out_h ? out_w : out_h);
                    out_w = (int)(out_w * scale);
                    out_h = (int)(out_h * scale);
                }
                out_w &= ~1;
                out_h &= ~1;
            }
            if (out_w < 2 || out_h < 2) out_w = out_h = 2;

            size_t nv12_needed = (size_t)out_w * (size_t)out_h * 3 / 2;
            if (g_nv12 == NULL || g_nv12_capacity < nv12_needed) {
                free(g_nv12);
                g_nv12 = (uint8_t *)malloc(nv12_needed);
                g_nv12_capacity = g_nv12 == NULL ? 0 : nv12_needed;
            }
            if (g_nv12 != NULL) {
                rgba_to_nv12(slot->rgba, src_w, src_h, src_w * 4,
                             g_nv12, out_w, out_h, flip_vertical, swap_red_blue);
                g_out_width = out_w;
                g_out_height = out_h;

                if (g_frame_array == NULL || g_frame_array_size != (int)nv12_needed) {
                    if (g_frame_array != NULL) (*env)->DeleteGlobalRef(env, g_frame_array);
                    jbyteArray local = (*env)->NewByteArray(env, (jsize)nv12_needed);
                    if (local != NULL) {
                        g_frame_array = (jbyteArray)(*env)->NewGlobalRef(env, local);
                        (*env)->DeleteLocalRef(env, local);
                        g_frame_array_size = g_frame_array == NULL ? 0 : (int)nv12_needed;
                    }
                }
                if (g_frame_array != NULL) {
                    (*env)->SetByteArrayRegion(env, g_frame_array, 0, (jsize)nv12_needed,
                                               (const jbyte *)g_nv12);
                    (*env)->CallStaticVoidMethod(env, g_bridge_class, g_on_frame,
                                                 g_frame_array, (jint)out_w, (jint)out_h,
                                                 (jlong)timestamp_ns);
                    if ((*env)->ExceptionCheck(env)) {
                        (*env)->ExceptionDescribe(env);
                        (*env)->ExceptionClear(env);
                        recorder_set_error(RECORDER_ERR_JNI);
                    } else {
                        atomic_store(&g_last_error, RECORDER_ERR_NONE);
                    }
                }
            }
        }

        pthread_mutex_lock(&g_queue_lock);
        g_read_index = (idx + 1) % RECORDER_SLOTS;
        g_queued--;
        pthread_mutex_unlock(&g_queue_lock);
    }

    if (g_frame_array != NULL && env != NULL) {
        (*env)->DeleteGlobalRef(env, g_frame_array);
        g_frame_array = NULL;
        g_frame_array_size = 0;
    }
    (*vm)->DetachCurrentThread(vm);
    atomic_store(&g_worker_running, false);
    return NULL;
}

int64_t recorder_capture_timestamp(void) {
    if (!atomic_load(&g_recording)) return 0;
    int fps = atomic_load(&g_fps);
    if (fps < 1) fps = 30;
    int64_t now = recorder_clock_ns();
    int64_t last = atomic_load(&g_last_frame_ns);
    if (now == 0 || (last != 0 && now - last < 1000000000LL / fps)) return 0;
    return now;
}

/* 返したスロットは recorder_commit_slot まで描画スレッドだけが触る。 */
static recorder_slot_t *recorder_acquire_slot(int width, int height, int *index) {
    pthread_mutex_lock(&g_queue_lock);
    if (g_queued >= RECORDER_SLOTS) {
        pthread_mutex_unlock(&g_queue_lock);
        return NULL;
    }
    *index = g_write_index;
    recorder_slot_t *slot = &g_slots[*index];
    pthread_mutex_unlock(&g_queue_lock);

    size_t needed = (size_t)width * (size_t)height * 4;
    if (slot->rgba == NULL || slot->rgba_capacity < needed) {
        free(slot->rgba);
        slot->rgba = (uint8_t *)malloc(needed);
        slot->rgba_capacity = slot->rgba == NULL ? 0 : needed;
    }
    return slot->rgba == NULL ? NULL : slot;
}

static void recorder_commit_slot(int index, recorder_slot_t *slot,
                                 int width, int height, bool flip_vertical,
                                 bool swap_red_blue, int64_t timestamp_ns) {
    slot->width = width;
    slot->height = height;
    slot->flip_vertical = flip_vertical;
    slot->swap_red_blue = swap_red_blue;
    slot->timestamp_ns = timestamp_ns;

    pthread_mutex_lock(&g_queue_lock);
    g_write_index = (index + 1) % RECORDER_SLOTS;
    g_queued++;
    pthread_cond_signal(&g_queue_cond);
    pthread_mutex_unlock(&g_queue_lock);
    atomic_store(&g_last_frame_ns, timestamp_ns);
    atomic_fetch_add(&g_captured_frames, 1);
}

void recorder_submit_rgba(const void *pixels, int width, int height, int stride,
                          bool flip_vertical, bool swap_red_blue, int64_t timestamp_ns) {
    if (pixels == NULL || width < 2 || height < 2 || stride < width * 4 ||
        timestamp_ns == 0 || !atomic_load(&g_recording)) return;

    pthread_mutex_lock(&g_lock);
    if (!atomic_load(&g_recording)) {
        pthread_mutex_unlock(&g_lock);
        return;
    }
    int index = 0;
    recorder_slot_t *slot = recorder_acquire_slot(width, height, &index);
    if (slot != NULL) {
        const uint8_t *src = (const uint8_t *)pixels;
        for (int y = 0; y < height; y++) {
            memcpy(slot->rgba + (size_t)y * (size_t)width * 4,
                   src + (size_t)y * (size_t)stride, (size_t)width * 4);
        }
        recorder_commit_slot(index, slot, width, height, flip_vertical,
                             swap_red_blue, timestamp_ns);
    }
    pthread_mutex_unlock(&g_lock);
}

/* EGL/VirGL のバックバッファを読む。GLFW と SDL の両方から使う。 */
void recorder_capture_gl(void *display, void *surface, recorder_get_proc_fn get_proc) {
    int64_t now = recorder_capture_timestamp();
    if (now == 0) return;

    pthread_mutex_lock(&g_lock);
    if (!atomic_load(&g_recording) || pojav_environ == NULL) {
        pthread_mutex_unlock(&g_lock);
        return;
    }
    int renderer = pojav_environ->config_renderer;
    if (renderer == RENDERER_VULKAN || renderer == RENDERER_VK_ZINK) {
        pthread_mutex_unlock(&g_lock);
        return;
    }

    recorder_resolve_gl_functions(renderer, get_proc);
    if (g_read_pixels == NULL) {
        recorder_set_error(RECORDER_ERR_NO_GL_FUNCTION);
        pthread_mutex_unlock(&g_lock);
        return;
    }

    int src_w = 0, src_h = 0;
    if (renderer == RENDERER_VIRGL) {
        src_w = pojav_environ->savedWidth;
        src_h = pojav_environ->savedHeight;
    } else {
        EGLDisplay egl_display = (EGLDisplay)display;
        EGLSurface egl_surface = (EGLSurface)surface;
        if (egl_surface == EGL_NO_SURFACE && eglGetCurrentSurface_p != NULL) {
            egl_surface = eglGetCurrentSurface_p(EGL_DRAW);
        }
        if (egl_display == EGL_NO_DISPLAY && eglGetCurrentDisplay_p != NULL) {
            egl_display = eglGetCurrentDisplay_p();
        }
        if (egl_display == EGL_NO_DISPLAY) egl_display = g_recorder_display;
        if (egl_surface != EGL_NO_SURFACE && egl_display != EGL_NO_DISPLAY &&
            g_query_surface != NULL) {
            EGLint egl_w = 0, egl_h = 0;
            g_query_surface(egl_display, egl_surface, EGL_WIDTH, &egl_w);
            g_query_surface(egl_display, egl_surface, EGL_HEIGHT, &egl_h);
            src_w = (int)egl_w;
            src_h = (int)egl_h;
        }
    }
    if (src_w < 2 || src_h < 2) {
        recorder_set_error(RECORDER_ERR_NO_SURFACE);
        pthread_mutex_unlock(&g_lock);
        return;
    }

    int index = 0;
    recorder_slot_t *slot = recorder_acquire_slot(src_w, src_h, &index);
    if (slot != NULL) {
        g_read_pixels(0, 0, src_w, src_h, GL_RGBA, GL_UNSIGNED_BYTE, slot->rgba);
        if (g_get_error != NULL && g_get_error() != GL_NO_ERROR) {
            recorder_set_error(RECORDER_ERR_NO_SURFACE);
        } else {
            recorder_commit_slot(index, slot, src_w, src_h, true, false, now);
        }
    }
    pthread_mutex_unlock(&g_lock);
}

/* OSMesa は既に CPU 上の画素を持ってる。余計な glReadPixels を挟まず、
 * OSMESA_Y_UP=0 の並びをそのままコピーする。 */
void recorder_capture_osm(void) {
    int64_t now = recorder_capture_timestamp();
    if (now == 0) return;
    osm_render_window_t *bundle = osm_get_current();
    if (bundle == NULL || bundle->buffer.bits == NULL ||
        bundle->buffer.width < 2 || bundle->buffer.height < 2) return;
    recorder_submit_rgba(bundle->buffer.bits, bundle->buffer.width, bundle->buffer.height,
                         bundle->buffer.stride * 4, false, false, now);
}

int recorder_wants_fullsize_pbuffer(void) {
    return atomic_load(&g_recording) ? 1 : 0;
}

/* ---------------------------- JNI の入口 ---------------------------- */

JNIEXPORT jboolean JNICALL
Java_com_arata_kitsunelabs_launcher_recorder_RecorderBridge_nativeConfigure(
        JNIEnv *env, jclass clazz, jint max_dimension, jint fps) {
    pthread_mutex_lock(&g_lock);
    if (g_bridge_class == NULL) {
        jclass local = (*env)->FindClass(
            env, "com/arata/kitsunelabs/launcher/recorder/RecorderBridge");
        if (local == NULL) {
            if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
            recorder_set_error(RECORDER_ERR_NO_BRIDGE);
            pthread_mutex_unlock(&g_lock);
            return JNI_FALSE;
        }
        g_bridge_class = (jclass)(*env)->NewGlobalRef(env, local);
        (*env)->DeleteLocalRef(env, local);
        g_on_frame = (*env)->GetStaticMethodID(env, g_bridge_class,
                                               "onFrame", "([BIIJ)V");
        if (g_bridge_class == NULL || g_on_frame == NULL) {
            if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
            recorder_set_error(RECORDER_ERR_NO_BRIDGE);
            pthread_mutex_unlock(&g_lock);
            return JNI_FALSE;
        }
    }
    atomic_store(&g_max_dimension, max_dimension >= 0 ? max_dimension : 0);
    atomic_store(&g_fps, clamp_int(fps, 1, 60));
    atomic_store(&g_last_frame_ns, 0);
    atomic_store(&g_captured_frames, 0);
    /* ゲーム再起動でレンダラが変わることがあるから GL シンボルは結び直す。 */
    g_gl_functions_resolved_for = -1;
    g_get_proc = NULL;
    g_query_surface = NULL;
    g_recorder_display = NULL;
    atomic_store(&g_last_error, RECORDER_ERR_NONE);
    pthread_mutex_unlock(&g_lock);
    __android_log_print(ANDROID_LOG_INFO, RECORDER_LOG_TAG,
                        "Configured: maxDimension=%d fps=%d", max_dimension, fps);
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_arata_kitsunelabs_launcher_recorder_RecorderBridge_nativeSetRecording(
        JNIEnv *env, jclass clazz, jboolean enabled) {
    pthread_mutex_lock(&g_lock);
    if (enabled) {
        if (!atomic_load(&g_worker_running) &&
            pojav_environ != NULL && pojav_environ->dalvikJavaVMPtr != NULL) {
            atomic_store(&g_worker_stop, false);
            atomic_store(&g_worker_running, true);
            if (pthread_create(&g_worker_thread, NULL, recorder_worker,
                               pojav_environ->dalvikJavaVMPtr) != 0) {
                atomic_store(&g_worker_running, false);
                recorder_set_error(RECORDER_ERR_JNI);
            }
        }
        atomic_store(&g_last_frame_ns, 0);
        atomic_store(&g_last_error, RECORDER_ERR_NONE);
        atomic_store(&g_recording, true);
    } else {
        atomic_store(&g_recording, false);
        atomic_store(&g_worker_stop, true);
        pthread_mutex_lock(&g_queue_lock);
        pthread_cond_broadcast(&g_queue_cond);
        pthread_mutex_unlock(&g_queue_lock);
        if (atomic_load(&g_worker_running)) {
            pthread_join(g_worker_thread, NULL);
            atomic_store(&g_worker_running, false);
        }
        recorder_free_buffers();
        g_queued = 0;
        g_write_index = g_read_index = 0;
    }
    pthread_mutex_unlock(&g_lock);
    __android_log_print(ANDROID_LOG_INFO, RECORDER_LOG_TAG, "Recording enabled: %d",
                        enabled ? 1 : 0);
}

JNIEXPORT jint JNICALL
Java_com_arata_kitsunelabs_launcher_recorder_RecorderBridge_nativeGetLastError(
        JNIEnv *env, jclass clazz) {
    return atomic_load(&g_last_error);
}

/* デバッグ用。最後のフレームサイズを「幅 << 16 | 高さ」で返す。 */
JNIEXPORT jint JNICALL
Java_com_arata_kitsunelabs_launcher_recorder_RecorderBridge_nativeGetLastFrameSize(
        JNIEnv *env, jclass clazz) {
    pthread_mutex_lock(&g_lock);
    jint result = ((jint)g_out_width << 16) | ((jint)g_out_height & 0xffff);
    pthread_mutex_unlock(&g_lock);
    return result;
}


/* デバッグ用。これまでにキューへ積んだフレーム数。 */
JNIEXPORT jint JNICALL
Java_com_arata_kitsunelabs_launcher_recorder_RecorderBridge_nativeGetCapturedFrames(
        JNIEnv *env, jclass clazz) {
    return atomic_load(&g_captured_frames);
}
