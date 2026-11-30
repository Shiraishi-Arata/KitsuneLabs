package com.arata.kitsunelabs.launcher.game.download.addon.platform.curseforge

import com.arata.kitsunelabs.launcher.game.download.addon.platform.curseforge.models.CurseForgeModLoader
import junit.framework.TestCase.assertEquals
import junit.framework.TestCase.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class CurseForgeSearchRequestTest {

    @Test
    fun modLoaderCanFilterWithoutGameVersion() {
        val parameters = CurseForgeSearchRequest(
            gameVersion = null,
            modLoader = CurseForgeModLoader.FABRIC
        ).toParameters()

        assertEquals("[\"Fabric\"]", parameters["modLoaderTypes"])
        assertNull(parameters["modLoaderType"])
    }

    @Test
    fun rejectsPageSizeAboveLimit() {
        assertThrows(IllegalArgumentException::class.java) {
            CurseForgeSearchRequest(pageSize = CURSEFORGE_MAX_PAGE_SIZE + 1).toParameters()
        }
    }

    @Test
    fun rejectsPaginationBeyondLimit() {
        assertThrows(IllegalArgumentException::class.java) {
            CurseForgeSearchRequest(
                index = CURSEFORGE_MAX_PAGINATION_RESULTS - 1,
                pageSize = 2
            ).toParameters()
        }
    }
}
