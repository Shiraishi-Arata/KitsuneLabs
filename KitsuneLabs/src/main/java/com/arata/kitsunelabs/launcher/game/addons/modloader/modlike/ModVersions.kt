package com.arata.kitsunelabs.launcher.game.addons.modloader.modlike

import com.arata.kitsunelabs.launcher.game.download.assets.platform.mirroredModrinthSource
import com.arata.kitsunelabs.launcher.game.download.assets.platform.mirroredPlatformSearcher
import com.arata.kitsunelabs.launcher.game.download.assets.platform.modrinth.models.ModrinthVersion
import com.arata.kitsunelabs.launcher.game.download.assets.platform.modrinth.models.getPrimary
import com.arata.kitsunelabs.launcher.ui.screens.content.download.assets.elements.initAllGeneric
import com.arata.kitsunelabs.launcher.utils.logging.Logger
import kotlinx.coroutines.CancellationException

private const val TAG = "ModVersions"

/**
 * 模组版本管理类
 * @param modrinthID Modrinth 平台模组对应的 ID
 */
abstract class ModVersions(
    private val modrinthID: String
) {
    private var cacheVersions: List<ModrinthVersion>? = null

    /**
     * 获取特定版本的模组列表
     */
    suspend fun fetchVersionList(
        mcVersion: String,
        force: Boolean = false
    ): List<ModVersion>? {
        try {
            val versions = run {
                if (!force && cacheVersions != null) return@run cacheVersions!!
                mirroredPlatformSearcher(
                    searchers = mirroredModrinthSource()
                ) { searcher ->
                    searcher.getVersions(
                        projectID = modrinthID
                    ).initAllGeneric(
                        currentProjectId = modrinthID
                    )
                }.also {
                    cacheVersions = it
                }
            }

            return versions.mapNotNull { version ->
                //仅保留版本号匹配的模组版本
                if (!version.gameVersions.contains(mcVersion)) return@mapNotNull null
                //仅保留主文件
                val file = version.files.getPrimary() ?: run {
                    Logger.warning(TAG, "No file list available, skipping -> ${version.name}")
                    return@mapNotNull null
                }
                ModVersion(
                    inherit = mcVersion,
                    displayName = version.versionNumber,
                    version = version,
                    file = file
                )
            }
        } catch (_: CancellationException) {
            Logger.debug(TAG, "Client cancelled.")
            return null
        } catch (e: Exception) {
            Logger.debug(TAG, "Failed to fetch mod list! {mod id = $modrinthID}", e)
            throw e
        }
    }
}