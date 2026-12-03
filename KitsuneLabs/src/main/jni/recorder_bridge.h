#ifndef KITSUNE_RECORDER_BRIDGE_H
#define KITSUNE_RECORDER_BRIDGE_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

typedef void *(*recorder_get_proc_fn)(const char *name);

/* 描画 API ごとの出口から呼ぶ。どの経路でも Android UI は読み込まない。 */
void recorder_capture_gl(void *display, void *surface, recorder_get_proc_fn get_proc);
void recorder_capture_osm(void);
void *recorder_vk_interpose(const char *name, void *resolved);

/* 録画中はオフスクリーンへ切り替わってもゲームの寸法を維持する。 */
int recorder_wants_fullsize_pbuffer(void);

/* Vulkan の読み戻し用。0 はフレーム落としを表す。 */
int64_t recorder_capture_timestamp(void);
void recorder_submit_rgba(const void *pixels, int width, int height, int stride,
                          bool flip_vertical, bool swap_red_blue, int64_t timestamp_ns);

#endif /* KITSUNE_RECORDER_BRIDGE_H */
