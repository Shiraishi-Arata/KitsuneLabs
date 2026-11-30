package com.arata.kitsunelabs.launcher.game.renderer

import androidx.annotation.WorkerThread
import com.arata.kitsunelabs.launcher.game.renderer.config.GlobalRendererConfigStore
import com.arata.kitsunelabs.launcher.game.renderer.config.ResolvedRendererConfig
import com.arata.kitsunelabs.launcher.game.renderer.config.VersionRendererConfigStore
import com.arata.kitsunelabs.launcher.game.renderer.config.resolveRendererConfig
import com.arata.kitsunelabs.launcher.game.version.installed.Version
import java.io.File

/**
 * 渲染器与其已解析配置的绑定，版本兼容边界可依赖配置解析结果
 */
class LoadedRenderer(
    val renderer: RendererInterface,
    /** 非 [ConfigurableRenderer] 时为 null */
    val config: ResolvedRendererConfig?,
) {
    /** SFPEW 兼容层开关，渲染器配置规范未声明该项时为 null */
    val sfpewLayerEnabled: Boolean? get() = config?.sfpewLayerEnabled

    fun getMinMCVersion(): String? = renderer.getMinMCVersion(config)

    fun getMaxMCVersion(): String? = renderer.getMaxMCVersion(config)

    fun getDisplayMinMCVersion(): String? = renderer.getDisplayMinMCVersion(config)

    fun getDisplayMaxMCVersion(): String? = renderer.getDisplayMaxMCVersion(config)
}

/**
 * 加载渲染器并解析其配置：全局配置必读，[version] 非空时叠加版本独立覆盖
 */
@WorkerThread
fun loadRenderer(renderer: RendererInterface, version: Version?): LoadedRenderer =
    loadRendererInternal(renderer, version?.getVersionPath())

/**
 * 同 [loadRenderer]，直接以版本目录为配置上下文
 */
@WorkerThread
fun loadRenderer(renderer: RendererInterface, versionPath: File?): LoadedRenderer =
    loadRendererInternal(renderer, versionPath)

private fun loadRendererInternal(renderer: RendererInterface, versionPath: File?): LoadedRenderer {
    if (renderer !is ConfigurableRenderer) return LoadedRenderer(renderer, null)
    return LoadedRenderer(renderer, loadResolvedConfig(renderer, versionPath))
}

/**
 * 迁移旧配置键后，按 全局配置、版本独立覆盖、规范默认值 的优先级解析渲染器配置
 */
@WorkerThread
private fun loadResolvedConfig(renderer: ConfigurableRenderer, versionPath: File?): ResolvedRendererConfig {
    val rendererId = renderer.getUniqueIdentifier()
    GlobalRendererConfigStore.migrateLegacy(rendererId, renderer.legacyConfigKeys)
    val versionStore = versionPath?.let {
        VersionRendererConfigStore(it, Renderers.getLegacyRendererIds())
    }
    return resolveRendererConfig(rendererId, renderer.configSpec, versionStore)
}
