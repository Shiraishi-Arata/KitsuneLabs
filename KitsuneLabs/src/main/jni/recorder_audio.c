/*
 * libopenal が出力した最終 PCM だけを拾う。MediaProjection もマイクも使わない。
 * Oboe/AAudio の全 playback を時刻で混合して同じリングへ入れる。
 * voice chat の出力もゲーム音と一緒に録り、microphone input は除外する。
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
#define AAUDIO_DIRECTION_INPUT 1
#define MIX_MAX_RATE 96000
#define MIX_OUTPUT_FRAMES 1024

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
    int direction;
    uint64_t mix_next_frame;
    bool mix_started;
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
static aaudio_get_fn real_get_direction = NULL;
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
static int g_rate = 0;
static int g_channels = 0;

/* 全 playback を同じ時刻のサンプル同士で足す。リアルタイム callback の
 * 到着順で PCM を連結しないよう、100ms 遅れで混合済み frame を出す。 */
static pthread_mutex_t g_mix_lock = PTHREAD_MUTEX_INITIALIZER;
static int32_t g_mix_samples[MIX_MAX_RATE * 2];
static uint64_t g_mix_next_frame = 0;
static uint64_t g_mix_silence_before = 0;
static int g_mix_rate = 0;
static int g_mix_channels = 0;
static bool g_mix_started = false;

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

static uint64_t mix_time_to_frame(int64_t timestamp_ns, int rate) {
    return (uint64_t)(((__uint128_t)timestamp_ns * (unsigned)rate + 999999999U) / 1000000000U);
}

static int64_t mix_frame_to_time(uint64_t frame, int rate) {
    return (int64_t)(((__uint128_t)frame * 1000000000U) / (unsigned)rate);
}

static void mix_reset(void) {
    pthread_mutex_lock(&g_mix_lock);
    memset(g_mix_samples, 0, sizeof(g_mix_samples));
    g_mix_next_frame = 0;
    g_mix_silence_before = 0;
    g_mix_rate = 0;
    g_mix_channels = 0;
    g_mix_started = false;
    for (int i = 0; i < AUDIO_CALLBACK_STREAMS; i++) {
        g_audio_callbacks[i].mix_next_frame = 0;
        g_audio_callbacks[i].mix_started = false;
    }
    pthread_mutex_unlock(&g_mix_lock);
}

static void mix_read_frame(const uint8_t *input, int channels, int bits,
                           bool is_float, bool is_unsigned, int output_channels,
                           int16_t *left, int16_t *right) {
    if (channels == 1) {
        int16_t sample = pcm_sample_s16(input, bits, is_float, is_unsigned);
        *left = sample;
        *right = sample;
        return;
    }
    if (channels == 2 && output_channels == 2) {
        *left = pcm_sample_s16(input, bits, is_float, is_unsigned);
        *right = pcm_sample_s16(input + bits / 8, bits, is_float, is_unsigned);
        return;
    }
    int mixed = 0;
    for (int channel = 0; channel < channels; channel++) {
        mixed += pcm_sample_s16(input + (size_t)channel * (bits / 8),
                                bits, is_float, is_unsigned);
    }
    int16_t sample = (int16_t)(mixed / channels);
    *left = sample;
    *right = sample;
}

static void mix_pcm(audio_callback_t *entry, const void *data, size_t size, int rate, int channels,
                    int bits, bool is_float, bool is_unsigned, int64_t timestamp_ns) {
    if (entry == NULL || data == NULL || channels < 1 || rate <= 0 || rate > MIX_MAX_RATE ||
        timestamp_ns <= 0 || (bits != 8 && bits != 16 && bits != 32) ||
        (is_float && bits != 32)) return;
    size_t input_frame_size = (size_t)channels * (size_t)(bits / 8);
    size_t frames = size / input_frame_size;
    if (frames == 0) return;
    const uint8_t *input = (const uint8_t *)data;
    uint64_t timestamp_start = mix_time_to_frame(timestamp_ns, rate);

    pthread_mutex_lock(&g_mix_lock);
    if (!g_mix_started) {
        g_mix_rate = rate;
        g_mix_channels = channels == 1 ? 1 : 2;
        g_mix_next_frame = timestamp_start;
        g_mix_started = true;
    }
    if (rate != g_mix_rate) {
        pthread_mutex_unlock(&g_mix_lock);
        return;
    }

    /* callback 毎の丸め誤差を重ねない。通常の jitter は連続 frame とみなし、
     * 10ms を超える不連続だけ壁時計へ合わせ直す。 */
    if (!entry->mix_started) {
        entry->mix_next_frame = timestamp_start;
        entry->mix_started = true;
    } else {
        uint64_t tolerance = (uint64_t)rate / 100U;
        if (tolerance < 2) tolerance = 2;
        uint64_t expected = entry->mix_next_frame;
        if (timestamp_start > expected + tolerance || expected > timestamp_start + tolerance) {
            entry->mix_next_frame = timestamp_start;
        }
    }
    uint64_t start = entry->mix_next_frame;
    entry->mix_next_frame = start + frames;

    for (size_t i = 0; i < frames; i++) {
        uint64_t frame = start + i;
        if (frame < g_mix_next_frame) continue;
        if (g_mix_silence_before != 0 && frame < g_mix_silence_before) continue;
        if (frame - g_mix_next_frame >= (uint64_t)g_mix_rate) break;
        int16_t left, right;
        mix_read_frame(input + i * input_frame_size, channels, bits, is_float, is_unsigned,
                       g_mix_channels, &left, &right);
        size_t slot = (size_t)(frame % (uint64_t)g_mix_rate) * (size_t)g_mix_channels;
        g_mix_samples[slot] += left;
        if (g_mix_channels == 2) g_mix_samples[slot + 1] += right;
    }
    pthread_mutex_unlock(&g_mix_lock);
}

