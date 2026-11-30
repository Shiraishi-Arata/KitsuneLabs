package com.arata.kitsunelabs.launcher.note_weaver.ui

import com.movtery.noteweaver.format.NbsSong
import kotlin.math.floor

/**
 * 将 tick 按 NoteBlockStudio 的 `time_str(tick / tempo)` 规则格式化为 `HH:MM:SS`；
 * 始终使用谱面基础速度，变速谱面（Tempo Changer）只影响播放推进，不影响 NBS 时间轴显示。
 */
fun nbsTickTime(song: NbsSong, tick: Int): String {
    val safeTick = tick.coerceIn(0, song.lengthTicks.coerceAtLeast(0))
    return formatNbsTime(safeTick / song.tempo.coerceAtLeast(0.25f).toDouble())
}

fun formatNbsTime(seconds: Double): String {
    val wholeSeconds = floor(seconds).toLong()
    val hours = (wholeSeconds / 3600) % 60
    val minutes = (wholeSeconds / 60) % 60
    val secs = wholeSeconds % 60
//    val millis = (floor(seconds * 1000).toLong() % 1000).toInt()
    return "${hours.twoDigits()}:${minutes.twoDigits()}:${secs.twoDigits()}"/* + ";${millis.threeDigits()}"*/
}

private fun Long.twoDigits(): String = toString().padStart(2, '0')

//private fun Int.threeDigits(): String = toString().padStart(3, '0')
