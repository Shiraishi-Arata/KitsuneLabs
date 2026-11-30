package com.arata.kitsunelabs.launcher.game.renderer.config

import com.arata.kitsunelabs.launcher.game.renderer.LoadedRenderer
import com.arata.kitsunelabs.launcher.game.renderer.renderers.MobileGluesRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * SFPEW 兼容层开关驱动的 MobileGlues 版本支持边界
 */
class MobileGluesVersionSupportTest {
    @Test
    fun sfpewEnabledKeepsNoMinVersion() {
        val config = resolve(sfpew = true)

        assertNull(MobileGluesRenderer.getMinMCVersion(config))
        assertNull(MobileGluesRenderer.getDisplayMinMCVersion(config))
    }

    @Test
    fun sfpewDisabledLimitsMinVersionTo117() {
        val config = resolve(sfpew = false)

        // 1.16.5 及以下落在该边界之下，由版本比较逻辑判定
        assertEquals("1.17", MobileGluesRenderer.getMinMCVersion(config))
        assertEquals("1.17", MobileGluesRenderer.getDisplayMinMCVersion(config))
    }

    @Test
    fun maxVersionIsNotConfigurable() {
        val config = resolve(sfpew = false)

        assertNull(MobileGluesRenderer.getMaxMCVersion(config))
        assertNull(MobileGluesRenderer.getDisplayMaxMCVersion(config))
    }

    @Test
    fun loadedRendererFollowsResolvedConfig() {
        val enabled = LoadedRenderer(MobileGluesRenderer, resolve(sfpew = true))
        val disabled = LoadedRenderer(MobileGluesRenderer, resolve(sfpew = false))

        assertEquals(true, enabled.sfpewLayerEnabled)
        assertNull(enabled.getMinMCVersion())
        assertEquals("1.17", disabled.getMinMCVersion())
    }

    private fun resolve(sfpew: Boolean): ResolvedRendererConfig {
        val store = MemoryRendererConfigStore()
        store.putValue("renderer", "sfpewLayer", ConfigScalar.BooleanValue(sfpew))
        return resolveRendererConfig(
            rendererId = "renderer",
            spec = MobileGluesRenderer.configSpec,
            globalStore = store
        )
    }

    private class MemoryRendererConfigStore : RendererConfigStore {
        private val values = mutableMapOf<Pair<String, String>, ConfigScalar>()
        private val enabled = mutableMapOf<Pair<String, String>, Boolean>()

        override fun getValue(rendererId: String, entryId: String): ConfigScalar? =
            values[rendererId to entryId]

        override fun putValue(rendererId: String, entryId: String, value: ConfigScalar) {
            values[rendererId to entryId] = value
        }

        override fun getEnabled(rendererId: String, entryId: String): Boolean? =
            enabled[rendererId to entryId]

        override fun putEnabled(rendererId: String, entryId: String, enabled: Boolean) {
            this.enabled[rendererId to entryId] = enabled
        }

        override fun removeEntry(rendererId: String, entryId: String) {
            values.remove(rendererId to entryId)
            enabled.remove(rendererId to entryId)
        }

        override fun removeRenderer(rendererId: String) {
            values.keys.removeAll { it.first == rendererId }
            enabled.keys.removeAll { it.first == rendererId }
        }

        override fun keys(rendererId: String): Set<String> =
            (values.keys + enabled.keys).filter { it.first == rendererId }.mapTo(mutableSetOf()) { it.second }
    }
}
