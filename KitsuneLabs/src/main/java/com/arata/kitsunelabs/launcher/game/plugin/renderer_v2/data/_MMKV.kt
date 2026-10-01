package com.arata.kitsunelabs.launcher.game.plugin.renderer_v2.data

import com.tencent.mmkv.MMKV

/**
 * 渲染器插件环境变量配置 MMKV，按包名隔离存储各可配置环境变量的值
 */
fun rendererEnvMMKV(): MMKV = MMKV.mmkvWithID("RendererEnvConfig", MMKV.MULTI_PROCESS_MODE)
