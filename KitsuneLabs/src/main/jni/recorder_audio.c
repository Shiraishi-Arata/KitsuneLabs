/*
 * libopenal が出力した最終 PCM だけを拾う。MediaProjection もマイクも使わない。
 * 起動設定の Oboe/AAudio 出力を同じリングへ入れる。
 */
#include <jni.h>
#include <dlfcn.h>
#include <pthread.h>
#include <stdbool.h>
#include <stdatomic.h>
#include <stdint.h>
#include <string.h>
#include <time.h>
#include <android/log.h>
#include <bytehook.h>

#include "recorder_audio.h"

#define AUDIO_TAG "KitsuneAudioTap"
#define RING_BYTES (256 * 1024)
#define AAUDIO_FORMAT_PCM_I16 1
#define AAUDIO_FORMAT_PCM_FLOAT 2
#define PCM_CONVERT_FRAMES 2048

typedef void *(*dlsym_fn)(void *, const char *);
typedef int32_t (*aaudio_write_fn)(void *, const void *, int32_t, int64_t);
typedef int32_t (*aaudio_get_fn)(void *);
typedef int32_t (*aaudio_close_fn)(void *);
typedef int32_t (*aaudio_data_callback_fn)(void *, void *, void *, int32_t);
typedef void (*aaudio_set_data_callback_fn)(void *, aaudio_data_callback_fn, void *);
typedef void *(*hook_single_fn)(const char *, const char *, const char *, void *, void *, void *);

#define AUDIO_CALLBACK_STREAMS 8
#define AUDIO_CHUNK_SLOTS 2048

typedef struct {
    void *stream;
    aaudio_data_callback_fn callback;
    void *user_data;
    int rate;
    int channels;
    int format;
} audio_callback_t;

typedef struct {
    uint64_t start;
    uint64_t end;
    int64_t timestamp_ns;
} audio_chunk_t;

static audio_callback_t g_audio_callbacks[AUDIO_CALLBACK_STREAMS];
static aaudio_data_callback_fn g_pending_callback = NULL;
static aaudio_set_data_callback_fn real_set_data_callback = NULL;

static dlsym_fn real_dlsym = NULL;
static aaudio_write_fn real_write = NULL;
static aaudio_get_fn real_get_rate = NULL;
static aaudio_get_fn real_get_channels = NULL;
static aaudio_get_fn real_get_format = NULL;
static aaudio_close_fn real_close = NULL;

static atomic_bool g_backend_seen = false;
static atomic_bool g_hook_installed = false;
static atomic_bool g_capture = false;

static pthread_mutex_t g_ring_lock = PTHREAD_MUTEX_INITIALIZER;
static uint8_t g_ring[RING_BYTES];
static size_t g_ring_read = 0;
static size_t g_ring_write = 0;
static audio_chunk_t g_chunks[AUDIO_CHUNK_SLOTS];
static size_t g_chunk_read = 0;
static size_t g_chunk_count = 0;
static uint64_t g_dropped = 0;
static int64_t g_write_timestamp_ns = 0;
static int g_format = 0;
static int g_aaudio_rate = 0;
static int g_aaudio_channels = 0;
static int g_rate = 0;
static int g_channels = 0;

static int64_t audio_clock_ns(void) {
    struct timespec ts;
    if (clock_gettime(CLOCK_MONOTONIC, &ts) != 0) return 0;
    return (int64_t)ts.tv_sec * 1000000000LL + (int64_t)ts.tv_nsec;
}

static void ring_reset(void) {
    pthread_mutex_lock(&g_ring_lock);
    g_ring_read = 0;
    g_ring_write = 0;
    g_chunk_read = 0;
    g_chunk_count = 0;
    g_dropped = 0;
    g_write_timestamp_ns = 0;
    g_rate = 0;
    g_channels = 0;
    pthread_mutex_unlock(&g_ring_lock);
}

