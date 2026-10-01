package com.arata.kitsunelabs.launcher.ui.screens.content.assetinfo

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
import com.arata.kitsunelabs.launcher.ui.screens.NestedNavKey
import com.arata.kitsunelabs.launcher.ui.screens.NormalNavKey
import com.arata.kitsunelabs.launcher.ui.screens.TitledNavKey
import com.arata.kitsunelabs.launcher.ui.screens.content.download.assets.download.DownloadAssetsScreen
import com.arata.kitsunelabs.launcher.ui.screens.content.download.assets.elements.DownloadSingleOperation
import com.arata.kitsunelabs.launcher.ui.screens.navigateTo
import com.arata.kitsunelabs.launcher.ui.screens.onBack
import com.arata.kitsunelabs.launcher.ui.screens.rememberTransitionSpec
import com.arata.kitsunelabs.launcher.utils.network.isUsingMobileData
import com.arata.kitsunelabs.launcher.viewmodel.ErrorViewModel
import com.arata.kitsunelabs.launcher.viewmodel.EventViewModel

/**
 * Addons资源信息屏幕 独立于下载页面的导航栈
 */
@Composable
fun AssetInfoScreen(
    key: NestedNavKey.AssetInfo,
    mainScreenKey: TitledNavKey?,
    assetInfoScreenKey: TitledNavKey?,
    eventViewModel: EventViewModel,
    submitError: (ErrorViewModel.ThrowableMessage) -> Unit,
) {
    val backStack = key.backStack
    val stackTopKey = backStack.lastOrNull()
    LaunchedEffect(stackTopKey) {
        key.currentKey = stackTopKey
    }

    val context = LocalContext.current

    // 下载资源操作
    var operation by remember { mutableStateOf<DownloadSingleOperation>(DownloadSingleOperation.None) }
    DownloadSingleOperation(
        operation = operation,
        changeOperation = { operation = it },
        doInstall = { classes, version, gameVersions, dependencies ->
            downloadSingleForVersions(
                version = version,
                versions = gameVersions,
                folder = classes.versionFolder.folderName,
                submitError = submitError
            )
            downloadDependenciesForVersions(
                requests = dependencies,
                versions = gameVersions,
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
                entry<NormalNavKey.DownloadAssets> { assetsKey ->
                    DownloadAssetsScreen(
                        mainScreenKey = mainScreenKey,
                        parentScreenKey = key,
                        parentCurrentKey = mainScreenKey,
                        currentKey = assetInfoScreenKey,
                        key = assetsKey,
                        eventViewModel = eventViewModel,
                        onItemClicked = { classes, version, _, deps ->
                            operation = if (isUsingMobileData(context)) {
                                DownloadSingleOperation.WarningForMobileData(classes, version, deps)
                            } else {
                                DownloadSingleOperation.SelectVersion(classes, version, deps)
                            }
                        },
                        nestedNavKeyClass = NestedNavKey.AssetInfo::class.java,
                        versionsUIWeight = 7f,
                        projectUIWeight = 3f,
                    )
                }
            }
        )
    } else {
        Box(Modifier.fillMaxSize())
    }
}
