package com.arata.kitsunelabs.launcher.ui.theme.festivals

import com.arata.kitsunelabs.launcher.utils.festival.Festival
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FestivalEffectTypeTest {

    @Test
    fun `festivals map to their registered effects`() {
        assertEquals(
            listOf(FestivalEffectType.RAIN),
            FestivalEffectType.of(listOf(Festival.QING_MING))
        )
        assertEquals(
            listOf(FestivalEffectType.SNOW),
            FestivalEffectType.of(listOf(Festival.CHRISTMAS))
        )
        assertEquals(
            listOf(FestivalEffectType.FIREWORKS),
            FestivalEffectType.of(listOf(Festival.NEW_YEAR, Festival.SPRING_FESTIVAL))
        )
        assertEquals(
            listOf(FestivalEffectType.FIREWORKS_NATIONAL),
            FestivalEffectType.of(listOf(Festival.NATIONAL_DAY))
        )
        assertEquals(
            listOf(FestivalEffectType.FIREFLIES),
            FestivalEffectType.of(listOf(Festival.MID_AUTUMN))
        )
        assertEquals(
            listOf(FestivalEffectType.BAT_SWARM),
            FestivalEffectType.of(listOf(Festival.HALLOWEEN))
        )
        assertEquals(
            listOf(FestivalEffectType.HEARTS),
            FestivalEffectType.of(listOf(Festival.VALENTINES, Festival.QIXI))
        )
    }

    @Test
    fun `repeated effect types are deduplicated`() {
        val types = FestivalEffectType.of(
            listOf(Festival.QING_MING, Festival.CHRISTMAS, Festival.QING_MING)
        )
        assertEquals(listOf(FestivalEffectType.RAIN, FestivalEffectType.SNOW), types)
    }

    @Test
    fun `festivals without effects produce no result`() {
        assertTrue(FestivalEffectType.of(listOf(Festival.DRAGON_BOAT, Festival.APRIL_FOOLS)).isEmpty())
        assertTrue(FestivalEffectType.of(emptyList()).isEmpty())
    }
}