static void ring_push_s16(const void *data, size_t len, int rate, int channels,
                          int64_t timestamp_ns) {
    if (len == 0 || rate <= 0 || channels < 1 || timestamp_ns == 0) return;
    size_t frame_size = (size_t)channels * 2;
    len -= len % frame_size;
    if (len == 0) return;

    pthread_mutex_lock(&g_ring_lock);
    size_t used = g_ring_write - g_ring_read;
    if (g_rate > 0 && (rate != g_rate || channels != g_channels)) {
        /* AAC encoder は途中で形式を替えられない。最初の OpenAL 形式へ固定する。 */
        g_dropped += (uint64_t)len;
        pthread_mutex_unlock(&g_ring_lock);
        return;
    }
    /* 複数 callback の取得順が逆でも muxer へ渡す PTS は巻き戻さない。 */
    if (timestamp_ns < g_write_timestamp_ns) timestamp_ns = g_write_timestamp_ns;
    if (len > RING_BYTES - used || g_chunk_count >= AUDIO_CHUNK_SLOTS) {
        g_dropped += (uint64_t)len;
        pthread_mutex_unlock(&g_ring_lock);
        return;
    }
    g_rate = rate;
    g_channels = channels;
    const size_t head = g_ring_write % RING_BYTES;
    const size_t first = len < RING_BYTES - head ? len : RING_BYTES - head;
    memcpy(g_ring + head, data, first);
    if (first < len) memcpy(g_ring, (const uint8_t *)data + first, len - first);
    const uint64_t start = g_ring_write;
    g_ring_write += len;
    const size_t slot = (g_chunk_read + g_chunk_count) % AUDIO_CHUNK_SLOTS;
    g_chunks[slot] = (audio_chunk_t){
        .start = start,
        .end = g_ring_write,
        .timestamp_ns = timestamp_ns,
    };
    g_chunk_count++;
    g_write_timestamp_ns = timestamp_ns + (int64_t)(len / frame_size) * 1000000000LL / rate;
    pthread_mutex_unlock(&g_ring_lock);
}

static int16_t pcm_sample_s16(const uint8_t *sample, int bits, bool is_float, bool is_unsigned) {
    if (is_float && bits == 32) {
        float value = *(const float *)sample;
        if (value > 1.0f) value = 1.0f;
        if (value < -1.0f) value = -1.0f;
        return (int16_t)(value < 0 ? value * 32768.0f : value * 32767.0f);
    }
    if (bits == 16) {
        int value = is_unsigned ? (int)*(const uint16_t *)sample - 32768
                                : (int)*(const int16_t *)sample;
        return (int16_t)value;
    }
    if (bits == 32) {
        uint32_t raw = *(const uint32_t *)sample;
        int64_t value = is_unsigned ? (int64_t)raw - 0x80000000LL : (int32_t)raw;
        return (int16_t)(value >> 16);
    }
    if (bits == 8) {
        int value = is_unsigned ? (int)*sample - 128 : (int)*(const int8_t *)sample;
        return (int16_t)(value << 8);
    }
    return 0;
}

static void push_pcm(const void *data, size_t size, int rate, int channels,
                     int bits, bool is_float, bool is_unsigned, int64_t timestamp_ns) {
    if (data == NULL || channels < 1 || rate <= 0 || (bits != 8 && bits != 16 && bits != 32) ||
        (is_float && bits != 32)) return;
    size_t input_frame_size = (size_t)channels * (size_t)(bits / 8);
    size_t frames = size / input_frame_size;
    if (frames == 0) return;

    /* ゲームの通常経路は s16 stereo。これはコピーだけで済ませる。 */
    if (bits == 16 && !is_float && !is_unsigned && channels <= 2) {
        ring_push_s16(data, frames * input_frame_size, rate, channels, timestamp_ns);
        return;
    }

    int output_channels = channels == 1 ? 1 : 2;
    const uint8_t *src = (const uint8_t *)data;
    int16_t converted[PCM_CONVERT_FRAMES * 2];
    size_t done = 0;
    while (done < frames) {
        size_t count = frames - done < PCM_CONVERT_FRAMES ? frames - done : PCM_CONVERT_FRAMES;
        for (size_t frame = 0; frame < count; frame++) {
            const uint8_t *input = src + (done + frame) * input_frame_size;
            if (channels == 1) {
                converted[frame] = pcm_sample_s16(input, bits, is_float, is_unsigned);
            } else if (channels == 2) {
                converted[frame * 2] = pcm_sample_s16(input, bits, is_float, is_unsigned);
                converted[frame * 2 + 1] = pcm_sample_s16(input + bits / 8, bits, is_float, is_unsigned);
            } else {
                int mixed = 0;
                for (int channel = 0; channel < channels; channel++) {
                    mixed += pcm_sample_s16(input + (size_t)channel * (bits / 8),
                                            bits, is_float, is_unsigned);
                }
                int16_t sample = (int16_t)(mixed / channels);
                converted[frame * 2] = sample;
                converted[frame * 2 + 1] = sample;
            }
        }
        int64_t chunk_time = timestamp_ns + (int64_t)done * 1000000000LL / rate;
        ring_push_s16(converted, count * (size_t)output_channels * 2,
                      rate, output_channels, chunk_time);
        done += count;
    }
}

