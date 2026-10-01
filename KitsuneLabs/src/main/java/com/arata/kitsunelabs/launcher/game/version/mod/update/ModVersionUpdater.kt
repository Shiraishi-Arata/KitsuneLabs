package com.arata.kitsunelabs.launcher.game.version.mod.update

import com.arata.kitsunelabs.launcher.R
import com.arata.kitsunelabs.launcher.coroutine.Task
import com.arata.kitsunelabs.launcher.game.download.assets.platform.PlatformVersion
import com.arata.kitsunelabs.launcher.game.download.assets.platform.mcim.mapMCIMMirrorUrls
import com.arata.kitsunelabs.launcher.game.download.engine.findHttpCode
import com.arata.kitsunelabs.launcher.game.version.download.DEFAULT_DOWNLOAD_THREADS
import com.arata.kitsunelabs.launcher.game.version.download.DownloadTask
import com.arata.kitsunelabs.launcher.game.version.download.runBatchDownloads
import com.arata.kitsunelabs.launcher.ui.androidText
import com.arata.kitsunelabs.launcher.utils.file.formatFileSize
import kotlinx.coroutines.CancellationException
import java.io.File
import java.io.FileNotFoundException

private const val TAG = "ModVersionUpdater"

class ModVersionUpdater(
    val mods: List<PlatformVersion>,
    private val targetDir: File,
    private val maxDownloadThreads: Int = DEFAULT_DOWNLOAD_THREADS
) {
    suspend fun startDownload(task: Task) {
        val tasks = mods.map { newVersion ->
            DownloadTask(
                urls = newVersion.platformDownloadUrl().mapMCIMMirrorUrls(),
                verifyIntegrity = true,
                targetFile = File(targetDir, newVersion.platformFileName()),
                sha1 = newVersion.platformSha1()
            )
        }

        try {
            task.runBatchDownloads(
                tasks = tasks,
                maxConnections = maxDownloadThreads,
                retryRounds = 1,
                onSnapshot = { snapshot ->
                    task.updateSpeed(snapshot.speedBytesPerSec)
                    task.updateMessage(
                        androidText(
                            R.string.mods_update_updating,
                            snapshot.downloadedFiles, snapshot.totalFiles,
                            formatFileSize(snapshot.downloadedBytes)
                        )
                    )
                },
                acceptFailure = { modTask, error ->
                    val skipped = error is FileNotFoundException || error.findHttpCode() == 404
                    if (skipped) {
                        //已上架又下架的资源，直接删除本地旧版并视为完成
                        modTask.targetFile.delete()
                    }
                    skipped
                }
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw e
        }

        task.updateProgress(1f)
        task.updateMessage(null)
    }
}
