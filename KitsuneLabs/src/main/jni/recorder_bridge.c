/*
 * ビルトインレコーダーのフレーム読み取りブリッジ。
 *
 * 描画スレッドでやるのは glReadPixels だけ。RGBA→NV12 変換と Java 側の
 * エンコード呼び出しは別スレッドに投げる。ここを分離しないとゲームが
 * 100fps 出てる端末でも 20fps まで落ちる。
 *
 * フレームには取得時刻（wall clock, ns）を付けて Java に渡す。フレーム数から
 * PTS をでっち上げると、ゲームが遅くなった分だけ動画が早送りになるからな。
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
#include <sys/time.h>

#include <EGL/egl.h>
#include <android/log.h>

#include "ctxbridges/egl_loader.h"
#include "ctxbridges/osmesa_loader.h"
#include "ctxbridges/renderer_config.h"
#include "environ/environ.h"
#include "recorder_bridge.h"

#define RECORDER_LOG_TAG "KitsuneRecorder"

/* nativeGetLastError() で Java に返すエラーコード。 */
#define RECORDER_ERR_NONE 0
#define RECORDER_ERR_NO_BRIDGE 1
#define RECORDER_ERR_UNSUPPORTED_RENDERER 2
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

typedef struct {
    uint8_t *rgba;
    size_t rgba_capacity;
    int width;
    int height;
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

static int64_t g_last_frame_ns = 0;
static atomic_int g_captured_frames = 0;

static int64_t monotonic_wall_ns(void) {
    struct timeval tv;
    gettimeofday(&tv, NULL);
    return (int64_t)tv.tv_sec * 1000000000LL + (int64_t)tv.tv_usec * 1000LL;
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
    g_last_frame_ns = 0;
}

/* EGL/GLES のシンボルはレンダラのコンテキストが立ってからじゃないと使えないから遅延解決。
 * VirGL は OSMesa 経由、それ以外は EGL の GLES コンテキスト。 */
static void recorder_resolve_gl_functions(int renderer) {
    if (g_gl_functions_resolved_for == renderer) return;

    g_read_pixels = NULL;
    g_get_error = NULL;

    if (renderer == RENDERER_VIRGL) {
        g_read_pixels = (recorder_read_pixels_fn)glReadPixels_p;
        /* OSMesa 側に glGetError が無い環境もあるから、そのときは検査は飛ばす。 */
        g_get_error = NULL;
    } else if (eglGetProcAddress_p != NULL) {
        g_read_pixels =
            (recorder_read_pixels_fn)eglGetProcAddress_p("glReadPixels");
        if (g_read_pixels == NULL) {
            g_read_pixels = (recorder_read_pixels_fn)dlsym(RTLD_DEFAULT, "glReadPixels");
        }
        g_get_error =
            (recorder_get_error_fn)eglGetProcAddress_p("glGetError");
        if (eglGetDisplay_p != NULL) {
            g_recorder_display = eglGetDisplay_p(EGL_DEFAULT_DISPLAY);
        }
    }

    g_gl_functions_resolved_for = renderer;
}

/* glReadPixels の結果（左下原点）を NV12（左上原点、BT.601 リミテッド、UV 交互）にする。
 * 2x2 ブロックごとに 4 ピクセルを一度に読むから、昔の 2 パス版より速い。 */
static void rgba_to_nv12(const uint8_t *src, int sw, int sh,
                         uint8_t *dst, int dw, int dh) {
    uint8_t *uv_plane = dst + (size_t)dw * (size_t)dh;
    for (int by = 0; by < dh / 2; by++) {
        int top = (int)(((int64_t)(by * 2) * sh) / dh);
        int bottom = (int)(((int64_t)(by * 2 + 1) * sh) / dh);
        int sy_top = sh - 1 - top;
        int sy_bottom = sh - 1 - bottom;
        const uint8_t *row_top = src + (size_t)sy_top * (size_t)sw * 4;
        const uint8_t *row_bottom = src + (size_t)sy_bottom * (size_t)sw * 4;

        for (int bx = 0; bx < dw / 2; bx++) {
            int sx0 = (int)(((int64_t)(bx * 2) * sw) / dw);
            int sx1 = (int)(((int64_t)(bx * 2 + 1) * sw) / dw);
            const uint8_t *p00 = row_top + (size_t)sx0 * 4;
            const uint8_t *p01 = row_top + (size_t)sx1 * 4;
            const uint8_t *p10 = row_bottom + (size_t)sx0 * 4;
            const uint8_t *p11 = row_bottom + (size_t)sx1 * 4;

            int y00 = (66 * p00[0] + 129 * p00[1] + 25 * p00[2] + 128) >> 8;
            int y01 = (66 * p01[0] + 129 * p01[1] + 25 * p01[2] + 128) >> 8;
            int y10 = (66 * p10[0] + 129 * p10[1] + 25 * p10[2] + 128) >> 8;
            int y11 = (66 * p11[0] + 129 * p11[1] + 25 * p11[2] + 128) >> 8;

            uint8_t *yrow0 = dst + (size_t)(by * 2) * (size_t)dw;
            uint8_t *yrow1 = dst + (size_t)(by * 2 + 1) * (size_t)dw;
            yrow0[bx * 2] = (uint8_t)clamp_int(y00 + 16, 16, 235);
            yrow0[bx * 2 + 1] = (uint8_t)clamp_int(y01 + 16, 16, 235);
            yrow1[bx * 2] = (uint8_t)clamp_int(y10 + 16, 16, 235);
            yrow1[bx * 2 + 1] = (uint8_t)clamp_int(y11 + 16, 16, 235);

            int r = (p00[0] + p01[0] + p10[0] + p11[0]) >> 2;
            int g = (p00[1] + p01[1] + p10[1] + p11[1]) >> 2;
            int b = (p00[2] + p01[2] + p10[2] + p11[2]) >> 2;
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
    if ((*vm)->AttachCurrentThread(vm, (void **)&env, NULL) != JNI_OK || env == NULL) {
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
        int64_t timestamp_ns = slot->timestamp_ns;
        pthread_mutex_unlock(&g_queue_lock);

        if (src_w >= 2 && src_h >= 2 && slot->rgba != NULL && g_on_frame != NULL) {
            int max_dimension = atomic_load(&g_max_dimension);
            int out_w = src_w, out_h = src_h;
            if (max_dimension > 0 && (out_w > max_dimension || out_h > max_dimension)) {
                double scale = (double)max_dimension / (double)(out_w > out_h ? out_w : out_h);
                out_w = (int)(out_w * scale);
                out_h = (int)(out_h * scale);
            }
            out_w &= ~1;
            out_h &= ~1;
            if (out_w < 2 || out_h < 2) out_w = out_h = 2;

            size_t nv12_needed = (size_t)out_w * (size_t)out_h * 3 / 2;
            if (g_nv12 == NULL || g_nv12_capacity < nv12_needed) {
                free(g_nv12);
                g_nv12 = (uint8_t *)malloc(nv12_needed);
                g_nv12_capacity = g_nv12 == NULL ? 0 : nv12_needed;
            }
            if (g_nv12 != NULL) {
                rgba_to_nv12(slot->rgba, src_w, src_h, g_nv12, out_w, out_h);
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

/* 描画スレッドから呼ばれる。ここでは読み取ってキューに積むだけ。 */
void recorder_maybe_capture(void) {
    if (!atomic_load(&g_recording)) return;

    pthread_mutex_lock(&g_lock);
    if (!atomic_load(&g_recording) || pojav_environ == NULL) {
        pthread_mutex_unlock(&g_lock);
        return;
    }

    /* 純粋な Vulkan レンダラには読むべき GLES フレームバッファが無い。 */
    int renderer = pojav_environ->config_renderer;
    if (renderer == RENDERER_VULKAN) {
        recorder_set_error(RECORDER_ERR_UNSUPPORTED_RENDERER);
        pthread_mutex_unlock(&g_lock);
        return;
    }

    /* フレームレート制限。ここで捨てればエンコーダーの負荷もその分減る。 */
    int fps = atomic_load(&g_fps);
    if (fps < 1) fps = 30;
    int64_t now = monotonic_wall_ns();
    int64_t interval_ns = 1000000000LL / fps;
    if (g_last_frame_ns != 0 && now - g_last_frame_ns < interval_ns) {
        pthread_mutex_unlock(&g_lock);
        return;
    }

    int src_w = 0, src_h = 0;
    if (renderer == RENDERER_VIRGL) {
        src_w = pojav_environ->savedWidth;
        src_h = pojav_environ->savedHeight;
    } else if (eglGetCurrentSurface_p != NULL && eglQuerySurface_p != NULL) {
        EGLSurface surface = eglGetCurrentSurface_p(EGL_DRAW);
        if (surface != EGL_NO_SURFACE && g_recorder_display != NULL) {
            EGLint egl_w = 0, egl_h = 0;
            eglQuerySurface_p(g_recorder_display, surface, EGL_WIDTH, &egl_w);
            eglQuerySurface_p(g_recorder_display, surface, EGL_HEIGHT, &egl_h);
            src_w = (int)egl_w;
            src_h = (int)egl_h;
        }
    }

    /* 1x1 の pbuffer ってのは Window サーフェスが消えた合図。ゴミフレームを書かずに
     * 飛ばす。サーフェスが戻れば勝手に再開する。 */
    if (src_w < 2 || src_h < 2) {
        recorder_set_error(RECORDER_ERR_NO_SURFACE);
        pthread_mutex_unlock(&g_lock);
        return;
    }

    recorder_resolve_gl_functions(renderer);
    if (g_read_pixels == NULL) {
        recorder_set_error(RECORDER_ERR_NO_GL_FUNCTION);
        pthread_mutex_unlock(&g_lock);
        return;
    }

    pthread_mutex_lock(&g_queue_lock);
    int idx = g_write_index;
    if (g_queued >= RECORDER_SLOTS) {
        /* 変換スレッドが追いついてない。このフレームは捨てる。 */
        pthread_mutex_unlock(&g_queue_lock);
        pthread_mutex_unlock(&g_lock);
        return;
    }
    recorder_slot_t *slot = &g_slots[idx];
    pthread_mutex_unlock(&g_queue_lock);

    size_t rgba_needed = (size_t)src_w * (size_t)src_h * 4;
    if (slot->rgba == NULL || slot->rgba_capacity < rgba_needed) {
        free(slot->rgba);
        slot->rgba = (uint8_t *)malloc(rgba_needed);
        slot->rgba_capacity = slot->rgba == NULL ? 0 : rgba_needed;
    }
    if (slot->rgba == NULL) {
        pthread_mutex_unlock(&g_lock);
        return;
    }

    g_read_pixels(0, 0, src_w, src_h, GL_RGBA, GL_UNSIGNED_BYTE, slot->rgba);
    if (g_get_error != NULL && g_get_error() != GL_NO_ERROR) {
        recorder_set_error(RECORDER_ERR_NO_SURFACE);
        pthread_mutex_unlock(&g_lock);
        return;
    }

    slot->width = src_w;
    slot->height = src_h;
    slot->timestamp_ns = now;

    pthread_mutex_lock(&g_queue_lock);
    g_write_index = (idx + 1) % RECORDER_SLOTS;
    g_queued++;
    pthread_cond_signal(&g_queue_cond);
    pthread_mutex_unlock(&g_queue_lock);

    g_last_frame_ns = now;
    atomic_fetch_add(&g_captured_frames, 1);
    pthread_mutex_unlock(&g_lock);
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
    g_last_frame_ns = 0;
    atomic_store(&g_captured_frames, 0);
    /* Vulkan レンダラには読める GLES フレームバッファが無い。ここで弾く。 */
    if (pojav_environ != NULL && pojav_environ->config_renderer == RENDERER_VULKAN) {
        recorder_set_error(RECORDER_ERR_UNSUPPORTED_RENDERER);
        pthread_mutex_unlock(&g_lock);
        return JNI_FALSE;
    }
    /* ゲーム再起動でレンダラが変わることがあるから GL シンボルは結び直す。 */
    g_gl_functions_resolved_for = -1;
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
            if (pthread_create(&g_worker_thread, NULL, recorder_worker,
                               pojav_environ->dalvikJavaVMPtr) == 0) {
                atomic_store(&g_worker_running, true);
            } else {
                recorder_set_error(RECORDER_ERR_JNI);
            }
        }
        g_last_frame_ns = 0;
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