static void audio_query_format(void *stream, int *rate, int *channels, int *format) {
    if (real_get_rate == NULL) {
        real_get_rate = (aaudio_get_fn)real_dlsym(RTLD_DEFAULT, "AAudioStream_getSampleRate");
    }
    if (real_get_channels == NULL) {
        real_get_channels = (aaudio_get_fn)real_dlsym(RTLD_DEFAULT, "AAudioStream_getChannelCount");
    }
    if (real_get_format == NULL) {
        real_get_format = (aaudio_get_fn)real_dlsym(RTLD_DEFAULT, "AAudioStream_getFormat");
    }
    if (real_get_rate != NULL) *rate = (int)real_get_rate(stream);
    if (real_get_channels != NULL) *channels = (int)real_get_channels(stream);
    if (real_get_format != NULL) *format = (int)real_get_format(stream);
}

static void detect_stream_format(void *stream) {
    if (g_format != 0 || real_dlsym == NULL) return;
    audio_query_format(stream, &g_aaudio_rate, &g_aaudio_channels, &g_format);
    __android_log_print(ANDROID_LOG_INFO, AUDIO_TAG,
                        "AAudio stream: rate=%d channels=%d format=%d",
                        g_aaudio_rate, g_aaudio_channels, g_format);
}

static audio_callback_t *audio_callback_for_stream(void *stream, void *user_data) {
    for (int i = 0; i < AUDIO_CALLBACK_STREAMS; i++) {
        if (g_audio_callbacks[i].stream == stream) return &g_audio_callbacks[i];
    }
    for (int i = 0; i < AUDIO_CALLBACK_STREAMS; i++) {
        audio_callback_t *entry = &g_audio_callbacks[i];
        if (entry->stream != NULL) continue;
        entry->stream = stream;
        entry->callback = g_pending_callback;
        entry->user_data = user_data;
        audio_query_format(stream, &entry->rate, &entry->channels, &entry->format);
        __android_log_print(ANDROID_LOG_INFO, AUDIO_TAG,
                            "Oboe stream: rate=%d channels=%d format=%d",
                            entry->rate, entry->channels, entry->format);
        return entry;
    }
    return NULL;
}

static int32_t custom_aaudio_data_callback(void *stream, void *user_data,
                                           void *audio_data, int32_t frames) {
    /* ゲームの合成時間を PTS に含めない。 */
    int64_t timestamp_ns = audio_clock_ns();
    audio_callback_t *entry = audio_callback_for_stream(stream, user_data);
    aaudio_data_callback_fn original = entry != NULL ? entry->callback : g_pending_callback;
    void *original_user_data = entry != NULL ? entry->user_data : user_data;
    int32_t result = original != NULL
        ? original(stream, original_user_data, audio_data, frames) : 0;
    if (atomic_load(&g_capture) && entry != NULL && audio_data != NULL && frames > 0 &&
        (entry->format == AAUDIO_FORMAT_PCM_I16 || entry->format == AAUDIO_FORMAT_PCM_FLOAT)) {
        int bits = entry->format == AAUDIO_FORMAT_PCM_I16 ? 16 : 32;
        size_t size = (size_t)frames * (size_t)entry->channels * (size_t)(bits / 8);
        push_pcm(audio_data, size, entry->rate, entry->channels, bits,
                 entry->format == AAUDIO_FORMAT_PCM_FLOAT, false, timestamp_ns);
    }
    return result;
}

