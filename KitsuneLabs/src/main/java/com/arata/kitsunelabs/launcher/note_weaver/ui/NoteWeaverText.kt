package com.arata.kitsunelabs.launcher.note_weaver.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.movtery.noteweaver.format.NbsSong
import com.arata.kitsunelabs.launcher.R
import okio.Path

@Composable
fun noteWeaverSongTitle(song: NbsSong, file: Path?): String =
    song.title.ifBlank { file?.name?.substringBeforeLast('.') ?: stringResource(R.string.note_weaver_unknown_song) }

@Composable
fun noteWeaverMetadata(value: String?): String =
    value?.takeIf { it.isNotBlank() } ?: stringResource(R.string.note_weaver_not_provided)

@Composable
fun noteWeaverAuthor(song: NbsSong): String =
    song.author?.takeIf { it.isNotBlank() } ?: stringResource(R.string.note_weaver_unknown_artist)

fun noteWeaverLibraryDuration(song: NbsSong): String {
    val tempo = song.tempo.coerceAtLeast(0.25f)
    return formatNbsTime(song.lengthTicks / tempo.toDouble())
}
