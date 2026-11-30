/*
 * OpenAL output tap for the built-in recorder.
 *
 * libopenal.so resolves the Android AAudio API with dlsym() at runtime, so a
 * normal PLT/GOT hook never sees the game's audio writes. We hook dlsym() once
 * (before Launcher preloads libopenal.so) and hand libopenal our wrapper for
 * AAudioStream_write. That is the final mixed stream: every game sound, with
 * gain/panning/3D attenuation already applied, exactly once, in playback order.
 *
 * No MediaProjection and no Android permission are involved. If the device
 * uses a different OpenAL backend, AAudioStream_write is never resolved and
 * recording simply stays video-only.
 */
#include <jni.h>
#include <dlfcn.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdint.h>
#include <string.h>
#include <android/log.h>

#include "recorder_audio.h"

#define AUDIO_TAG "KitsuneAudioTap"
#define RING_BYTES (256 * 1024)

/* AAudio format enum values from <aaudio/AAudio.h>. */
#define AAUDIO_FORMAT_PCM_I16 1
#define AAUDIO_FORMAT_PCM_FLOAT 2

typedef void *(*dlsym_fn)(void *, const char *);
typedef int32_t (*aaudio_write_fn)(void *, const void *, int32_t, int64_t);
typedef int32_t (*aaudio_get_fn)(void *);
typedef void *(*hook_all_fn)(const char *, const char *, void *, void *, void *);

static dlsym_fn real_dlsym = NULL;
static aaudio_write_fn real_write = NULL;
static aaudio_get_fn real_get_rate = NULL;
static aaudio_get_fn real_get_channels = NULL;
static aaudio_get_fn real_get_format = NULL;

static atomic_bool g_seen_write = false;
static atomic_bool g_capture = false;

static pthread_mutex_t g_ring_lock = PTHREAD_MUTEX_INITIALIZER;
static uint8_t g_ring[RING_BYTES];
static size_t g_ring_read = 0;
static size_t g_ring_write = 0;
static uint64_t g_dropped = 0;

/* Detected from the live AAudio stream, not from a hardcoded device profile. */
static int g_format = 0;
static int g_rate = 0;
static int g_channels = 0;

static void ring_reset(void) {
    pthread_mutex_lock(&g_ring_lock);
    g_ring_read = 0;
    g_ring_write = 0;
    g_dropped = 0;
    pthread_mutex_unlock(&g_ring_lock);
}

static void ring_push(const void *data, size_t len) {
    if (len == 0) return;
    pthread_mutex_lock(&g_ring_lock);
    const size_t used = g_ring_write - g_ring_read;
    if (len > RING_BYTES - used) {
        g_dropped += (uint64_t)len;
        pthread_mutex_unlock(&g_ring_lock);
        return;
    }
    const size_t head = g_ring_write % RING_BYTES;
    const size_t first = len < RING_BYTES - head ? len : RING_BYTES - head;
    memcpy(g_ring + head, data, first);
    if (first < len) memcpy(g_ring, (const uint8_t *)data + first, len - first);
    g_ring_write += len;
    pthread_mutex_unlock(&g_ring_lock);
}

static void detect_stream_format(void *stream) {
    if (g_format != 0) return;
    /* libopenal normally resolves these itself, but resolve them here too so
     * the tap still works if only AAudioStream_write was dlsym-ed. */
    if (real_get_rate == NULL) {
        real_get_rate = (aaudio_get_fn)real_dlsym(RTLD_DEFAULT, "AAudioStream_getSampleRate");
    }
    if (real_get_channels == NULL) {
        real_get_channels = (aaudio_get_fn)real_dlsym(RTLD_DEFAULT, "AAudioStream_getChannelCount");
    }
    if (real_get_format == NULL) {
        real_get_format = (aaudio_get_fn)real_dlsym(RTLD_DEFAULT, "AAudioStream_getFormat");
    }
    if (real_get_rate == NULL || real_get_channels == NULL || real_get_format == NULL) {
        return;
    }
    g_rate = (int)real_get_rate(stream);
    g_channels = (int)real_get_channels(stream);
    g_format = (int)real_get_format(stream);
    __android_log_print(ANDROID_LOG_INFO, AUDIO_TAG,
                        "Stream detected: rate=%d channels=%d format=%d",
                        g_rate, g_channels, g_format);
}

/* libopenal's AAudioLoader asks for this symbol; give it our tap instead. */
static int32_t custom_aaudio_write(void *stream, const void *buffer,
                                   int32_t numFrames, int64_t timeout) {
    if (atomic_load(&g_capture) && real_write != NULL && buffer != NULL && numFrames > 0) {
        detect_stream_format(stream);
        int bytesPerSample = 0;
        if (g_format == AAUDIO_FORMAT_PCM_I16) {
            bytesPerSample = 2;
        } else if (g_format == AAUDIO_FORMAT_PCM_FLOAT) {
            bytesPerSample = 4;
        }
        if (bytesPerSample > 0 && g_channels > 0) {
            const size_t frames = (size_t)numFrames;
            const size_t samples = frames * (size_t)g_channels;
            if (bytesPerSample == 2) {
                ring_push(buffer, samples * 2);
            } else {
                /* Oboe commonly uses float; convert to signed 16-bit for AAC. */
                int16_t pcm16[4096];
                size_t done = 0;
                const float *src = (const float *)buffer;
                while (done < samples) {
                    const size_t chunk = samples - done < 4096 ? samples - done : 4096;
                    for (size_t i = 0; i < chunk; i++) {
                        float v = src[done + i];
                        if (v > 1.0f) v = 1.0f;
                        if (v < -1.0f) v = -1.0f;
                        pcm16[i] = (int16_t)(v < 0 ? v * 32768.0f : v * 32767.0f);
                    }
                    ring_push(pcm16, chunk * 2);
                    done += chunk;
                }
            }
        }
    }
    return real_write(stream, buffer, numFrames, timeout);
}