static void custom_builder_set_data_callback(void *builder,
        aaudio_data_callback_fn callback, void *user_data) {
    g_pending_callback = callback;
    real_set_data_callback(builder, custom_aaudio_data_callback, user_data);
}

static int32_t custom_aaudio_write(void *stream, const void *buffer,
                                   int32_t numFrames, int64_t timeout) {
    int64_t timestamp_ns = audio_clock_ns();
    if (atomic_load(&g_capture)) detect_stream_format(stream);
    int32_t result = real_write(stream, buffer, numFrames, timeout);
    if (atomic_load(&g_capture) && result > 0 && buffer != NULL) {
        if (g_format == AAUDIO_FORMAT_PCM_I16 || g_format == AAUDIO_FORMAT_PCM_FLOAT) {
            int bits = g_format == AAUDIO_FORMAT_PCM_I16 ? 16 : 32;
            size_t size = (size_t)result * (size_t)g_aaudio_channels * (size_t)(bits / 8);
            push_pcm(buffer, size, g_aaudio_rate, g_aaudio_channels, bits,
                     g_format == AAUDIO_FORMAT_PCM_FLOAT, false, timestamp_ns);
        }
    }
    return result;
}

static int32_t custom_aaudio_close(void *stream) {
    int32_t result = real_close(stream);
    /* stream 住所の再利用で古い callback context を呼ばないようにする。 */
    for (int i = 0; i < AUDIO_CALLBACK_STREAMS; i++) {
        if (g_audio_callbacks[i].stream == stream) {
            memset(&g_audio_callbacks[i], 0, sizeof(g_audio_callbacks[i]));
        }
    }
    return result;
}

static void *custom_dlsym(void *handle, const char *name) {
    void *sym = BYTEHOOK_CALL_PREV(custom_dlsym, dlsym_fn, handle, name);
    if (name != NULL && sym != NULL) {
        if (strcmp(name, "AAudioStream_write") == 0 ||
            strcmp(name, "AAudioStreamBuilder_setDataCallback") == 0) {
            atomic_store(&g_backend_seen, true);
        }
        if (strcmp(name, "AAudioStream_write") == 0) {
            real_write = (aaudio_write_fn)sym;
            sym = (void *)&custom_aaudio_write;
        } else if (strcmp(name, "AAudioStreamBuilder_setDataCallback") == 0) {
            real_set_data_callback = (aaudio_set_data_callback_fn)sym;
            sym = (void *)&custom_builder_set_data_callback;
        } else if (strcmp(name, "AAudioStream_getSampleRate") == 0) {
            real_get_rate = (aaudio_get_fn)sym;
        } else if (strcmp(name, "AAudioStream_getChannelCount") == 0) {
            real_get_channels = (aaudio_get_fn)sym;
        } else if (strcmp(name, "AAudioStream_getFormat") == 0) {
            real_get_format = (aaudio_get_fn)sym;
        } else if (strcmp(name, "AAudioStream_close") == 0) {
            real_close = (aaudio_close_fn)sym;
            sym = (void *)&custom_aaudio_close;
        }
    }
    BYTEHOOK_POP_STACK();
    return sym;
}

void recorder_audio_install_hooks(void *hook_single_fn_ptr) {
    if (hook_single_fn_ptr == NULL || real_dlsym != NULL) return;
    real_dlsym = (dlsym_fn)dlsym(RTLD_NEXT, "dlsym");
    if (real_dlsym == NULL) {
        __android_log_print(ANDROID_LOG_ERROR, AUDIO_TAG, "Could not resolve real dlsym");
        return;
    }
    hook_single_fn hook_single = (hook_single_fn)hook_single_fn_ptr;
    void *stub = hook_single("libopenal.so", NULL, "dlsym", (void *)&custom_dlsym, NULL, NULL);
    atomic_store(&g_hook_installed, stub != NULL);
    __android_log_print(ANDROID_LOG_INFO, AUDIO_TAG, "OpenAL dlsym hook installed, stub=%p", stub);
}

