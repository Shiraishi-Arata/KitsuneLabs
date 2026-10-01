package com.arata.kitsunelabs.launcher.game.download.game.optifine

import com.arata.kitsunelabs.launcher.R
import com.arata.kitsunelabs.launcher.coroutine.Task
import com.arata.kitsunelabs.launcher.game.addons.mirror.MirrorSource
import com.arata.kitsunelabs.launcher.game.addons.mirror.SourceType
import com.arata.kitsunelabs.launcher.game.addons.mirror.orderedByGameSourcePreference
import com.arata.kitsunelabs.launcher.game.addons.mirror.runMirrorable
import com.arata.kitsunelabs.launcher.game.addons.modloader.ModLoader
import com.arata.kitsunelabs.launcher.game.addons.modloader.optifine.OptiFineVersion
import com.arata.kitsunelabs.launcher.game.addons.modloader.optifine.OptiFineVersions
import com.arata.kitsunelabs.launcher.ui.androidText
import com.arata.kitsunelabs.launcher.utils.isChinaMainland
import com.arata.kitsunelabs.launcher.utils.network.downloadFile
import com.arata.kitsunelabs.launcher.utils.network.withSpeedReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

const val OPTIFINE_DOWNLOAD_ID = "Download.OptiFine"

fun targetTempOptiFineInstaller(tempGameDir: File, tempMinecraftDir: File, fileName: String, isNewVersion: Boolean): File {
    return if (isNewVersion) File(tempGameDir, ".temp/OptiFine.jar")
    else {
        val nameFileCleaned = fileName
            .replace("OptiFine_", "")
            .replace(".jar", "")
            .replace("preview_", "")
        val nameFileFormatted = fileName
            .replace("OptiFine_", "OptiFine-")
            .replace("preview_", "")
        File(tempMinecraftDir, "libraries/optifine/OptiFine/$nameFileCleaned/$nameFileFormatted")
    }
}

fun getOptiFineDownloadTask(
    targetTempInstaller: File,
    optifine: OptiFineVersion
): Task {
    return Task.runTask(
        id = OPTIFINE_DOWNLOAD_ID,
        dispatcher = Dispatchers.IO,
        task = { task ->
            task.updateProgress(-1f)
            task.updateMessage(androidText(
                R.string.download_game_install_optifine_fetch_download_url, optifine.realVersion
            ))
            val optifineUrl = getOFUrlMirrorable(optifine)

            task.updateProgress(-1f)
            task.updateMessage(androidText(
                R.string.download_game_install_base_download_file, ModLoader.OPTIFINE.displayName, optifine.realVersion
            ))
            withSpeedReport(
                onSpeedReport = { bytes ->
                    task.updateSpeed(bytes)
                },
                onClear = {
                    task.clearSpeed()
                }
            ) {
                downloadFile(
                    url = optifineUrl,
                    outputFile = targetTempInstaller
                )
            }
        }
    )
}

fun getOptiFineModsDownloadTask(
    optifine: OptiFineVersion,
    tempModsDir: File
): Task {
    return Task.runTask(
        id = OPTIFINE_DOWNLOAD_ID,
        dispatcher = Dispatchers.IO,
        task = { task ->
            task.updateProgress(-1f)
            task.updateMessage(androidText(
                R.string.download_game_install_optifine_fetch_download_url, optifine.realVersion
            ))
            val optifineUrl = getOFUrlMirrorable(optifine)

            //开始下载为 Mod
            task.updateProgress(-1f)
            task.updateMessage(androidText(
                R.string.download_game_install_base_download_file, ModLoader.OPTIFINE.displayName, optifine.realVersion
            ))
            withSpeedReport(
                onSpeedReport = { bytes ->
                    task.updateSpeed(bytes)
                },
                onClear = {
                    task.clearSpeed()
                }
            ) { report ->
                downloadFile(
                    url = optifineUrl,
                    outputFile = File(tempModsDir, optifine.fileName),
                    sizeCallback = report
                )
            }
        }
    )
}

private suspend fun getOFUrlMirrorable(
    optifine: OptiFineVersion
): String {
    return if (isChinaMainland()) {
        runMirrorable(
            listOf(
                fetchOfficialOptiFineUrlSource(optifine),
                fetchBMCLOptiFineUrlSource(optifine)
            ).orderedByGameSourcePreference()
        )!!
    } else {
        fetchOptiFineDownloadUrl(optifine)
    }
}

/**
 * 从官方源获取 OptiFine 主文件下载链接
 */
private fun fetchOfficialOptiFineUrlSource(optifine: OptiFineVersion): MirrorSource<String> =
    MirrorSource(SourceType.OFFICIAL) { fetchOptiFineDownloadUrl(optifine) }

private fun fetchBMCLOptiFineUrlSource(optifine: OptiFineVersion): MirrorSource<String> =
    MirrorSource(SourceType.BMCLAPI) { getDownloadUrlWithBMCLAPI(optifine) }

private suspend fun fetchOptiFineDownloadUrl(
    optifine: OptiFineVersion
) = withContext(Dispatchers.IO) {
    OptiFineVersions.fetchOptiFineDownloadUrl(optifine.fileName) ?: throw CantFetchingOptiFineUrlException()
}

private fun getDownloadUrlWithBMCLAPI(optifine: OptiFineVersion): String {
    val inherit = if (optifine.inherit == "1.8" || optifine.inherit == "1.9") "${optifine.inherit}.0" else optifine.inherit
    val displayNameStripped = optifine.displayName.removePrefix("${optifine.inherit} ")

    val suffix = if (optifine.isPreview) {
        "HD_U_${displayNameStripped.replace(" ", "/")}"
    } else {
        "HD_U/$displayNameStripped"
    }

    return "https://bmclapi2.bangbang93.com/optifine/$inherit/$suffix"
}