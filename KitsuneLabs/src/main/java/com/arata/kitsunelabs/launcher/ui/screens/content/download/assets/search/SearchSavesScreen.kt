package com.arata.kitsunelabs.launcher.ui.screens.content.download.assets.search

import androidx.compose.runtime.Composable
import com.arata.kitsunelabs.launcher.game.download.assets.platform.Platform
import com.arata.kitsunelabs.launcher.game.download.assets.platform.PlatformClasses
import com.arata.kitsunelabs.launcher.game.download.assets.platform.curseforge.models.CurseForgeSavesCategory
import com.arata.kitsunelabs.launcher.ui.screens.NormalNavKey
import com.arata.kitsunelabs.launcher.ui.screens.TitledNavKey

@Composable
fun SearchSavesScreen(
    mainScreenKey: TitledNavKey?,
    downloadScreenKey: TitledNavKey?,
    downloadSavesScreenKey: TitledNavKey,
    downloadSavesScreenCurrentKey: TitledNavKey?,
    swapToDownload: (Platform, projectId: String, iconUrl: String?) -> Unit = { _, _, _ -> }
) {
    SearchAssetsScreen(
        mainScreenKey = mainScreenKey,
        parentScreenKey = downloadSavesScreenKey,
        parentCurrentKey = downloadScreenKey,
        screenKey = NormalNavKey.SearchSaves,
        currentKey = downloadSavesScreenCurrentKey,
        platformClasses = PlatformClasses.SAVES,
        initialPlatform = Platform.CURSEFORGE,
        enablePlatform = false,
        getCategories = { CurseForgeSavesCategory.entries },
        mapCategories = { platform, string ->
            CurseForgeSavesCategory.entries.find { it.describe() == string }
        },
        swapToDownload = swapToDownload
    )
}