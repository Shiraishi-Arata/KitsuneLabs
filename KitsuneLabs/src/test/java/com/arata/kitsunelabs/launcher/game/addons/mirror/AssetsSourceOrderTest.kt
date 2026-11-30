package com.arata.kitsunelabs.launcher.game.addons.mirror

import junit.framework.TestCase.assertEquals
import org.junit.Test

class AssetsSourceOrderTest {
    private val assetUrl = "https://resources.download.minecraft.net/ab/abcdef0123456789"
    private val assetMirrorUrl = "https://bmclapi2.bangbang93.com/assets/ab/abcdef0123456789"

    @Test
    fun mirrorFirstStillPrefersOfficialForAssets() {
        assertEquals(
            listOf(assetUrl, assetMirrorUrl),
            assetUrl.mapBMCLMirrorUrls(mainland = true, priority = MirrorPriority.MIRROR_FIRST)
        )
    }

    @Test
    fun mirrorFirstKeepsMirrorFirstForOtherSources() {
        val libraryUrl = "https://libraries.minecraft.net/org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3.jar"
        assertEquals(
            listOf(
                "https://bmclapi2.bangbang93.com/libraries/org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3.jar",
                libraryUrl
            ),
            libraryUrl.mapBMCLMirrorUrls(mainland = true, priority = MirrorPriority.MIRROR_FIRST)
        )
    }

    @Test
    fun officialPriorityKeepsSingleCandidate() {
        assertEquals(
            listOf(assetUrl),
            assetUrl.mapBMCLMirrorUrls(mainland = true, priority = MirrorPriority.OFFICIAL)
        )
    }
}
