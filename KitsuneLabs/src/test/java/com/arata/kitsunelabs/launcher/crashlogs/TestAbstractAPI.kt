package com.arata.kitsunelabs.launcher.crashlogs

import com.arata.kitsunelabs.launcher.crashlogs.platform.MCLogsAPI
import com.arata.kitsunelabs.launcher.crashlogs.platform.MirroredAPI
import kotlinx.coroutines.runBlocking
import org.junit.Test

class TestAbstractAPI {
    @Test
    fun testMirroredAPI() {
        runBlocking {
            MirroredAPI.onUpload("TEST CONTENT")
        }
    }

    @Test
    fun testMCLogsAPI() {
        runBlocking {
            MCLogsAPI.onUpload("TEST CONTENT")
        }
    }
}