/* callback が途切れても時計だけで無音を出す。AAC packet が次の効果音まで伸びない。 */
static size_t mix_pump(void) {
    int64_t now = audio_clock_ns();
    pthread_mutex_lock(&g_mix_lock);
    if (!g_mix_started) {
        pthread_mutex_unlock(&g_mix_lock);
        return 0;
    }
    uint64_t delay = atomic_load(&g_capture) ? (uint64_t)g_mix_rate / 10U : 0;
    uint64_t target = mix_time_to_frame(now, g_mix_rate);
    target = target > delay ? target - delay : 0;
    if (target <= g_mix_next_frame) {
        pthread_mutex_unlock(&g_mix_lock);
        return 0;
    }
    if (g_mix_silence_before == 0 && target - g_mix_next_frame > (uint64_t)g_mix_rate) {
        /* reader 停滞中の古い音は捨てるが、PTS は飛ばさず無音として追いつく。 */
        memset(g_mix_samples, 0, sizeof(g_mix_samples));
        g_mix_silence_before = target;
    }

    size_t frames = target - g_mix_next_frame;
    if (frames > MIX_OUTPUT_FRAMES) frames = MIX_OUTPUT_FRAMES;
    int16_t output[MIX_OUTPUT_FRAMES * 2];
    for (size_t i = 0; i < frames; i++) {
        size_t output_index = i * (size_t)g_mix_channels;
        if (g_mix_silence_before != 0 && g_mix_next_frame < g_mix_silence_before) {
            for (int channel = 0; channel < g_mix_channels; channel++) {
                output[output_index + channel] = 0;
            }
        } else {
            size_t slot = (size_t)(g_mix_next_frame % (uint64_t)g_mix_rate) *
                          (size_t)g_mix_channels;
            for (int channel = 0; channel < g_mix_channels; channel++) {
                int value = g_mix_samples[slot + channel];
                if (value > 32767) value = 32767;
                if (value < -32768) value = -32768;
                output[output_index + channel] = (int16_t)value;
                g_mix_samples[slot + channel] = 0;
            }
        }
        g_mix_next_frame++;
    }
    if (g_mix_silence_before != 0 && g_mix_next_frame >= g_mix_silence_before) {
        g_mix_silence_before = 0;
    }
    int64_t timestamp_ns = mix_frame_to_time(g_mix_next_frame - frames, g_mix_rate);
    ring_push_s16(output, frames * (size_t)g_mix_channels * 2,
                  g_mix_rate, g_mix_channels, timestamp_ns);
    pthread_mutex_unlock(&g_mix_lock);
    return frames;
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

static int audio_query_direction(void *stream) {
    if (real_get_direction == NULL && real_dlsym != NULL) {
        real_get_direction = (aaudio_get_fn)real_dlsym(RTLD_DEFAULT, "AAudioStream_getDirection");
    }
    return real_get_direction != NULL ? (int)real_get_direction(stream) : -1;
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
        entry->direction = audio_query_direction(stream);
        __android_log_print(ANDROID_LOG_INFO, AUDIO_TAG,
                            "Oboe stream: rate=%d channels=%d format=%d direction=%d",
                            entry->rate, entry->channels, entry->format, entry->direction);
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
    if (atomic_load(&g_capture) && entry != NULL &&
        entry->direction != AAUDIO_DIRECTION_INPUT && audio_data != NULL && frames > 0 &&
        (entry->format == AAUDIO_FORMAT_PCM_I16 || entry->format == AAUDIO_FORMAT_PCM_FLOAT)) {
        int bits = entry->format == AAUDIO_FORMAT_PCM_I16 ? 16 : 32;
        size_t size = (size_t)frames * (size_t)entry->channels * (size_t)(bits / 8);
        mix_pcm(entry, audio_data, size, entry->rate, entry->channels, bits,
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
    int32_t result = real_write(stream, buffer, numFrames, timeout);
    if (atomic_load(&g_capture) && result > 0 && buffer != NULL) {
        audio_callback_t *entry = audio_callback_for_stream(stream, NULL);
        if (entry != NULL && entry->direction != AAUDIO_DIRECTION_INPUT &&
            (entry->format == AAUDIO_FORMAT_PCM_I16 || entry->format == AAUDIO_FORMAT_PCM_FLOAT)) {
            int bits = entry->format == AAUDIO_FORMAT_PCM_I16 ? 16 : 32;
            size_t size = (size_t)result * (size_t)entry->channels * (size_t)(bits / 8);
            mix_pcm(entry, buffer, size, entry->rate, entry->channels, bits,
                    entry->format == AAUDIO_FORMAT_PCM_FLOAT, false, timestamp_ns);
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
        } else if (strcmp(name, "AAudioStream_getDirection") == 0) {
            real_get_direction = (aaudio_get_fn)sym;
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
    /* 対応表は stream と同じ寿命。録画のたびに消すと既存 OpenAL の音を拾えない。 */
    mix_reset();
    ring_reset();
    atomic_store(&g_capture, true);
}

JNIEXPORT void JNICALL
Java_com_arata_kitsunelabs_launcher_recorder_RecorderBridge_nativeAudioTapStop(
        JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    atomic_store(&g_capture, false);
    while (mix_pump() > 0) {
    }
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

    (void)mix_pump();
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
