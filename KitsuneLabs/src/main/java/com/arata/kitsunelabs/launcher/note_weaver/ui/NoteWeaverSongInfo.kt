package com.arata.kitsunelabs.launcher.note_weaver.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arata.kitsunelabs.launcher.R
import com.arata.kitsunelabs.launcher.ui.components.verticalScrollWithBar
import com.arata.kitsunelabs.launcher.viewmodel.NoteWeaverViewModel

@Composable
fun NoteWeaverSongInfo(
    viewModel: NoteWeaverViewModel,
    modifier: Modifier = Modifier
) {
    val state = viewModel.controller.state.collectAsStateWithLifecycle().value
    val song = state.selectedSong ?: return
    val file = state.selectedFile

    Column(modifier = modifier) {
        val listState = rememberScrollState()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScrollWithBar(listState)
                .padding(all = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    modifier = Modifier.size(48.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ) {
                    Icon(
                        modifier = Modifier.padding(all = 12.dp),
                        painter = painterResource(R.drawable.ic_audio_file_filled),
                        contentDescription = null
                    )
                }
                Column {
                    Text(
                        text = stringResource(R.string.note_weaver_song_info),
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = "NBS v${song.version}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Row(
                    modifier = Modifier.padding(all = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_music_note),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = noteWeaverSongTitle(song, file),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = noteWeaverAuthor(song),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            InfoSection(title = stringResource(R.string.note_weaver_section_metadata)) {
                InfoField(stringResource(R.string.note_weaver_original_author), noteWeaverMetadata(song.originalAuthor))
                InfoField(stringResource(R.string.note_weaver_description), noteWeaverMetadata(song.description))
                InfoField(stringResource(R.string.note_weaver_imported_from), noteWeaverMetadata(song.importedFrom))
            }

            InfoSection(title = stringResource(R.string.note_weaver_section_chart)) {
                InfoField(stringResource(R.string.note_weaver_format_version), "NBS v${song.version}")
                InfoField(stringResource(R.string.note_weaver_valid_ticks), song.lengthTicks.toString())
                InfoField(stringResource(R.string.note_weaver_ticks_per_second), "${song.tempo} tps")
                InfoField(stringResource(R.string.note_weaver_note_layers), song.layers.size.toString())
            }
        }

        Row(
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            FilledTonalButton(
                onClick = viewModel::showPlayer
            ) {
                Text(text = stringResource(R.string.generic_close))
            }
        }
    }
}

@Composable
private fun InfoSection(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(
            modifier = Modifier.padding(all = 16.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            Column(
                modifier = Modifier.padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                content = { content() }
            )
        }
    }
}

@Composable
private fun InfoField(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            modifier = Modifier.weight(0.7f),
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        SelectionContainer(modifier = Modifier.weight(2f)) {
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
        }
    }
}
