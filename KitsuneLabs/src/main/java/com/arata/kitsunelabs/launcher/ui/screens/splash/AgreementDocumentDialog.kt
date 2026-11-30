package com.arata.kitsunelabs.launcher.ui.screens.splash

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.arata.kitsunelabs.launcher.R
import com.arata.kitsunelabs.launcher.context.readAssetFile
import com.arata.kitsunelabs.launcher.legal.AvailableAgreement
import com.arata.kitsunelabs.launcher.ui.components.AppDialog
import com.arata.kitsunelabs.launcher.ui.components.CardTitleLayout
import com.arata.kitsunelabs.launcher.ui.components.MarkdownView
import com.arata.kitsunelabs.launcher.ui.components.fadeEdge
import com.arata.kitsunelabs.launcher.ui.components.verticalScrollWithBar
import com.arata.kitsunelabs.launcher.ui.theme.cardColor
import com.arata.kitsunelabs.launcher.ui.theme.onCardColor
import com.arata.kitsunelabs.launcher.utils.logging.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private sealed interface DocumentOperation {
    data object Loading : DocumentOperation
    data class Loaded(val content: String): DocumentOperation
    data object Failed : DocumentOperation
}

@Composable
fun AgreementDocumentDialog(
    document: AvailableAgreement.DocumentFile.Data,
    onDismissRequest: () -> Unit
) {
    val context = LocalContext.current
    var content by remember {
        mutableStateOf<DocumentOperation>(DocumentOperation.Loading)
    }

    LaunchedEffect(document.path) {
        content = DocumentOperation.Loading
        content = withContext(Dispatchers.IO) {
            runCatching {
                val string = context.readAssetFile(document.path)
                DocumentOperation.Loaded(string)
            }.onFailure { e ->
                Logger.warning(
                    "AgreementDocumentDialog",
                    "Failed to read agreement document: ${document.path}",
                    e
                )
            }.getOrDefault(DocumentOperation.Failed)
        }
    }

    AppDialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .fillMaxHeight(0.9f)
                .padding(all = 6.dp),
            shape = MaterialTheme.shapes.large,
            color = cardColor(false),
            contentColor = onCardColor(),
            shadowElevation = 6.dp,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                CardTitleLayout(
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .padding(all = 4.dp)
                            .fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                                .weight(1f),
                            text = document.title
                        )

                        TextButton(
                            onClick = onDismissRequest
                        ) {
                            Text(text = stringResource(R.string.generic_close))
                        }
                    }
                }

                when (val operation = content) {
                    is DocumentOperation.Loading -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                    is DocumentOperation.Loaded -> {
                        val listState = rememberScrollState()
                        MarkdownView(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .fadeEdge(listState)
                                .verticalScrollWithBar(listState)
                                .padding(all = 12.dp),
                            content = operation.content.ifEmpty {
                                stringResource(R.string.agreement_content_unavailable)
                            }
                        )
                    }
                    is DocumentOperation.Failed -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(20.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.agreement_content_unavailable),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }
}
