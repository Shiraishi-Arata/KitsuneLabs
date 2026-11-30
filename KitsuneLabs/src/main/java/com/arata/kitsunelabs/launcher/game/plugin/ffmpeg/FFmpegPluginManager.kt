package com.arata.kitsunelabs.launcher.game.plugin.ffmpeg

import android.content.Context
import android.content.pm.PackageManager
import android.system.Os
import com.arata.kitsunelabs.launcher.game.plugin.ApkPlugin
import com.arata.kitsunelabs.launcher.game.plugin.cacheAppIcon
import com.arata.kitsunelabs.launcher.path.PathManager
import com.arata.kitsunelabs.launcher.utils.logging.Logger
import java.io.File

private const val TAG = "FFmpegPlugin"

object FFmpegPluginManager {
    private const val PLUGIN_PACKAGE_NAME = "net.kdt.pojavlaunch.ffmpeg"

    // 暴露为标准命令名的插件可执行文件
    // 链接名 -> 插件内的实际文件名
    private val exposedExecutables = mapOf(
        "ffmpeg" to "libffmpeg.so",
        "ffprobe" to "libffprobe.so"
    )

    var libraryPath: String? = null
        private set

    var executablePath: String? = null
        private set

    /**
     * 暴露进游戏 PATH 的目录，内含指向插件可执行文件的符号链接
     */
    var binPath: String? = null
        private set

    /**
     * 插件是否可用
     */
    var isAvailable: Boolean = false
        private set

    /**
     * 加载 FFmpeg 插件
     */
    fun loadPlugin(
        context: Context,
        loaded: (ApkPlugin) -> Unit = {}
    ) {
        binPath = null
        val manager: PackageManager = context.packageManager
        runCatching {
            val info = try {
                manager.getPackageInfo(
                    PLUGIN_PACKAGE_NAME,
                    PackageManager.GET_SHARED_LIBRARY_FILES
                )
            } catch (_: PackageManager.NameNotFoundException) {
                //未安装
                return
            }
            val applicationInfo = info.applicationInfo!!
            libraryPath = applicationInfo.nativeLibraryDir
            val ffmpegExecutable = File(libraryPath, "libffmpeg.so")
            executablePath = ffmpegExecutable.absolutePath
            isAvailable = ffmpegExecutable.exists()

            if (isAvailable) {
                createPathLinks(applicationInfo.nativeLibraryDir)
                cacheAppIcon(context, applicationInfo)
                runCatching {
                    ApkPlugin(
                        packageName = PLUGIN_PACKAGE_NAME,
                        appName = applicationInfo.loadLabel(manager).toString(),
                        appVersion = manager.getPackageInfo(PLUGIN_PACKAGE_NAME, 0).versionName ?: ""
                    )
                }.getOrNull()?.let { loaded(it) }
            }
        }.onFailure { e ->
            Logger.warning(TAG, "Failed to discover plugin", e)
        }
    }

    /**
     * 在 [PathManager.DIR_FFMPEG_BIN] 内为插件可执行文件创建标准命令名的符号链接，使其能被 PATH 检索
     */
    private fun createPathLinks(libDir: String) {
        runCatching {
            val binDir = PathManager.DIR_FFMPEG_BIN
            exposedExecutables.forEach { (name, fileName) ->
                val link = File(binDir, name)
                val target = File(libDir, fileName)
                if (!target.exists()) {
                    link.delete()
                    return@forEach
                }
                //链接缺失或已指向其他目标时重建
                val linked = runCatching { Os.readlink(link.absolutePath) }.getOrNull()
                if (linked != target.absolutePath) {
                    link.delete()
                    Os.symlink(target.absolutePath, link.absolutePath)
                }
            }
            binPath = binDir.absolutePath
        }.onFailure { e ->
            binPath = null
            Logger.warning(TAG, "Failed to expose plugin executables in PATH", e)
        }
    }
}