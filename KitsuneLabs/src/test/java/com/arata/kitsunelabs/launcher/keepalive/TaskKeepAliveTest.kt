package com.arata.kitsunelabs.launcher.keepalive

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * 保活计数回归：acquire/release 必须严格配对。
 * 若计数下溢会出现"任务仍在运行但前台服务被停掉"，若计数泄漏则会出现"任务已结束但服务无法停止"。
 */
class TaskKeepAliveTest {

    @Before
    fun setUp() = TaskKeepAlive.reset()

    @After
    fun tearDown() = TaskKeepAlive.reset()

    @Test
    fun `acquire and release keep the count balanced`() {
        assertEquals(0, TaskKeepAlive.count)

        TaskKeepAlive.acquire()
        assertEquals(1, TaskKeepAlive.count)
        TaskKeepAlive.acquire()
        assertEquals(2, TaskKeepAlive.count)

        TaskKeepAlive.release()
        assertEquals(1, TaskKeepAlive.count)
        TaskKeepAlive.release()
        assertEquals(0, TaskKeepAlive.count)
    }

    @Test
    fun `extra release never underflows`() {
        TaskKeepAlive.release()
        assertEquals(0, TaskKeepAlive.count)

        TaskKeepAlive.acquire()
        TaskKeepAlive.release()
        //多减一次也不能变成负数
        TaskKeepAlive.release()
        assertEquals(0, TaskKeepAlive.count)
    }

    @Test
    fun `reset clears every acquired reference`() {
        repeat(5) { TaskKeepAlive.acquire() }
        assertEquals(5, TaskKeepAlive.count)

        TaskKeepAlive.reset()
        assertEquals(0, TaskKeepAlive.count)
    }

    @Test
    fun `concurrent acquire and release conserve the count`() = runBlocking<Unit> {
        val workers = 32

        coroutineScope {
            repeat(workers) {
                launch(Dispatchers.Default) {
                    TaskKeepAlive.acquire()
                }
            }
        }
        assertEquals(workers, TaskKeepAlive.count)

        coroutineScope {
            repeat(workers) {
                launch(Dispatchers.Default) {
                    TaskKeepAlive.release()
                }
            }
        }
        assertEquals(0, TaskKeepAlive.count)
    }
}
