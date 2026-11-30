package com.arata.kitsunelabs.launcher.game.download.addon.platform.modrinth

import junit.framework.TestCase.assertEquals
import junit.framework.TestCase.assertNull
import org.junit.Test

class ModrinthSearcherTest {

    @Test
    fun versionsParametersUseDocumentedEncoding() {
        val parameters = modrinthVersionsParameters(
            loaders = listOf("fabric", "quilt"),
            gameVersions = listOf("1.20.1", "1.21.1"),
            featured = true
        )

        assertEquals("[\"fabric\",\"quilt\"]", parameters["loaders"])
        assertEquals("[\"1.20.1\",\"1.21.1\"]", parameters["game_versions"])
        assertEquals("true", parameters["featured"])
        assertEquals("false", parameters["include_changelog"])
    }

    @Test
    fun versionsParametersOmitEmptyFilters() {
        val parameters = modrinthVersionsParameters(
            loaders = emptyList(),
            gameVersions = emptyList(),
            includeChangelog = true
        )

        assertNull(parameters["loaders"])
        assertNull(parameters["game_versions"])
        assertNull(parameters["featured"])
        assertEquals("true", parameters["include_changelog"])
    }
}
