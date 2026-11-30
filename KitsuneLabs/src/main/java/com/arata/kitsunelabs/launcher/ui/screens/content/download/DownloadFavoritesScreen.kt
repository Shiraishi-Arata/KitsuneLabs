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
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import com.arata.kitsunelabs.launcher.game.download.addon.platform.Platform
import com.arata.kitsunelabs.launcher.game.download.addon.platform.PlatformClasses
import com.arata.kitsunelabs.launcher.game.download.addon.quick.toQuickDownloadRequest
import com.arata.kitsunelabs.launcher.ui.screens.NestedNavDisplay
import com.arata.kitsunelabs.launcher.ui.screens.NestedNavKey
import com.arata.kitsunelabs.launcher.ui.screens.NormalNavKey
import com.arata.kitsunelabs.launcher.ui.screens.TitledNavKey
import com.arata.kitsunelabs.launcher.ui.screens.content.download.addon.elements.QuickDownloadOperation
import com.arata.kitsunelabs.launcher.ui.screens.content.download.addon.favorites.FavoritesScreen
import com.arata.kitsunelabs.launcher.ui.screens.onBack
import com.arata.kitsunelabs.launcher.ui.screens.rememberTransitionSpec

/**
 * @param swapToDownload 跳转到资源类型对应的下载分类屏幕详情页
 */
@Composable
fun DownloadFavoritesScreen(
    key: NestedNavKey.DownloadFavorites,
    mainScreenKey: TitledNavKey?,
    downloadScreenKey: TitledNavKey?,
    downloadFavoritesScreenKey: TitledNavKey?,
    onCurrentKeyChange: (TitledNavKey?) -> Unit,
    swapToDownload: (Platform, PlatformClasses, projectId: String, iconUrl: String?) -> Unit
) {
    val backStack = key.backStack
    val stackTopKey = backStack.lastOrNull()
    LaunchedEffect(stackTopKey) {
        onCurrentKeyChange(stackTopKey)
    }

    var quickOperation by remember {
        mutableStateOf<QuickDownloadOperation>(QuickDownloadOperation.None)
    }
    QuickDownloadOperation(
        operation = quickOperation,
        changeOperation = { quickOperation = it }
    )

    if (backStack.isNotEmpty()) {
        NestedNavDisplay(
            ownerKey = key,
            backStack = backStack,
            modifier = Modifier.fillMaxSize(),
            onBack = {
                onBack(backStack)
            },
            extraDecorators = listOf(
                rememberViewModelStoreNavEntryDecorator()
            ),
            transitionSpec = rememberTransitionSpec(),
            popTransitionSpec = rememberTransitionSpec(),
            entryProvider = entryProvider {
                entry<NormalNavKey.Favorites> {
                    FavoritesScreen(
                        mainScreenKey = mainScreenKey,
                        parentScreenKey = key,
                        parentCurrentKey = downloadScreenKey,
                        screenKey = NormalNavKey.Favorites,
                        currentKey = downloadFavoritesScreenKey,
                        swapToDownload = swapToDownload,
                        onQuickDownload = { entry ->
                            entry.toQuickDownloadRequest()?.let { request ->
                                quickOperation = QuickDownloadOperation.SelectVersion(request)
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
