package com.arata.kitsunelabs.launcher.components.jre

import android.content.Context
import com.arata.kitsunelabs.launcher.components.UnpackSingleTask
import com.arata.kitsunelabs.launcher.path.PathManager
import com.arata.kitsunelabs.launcher.utils.file.extractFromZip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipFile

class UnpackJnaTask(context: Context) : UnpackSingleTask(
    context = context,
    rootDir = PathManager.DIR_JNA,
    assetsDirName = "runtimes/jna",
    fileDirName = "jna"
) {
    override suspend fun moreProgress(file: File) {
        if (file.extension == "zip") {
            withContext(Dispatchers.IO) {
                ZipFile(file).use { zip ->
                    //解压 jna 压缩包
                    zip.extractFromZip("", this@UnpackJnaTask.rootDir)
                }
                file.delete()
            }
        }
    }
}