/* ------------------------------- JNI ------------------------------- */

JNIEXPORT void JNICALL
Java_com_arata_kitsunelabs_launcher_recorder_RecorderBridge_nativeAudioTapStart(
        JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    g_format = 0;
    g_aaudio_rate = 0;
    g_aaudio_channels = 0;
    /* 対応表は stream と同じ寿命。録画のたびに消すと既存 OpenAL の音を拾えない。 */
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
    return atomic_load(&g_hook_installed) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_arata_kitsunelabs_launcher_recorder_RecorderBridge_nativeAudioTapBackendSeen(
        JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    return atomic_load(&g_backend_seen) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_com_arata_kitsunelabs_launcher_recorder_RecorderBridge_nativeAudioTapRate(
        JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    pthread_mutex_lock(&g_ring_lock);
    jint rate = (jint)g_rate;
    pthread_mutex_unlock(&g_ring_lock);
    return rate;
}

JNIEXPORT jint JNICALL
Java_com_arata_kitsunelabs_launcher_recorder_RecorderBridge_nativeAudioTapChannels(
        JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    pthread_mutex_lock(&g_ring_lock);
    jint channels = (jint)g_channels;
    pthread_mutex_unlock(&g_ring_lock);
    return channels;
}

JNIEXPORT jint JNICALL
Java_com_arata_kitsunelabs_launcher_recorder_RecorderBridge_nativeAudioTapRead(
        JNIEnv *env, jclass clazz, jbyteArray dst, jint length, jlongArray timing) {
    (void)clazz;
    if (dst == NULL || timing == NULL || length <= 0 ||
        (*env)->GetArrayLength(env, dst) < length ||
        (*env)->GetArrayLength(env, timing) < 3) return 0;

    pthread_mutex_lock(&g_ring_lock);
    size_t frame_size = (size_t)g_channels * 2;
    if (frame_size == 0 || g_rate <= 0) {
        pthread_mutex_unlock(&g_ring_lock);
        return 0;
    }
    const size_t used = g_ring_write - g_ring_read;
    size_t n = (size_t)length;
    if (n > used) n = used;
    n -= n % frame_size;
    if (n == 0) {
        pthread_mutex_unlock(&g_ring_lock);
        return 0;
    }

    if (g_chunk_count == 0) {
        pthread_mutex_unlock(&g_ring_lock);
        return 0;
    }
    const audio_chunk_t *chunk = &g_chunks[g_chunk_read];
    const size_t chunk_remaining = (size_t)(chunk->end - g_ring_read);
    if (n > chunk_remaining) n = chunk_remaining;
    const int64_t timestamp_ns = chunk->timestamp_ns +
        (int64_t)((g_ring_read - chunk->start) / frame_size) * 1000000000LL / g_rate;
    jlong metadata[3] = {timestamp_ns, g_rate, g_channels};
    const size_t tail = g_ring_read % RING_BYTES;
    const size_t first = n < RING_BYTES - tail ? n : RING_BYTES - tail;
    (*env)->SetByteArrayRegion(env, dst, 0, (jsize)first,
                               (const jbyte *)(g_ring + tail));
    if (first < n) {
        (*env)->SetByteArrayRegion(env, dst, (jsize)first, (jsize)(n - first),
                                   (const jbyte *)g_ring);
    }
    g_ring_read += n;
    while (g_chunk_count > 0 && g_chunks[g_chunk_read].end <= g_ring_read) {
        g_chunk_read = (g_chunk_read + 1) % AUDIO_CHUNK_SLOTS;
        g_chunk_count--;
    }
    pthread_mutex_unlock(&g_ring_lock);

    (*env)->SetLongArrayRegion(env, timing, 0, 3, metadata);
    return (jint)n;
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
