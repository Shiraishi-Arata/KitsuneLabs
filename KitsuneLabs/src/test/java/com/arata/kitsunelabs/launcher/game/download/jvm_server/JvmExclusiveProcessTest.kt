package com.arata.kitsunelabs.launcher.game.download.jvm_server

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 互斥进程名单匹配回归：
 * :filemanager 被主界面以 BIND_AUTO_CREATE 常驻绑定、杀后必被系统重建，
 * 一旦误入"必须消失"名单，安装前的等待将永远无法满足（Forge 安装卡死的根因）。
 */
class JvmExclusiveProcessTest {

    private val main = "com.arata.kitsunelabs.launcher.v2.debug"

    @Test
    fun `jvm and game processes are exclusive`() {
        assertTrue(isJvmExclusiveProcess("$main:jvm", main))
        assertTrue(isJvmExclusiveProcess("$main:game", main))
    }

    @Test
    fun `filemanager and other sub processes are not exclusive`() {
        assertFalse(isJvmExclusiveProcess("$main:filemanager", main))
        assertFalse(isJvmExclusiveProcess(main, main))
        assertFalse(isJvmExclusiveProcess("$main:other", main))
    }

    @Test
    fun `foreign packages never match`() {
        //精确匹配主进程名+后缀，不能是 startsWith 前缀匹配
        assertFalse(isJvmExclusiveProcess("com.other.app:jvm", main))
        assertFalse(isJvmExclusiveProcess("${main}evil:jvm", main))
    }
}
