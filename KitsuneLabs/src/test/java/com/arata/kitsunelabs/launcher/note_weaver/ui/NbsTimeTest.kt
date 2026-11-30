package com.arata.kitsunelabs.launcher.note_weaver.ui

import com.movtery.noteweaver.format.NbsCustomInstrument
import com.movtery.noteweaver.format.NbsLayer
import com.movtery.noteweaver.format.NbsNote
import com.movtery.noteweaver.format.NbsSong
import junit.framework.TestCase.assertEquals
import org.junit.Test

class NbsTimeTest {

    @Test
    fun `formats tick using NBS time string layout`() {
        val song = song(tempo = 10f, lengthTicks = 40_000)

        assertEquals("00:00:00", nbsTickTime(song, 0))
        assertEquals("00:00:12", nbsTickTime(song, 123))
        assertEquals("01:01:01", nbsTickTime(song, 36_612))
    }

    @Test
    fun `tempo changer does not affect NBS time display`() {
        // 变速谱面的时间显示始终使用基础速度，与 Note Block Studio 及曲库列表一致；
        // 若错误地按变速后速度计算，40 tick / 20 tps 会显示 00:00:02
        val song = song(
            tempo = 10f,
            lengthTicks = 40,
            layers = mapOf(
                0 to NbsLayer(0, "", 100, 100, mapOf(2 to NbsNote(16, 45, 100, 100, 300)))
            ),
            customInstruments = listOf(NbsCustomInstrument(0, "Tempo Changer", "", 45, 1))
        )

        assertEquals("00:00:01", nbsTickTime(song, 10))
        assertEquals("00:00:03", nbsTickTime(song, 30))
        assertEquals("00:00:04", nbsTickTime(song, 40))
    }

    @Test
    fun `tick is clamped to song bounds and seconds are floored`() {
        val song = song(tempo = 43.46f, lengthTicks = 100)

        assertEquals(nbsTickTime(song, 0), nbsTickTime(song, -1))
        assertEquals(nbsTickTime(song, 100), nbsTickTime(song, 200))
        assertEquals("00:00:02", nbsTickTime(song, 100))
        assertEquals("00:00:59", formatNbsTime(59.9999))
    }

    private fun song(
        tempo: Float,
        lengthTicks: Int,
        layers: Map<Int, NbsLayer> = emptyMap(),
        customInstruments: List<NbsCustomInstrument> = emptyList()
    ) = NbsSong(
        version = 5,
        lengthTicks = lengthTicks,
        layerCount = layers.size,
        title = "t",
        author = "a",
        originalAuthor = "",
        description = "",
        tempo = tempo,
        loop = false,
        maxLoopCount = 0,
        loopStartTick = 0,
        layers = layers,
        customInstruments = customInstruments
    )
}