static void *custom_dlsym(void *handle, const char *name) {
    void *sym = real_dlsym(handle, name);
    if (name == NULL) return sym;
    if (strcmp(name, "AAudioStream_write") == 0) {
        if (sym != NULL) {
            real_write = (aaudio_write_fn)sym;
            atomic_store(&g_seen_write, true);
            __android_log_print(ANDROID_LOG_INFO, AUDIO_TAG, "AAudioStream_write tapped");
            return (void *)&custom_aaudio_write;
        }
        return NULL;
    }
    if (strcmp(name, "AAudioStream_getSampleRate") == 0) {
        real_get_rate = (aaudio_get_fn)sym;
    } else if (strcmp(name, "AAudioStream_getChannelCount") == 0) {
        real_get_channels = (aaudio_get_fn)sym;
    } else if (strcmp(name, "AAudioStream_getFormat") == 0) {
        real_get_format = (aaudio_get_fn)sym;
    }
    return sym;
}

void recorder_audio_install_hooks(void *hook_all_fn_ptr) {
    if (hook_all_fn_ptr == NULL || real_dlsym != NULL) return;
    /* Capture the real dlsym before the GOT patches go in. */
    real_dlsym = (dlsym_fn)dlsym(RTLD_NEXT, "dlsym");
    if (real_dlsym == NULL) {
        __android_log_print(ANDROID_LOG_ERROR, AUDIO_TAG, "Could not resolve real dlsym");
        return;
    }
    hook_all_fn hook_all = (hook_all_fn)hook_all_fn_ptr;
    void *stub = hook_all(NULL, "dlsym", (void *)&custom_dlsym, NULL, NULL);
    __android_log_print(ANDROID_LOG_INFO, AUDIO_TAG, "dlsym hook installed, stub=%p", stub);
}

/* ------------------------------- JNI ------------------------------- */

JNIEXPORT void JNICALL
Java_com_arata_kitsunelabs_launcher_recorder_RecorderBridge_nativeAudioTapStart(
        JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    g_rate = 0;
    g_channels = 0;
    g_format = 0;
    ring_reset();
    atomic_store(&g_capture, true);
}

JNIEXPORT void JNICALL
Java_com_arata_kitsunelabs_launcher_recorder_RecorderBridge_nativeAudioTapStop(
        JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    atomic_store(&g_capture, false);
}

JNIEXPORT jboolean JNICALL
Java_com_arata_kitsunelabs_launcher_recorder_RecorderBridge_nativeAudioTapAvailable(
        JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    return atomic_load(&g_seen_write) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_com_arata_kitsunelabs_launcher_recorder_RecorderBridge_nativeAudioTapRate(
        JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    return (jint)g_rate;
}

JNIEXPORT jint JNICALL
Java_com_arata_kitsunelabs_launcher_recorder_RecorderBridge_nativeAudioTapChannels(
        JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    return (jint)g_channels;
}

JNIEXPORT jint JNICALL
Java_com_arata_kitsunelabs_launcher_recorder_RecorderBridge_nativeAudioTapRead(
        JNIEnv *env, jclass clazz, jbyteArray dst, jint length) {
    (void)clazz;
    if (dst == NULL || length <= 0) return 0;
    pthread_mutex_lock(&g_ring_lock);
    const size_t used = g_ring_write - g_ring_read;
    size_t n = (size_t)length;
    if (n > used) n = used;
    uint8_t tmp[8192];
    size_t copied = 0;
    while (copied < n) {
        size_t chunk = n - copied < sizeof(tmp) ? n - copied : sizeof(tmp);
        const size_t tail = g_ring_read % RING_BYTES;
        size_t first = chunk < RING_BYTES - tail ? chunk : RING_BYTES - tail;
        memcpy(tmp, g_ring + tail, first);
        if (first < chunk) memcpy(tmp + first, g_ring, chunk - first);
        (*env)->SetByteArrayRegion(env, dst, (jsize)copied, (jsize)chunk, (const jbyte *)tmp);
        g_ring_read += chunk;
        copied += chunk;
    }
    pthread_mutex_unlock(&g_ring_lock);
    return (jint)copied;
}

JNIEXPORT jlong JNICALL
Java_com_arata_kitsunelabs_launcher_recorder_RecorderBridge_nativeAudioTapDropped(
        JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    pthread_mutex_lock(&g_ring_lock);
    const jlong result = (jlong)g_dropped;
    pthread_mutex_unlock(&g_ring_lock);
    return result;
}
