package com.arata.kitsunelabs.launcher.game.addons.modloader.cleanroom

import com.arata.kitsunelabs.launcher.path.GLOBAL_CLIENT
import com.arata.kitsunelabs.launcher.utils.logging.Logger
import com.arata.kitsunelabs.launcher.utils.network.safeBodyAsJson
import com.arata.kitsunelabs.launcher.utils.network.withRetry
import io.ktor.client.request.get
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant

object CleanroomVersions {
    private const val TAG = "CleanroomVersions"

    private const val LOADER_LIST_URL = "https://hmcl-dev.github.io/metadata/cleanroom/index.json"

    /**
     * 从 HMCL 源获取 Cleanroom 版本列表
     */
    suspend fun fetchLoaderList(mcVersion: String): List<CleanroomVersion>? {
        //Cleanroom 仅支持 1.12.2
        if (mcVersion != "1.12.2") {
            Logger.warning(TAG, "Cleanroom only supports 1.12.2, current input: $mcVersion")
            return null
        }

        return withContext(Dispatchers.IO) {
            try {
                withRetry(TAG, maxRetries = 2) {
                    val versions: List<ReleaseResult> = GLOBAL_CLIENT.get(LOADER_LIST_URL).safeBodyAsJson()
                    versions.map { ver ->
                        CleanroomVersion(
                            version = ver.name,
                            createdAt = Instant.parse(ver.createdAt)
                        )
                    }
                }
            } catch (_: CancellationException) {
                Logger.debug(TAG, "Client cancelled.")
                null
            } catch (e: Exception) {
                Logger.debug(TAG, "Failed to fetch loader list!", e)
                throw e
            }
        }
    }
}