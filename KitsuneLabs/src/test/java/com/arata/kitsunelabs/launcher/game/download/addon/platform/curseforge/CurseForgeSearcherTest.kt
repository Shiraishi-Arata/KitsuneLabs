package com.arata.kitsunelabs.launcher.game.download.addon.platform.curseforge

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class CurseForgeSearcherTest {
    @Test
    fun fullPageAtPaginationLimitDoesNotRequestBeyondLimit() = runBlocking {
        val requestCount = AtomicInteger()
        val maximumIndex = AtomicInteger()

        val versions = getAllVersions<Int, String>(
            pageSize = CURSEFORGE_MAX_PAGE_SIZE,
            chunkSize = 20,
            maxConcurrent = 10,
            checkNotEmpty = { true },
            asyncVersions = { index, pageSize ->
                require(index <= CURSEFORGE_MAX_PAGINATION_RESULTS - pageSize)
                requestCount.incrementAndGet()
                maximumIndex.accumulateAndGet(index, ::maxOf)
                index
            },
            processVersions = {
                // 始终模拟满页，覆盖“第 10000 条之后仍尝试下一页”的边界。
                emptyList<String>() to CURSEFORGE_MAX_PAGE_SIZE
            }
        )

        assertTrue(versions.isEmpty())
        assertEquals(CURSEFORGE_MAX_PAGINATION_RESULTS / CURSEFORGE_MAX_PAGE_SIZE, requestCount.get())
        assertEquals(CURSEFORGE_MAX_PAGINATION_RESULTS - CURSEFORGE_MAX_PAGE_SIZE, maximumIndex.get())
    }
}
