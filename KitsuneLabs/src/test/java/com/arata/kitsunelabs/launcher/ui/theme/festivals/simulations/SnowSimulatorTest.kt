package com.arata.kitsunelabs.launcher.ui.theme.festivals.simulations

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class SnowSimulatorTest {

    private val width = 1080f
    private val height = 2340f
    private val density = 2.75f

    @Test
    fun `flake count stays stable while recycling`() {
        val simulator = SnowSimulator(Random(42))
        simulator.resize(width, height, density)
        val delta = 1f / 60f

        repeat(60 * 60) { simulator.step(delta) }
        assertEquals(95, simulator.particles.size)

        repeat(60 * 60) { simulator.step(delta) }
        assertEquals(95, simulator.particles.size)
    }

    @Test
    fun `flakes fall downwards`() {
        val simulator = SnowSimulator(Random(42))
        simulator.resize(width, height, density)
        repeat(60) { simulator.step(1f / 60f) }

        val before = simulator.particles.map { it.y }
        repeat(15) { simulator.step(1f / 60f) }
        val after = simulator.particles.map { it.y }

        // 相同索引下雪片总体下落（正弦摆动不改变整体趋势）
        assertTrue(before.zip(after).count { (y0, y1) -> y1 > y0 } > before.size / 2)
    }

}
