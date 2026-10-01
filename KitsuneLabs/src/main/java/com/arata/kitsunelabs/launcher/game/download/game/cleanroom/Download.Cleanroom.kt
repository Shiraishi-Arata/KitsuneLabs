package com.arata.kitsunelabs.launcher.game.download.game.cleanroom

import com.arata.kitsunelabs.launcher.coroutine.Task
import com.arata.kitsunelabs.launcher.game.addons.modloader.cleanroom.CleanroomVersion
import com.arata.kitsunelabs.launcher.utils.network.downloadFile
import com.arata.kitsunelabs.launcher.utils.network.withSpeedReport
import java.io.File

const val CLEANROOM_DOWNLOAD_ID = "Download.Cleanroom"

fun targetTempCleanroomInstaller(tempGameDir: File): File = File(tempGameDir, ".temp/cleanroom_installer.jar")

fun getCleanroomDownloadTask(
    targetTempInstaller: File,
    cleanroomVersion: CleanroomVersion
): Task {
    return Task.runTask(
        id = CLEANROOM_DOWNLOAD_ID,
        task = { task ->
            withSpeedReport(
                onSpeedReport = { bytes ->
                    task.updateSpeed(bytes)
                },
                onClear = {
                    task.clearSpeed()
                }
            ) { report ->
                downloadFile(
                    url = cleanroomVersion.installerUrl,
                    outputFile = targetTempInstaller,
                    sizeCallback = report
                )
            }
        }
    )
}