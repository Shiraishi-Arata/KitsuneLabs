package com.arata.kitsunelabs.launcher.ui.screens.content.download

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.arata.kitsunelabs.launcher.game.download.assets.downloadDependenciesForVersions
import com.arata.kitsunelabs.launcher.game.download.assets.downloadSingleForVersions
import com.arata.kitsunelabs.launcher.game.download.assets.platform.PlatformClasses
import com.arata.kitsunelabs.launcher.game.version.saves.unpackSaveZip
import com.arata.kitsunelabs.launcher.ui.screens.NestedNavKey
import com.arata.kitsunelabs.launcher.ui.screens.NormalNavKey
import com.arata.kitsunelabs.launcher.ui.screens.TitledNavKey
import com.arata.kitsunelabs.launcher.ui.screens.content.download.assets.download.DownloadAssetsScreen
import com.arata.kitsunelabs.launcher.ui.screens.content.download.assets.elements.DownloadSingleOperation
import com.arata.kitsunelabs.launcher.ui.screens.content.download.assets.search.SearchSavesScreen
import com.arata.kitsunelabs.launcher.ui.screens.navigateTo
import com.arata.kitsunelabs.launcher.ui.screens.onBack
import com.arata.kitsunelabs.launcher.ui.screens.rememberTransitionSpec
import com.arata.kitsunelabs.launcher.utils.network.isUsingMobileData
import com.arata.kitsunelabs.launcher.viewmodel.ErrorViewModel
import com.arata.kitsunelabs.launcher.viewmodel.EventViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.apache.commons.io.FileUtils
import java.io.File

@Composable
fun DownloadSavesScreen(
    key: NestedNavKey.DownloadSaves,
    mainScreenKey: TitledNavKey?,
    downloadScreenKey: TitledNavKey?,
    downloadSavesScreenKey: TitledNavKey?,
    onCurrentKeyChange: (TitledNavKey?) -> Unit,
    submitError: (ErrorViewModel.ThrowableMessage) -> Unit,
    eventViewModel: EventViewModel
) {
    val backStack = key.backStack
    val stackTopKey = backStack.lastOrNull()
    LaunchedEffect(stackTopKey) {
        onCurrentKeyChange(stackTopKey)
    }

    val context = LocalContext.current

    //下载资源操作
    var operation by remember { mutableStateOf<DownloadSingleOperation>(DownloadSingleOperation.None) }
    DownloadSingleOperation(
        operation = operation,
        changeOperation = { operation = it },
        doInstall = { classes, version, versions, dependencies ->
            downloadSingleForVersions(
                version = version,
                versions = versions,
                folder = classes.versionFolder.folderName,
                onFileCopied = { file, folder ->
                    unpackSaveZip(
                        zipFile = file,
                        targetPath = folder
                    )
                },
                onFileCancelled = { file, folder ->
                    CoroutineScope(Dispatchers.IO).launch {
                        FileUtils.deleteQuietly(
                            File(folder, file.nameWithoutExtension)
                        )
                    }
                },
                submitError = submitError
            )
            downloadDependenciesForVersions(
                requests = dependencies,
                versions = versions,
                submitError = submitError
            )
        },
        onDependencyClicked = { platform, projectId, classes ->
            backStack.navigateTo(
                NormalNavKey.DownloadAssets(platform, projectId, classes)
            )
        }
    )

    if (backStack.isNotEmpty()) {
        NavDisplay(
            backStack = backStack,
            modifier = Modifier.fillMaxSize(),
            onBack = {
                onBack(backStack)
            },
            entryDecorators = listOf(
                rememberSaveableStateHolderNavEntryDecorator(),
                rememberViewModelStoreNavEntryDecorator()
            ),
            transitionSpec = rememberTransitionSpec(),
            popTransitionSpec = rememberTransitionSpec(),
            entryProvider = entryProvider {
                entry<NormalNavKey.SearchSaves> {
                    SearchSavesScreen(
                        mainScreenKey = mainScreenKey,
                        downloadScreenKey = downloadScreenKey,
                        downloadSavesScreenKey = key,
                        downloadSavesScreenCurrentKey = downloadSavesScreenKey
                    ) { platform, projectId, _ ->
                        backStack.navigateTo(
                            NormalNavKey.DownloadAssets(platform, projectId, PlatformClasses.SAVES)
                        )
                    }
                }
                entry<NormalNavKey.DownloadAssets> { assetsKey ->
                    DownloadAssetsScreen(
                        mainScreenKey = mainScreenKey,
                        parentScreenKey = key,
                        parentCurrentKey = downloadScreenKey,
                        currentKey = downloadSavesScreenKey,
                        key = assetsKey,
                        eventViewModel = eventViewModel,
                        onItemClicked = { classes, version, _, deps ->
                            operation = if (isUsingMobileData(context)) {
                                DownloadSingleOperation.WarningForMobileData(classes, version, deps)
                            } else {
                                DownloadSingleOperation.SelectVersion(classes, version, deps)
                            }
                        }
                    )
                }
            }
        )
    } else {
        Box(Modifier.fillMaxSize())
    }
}