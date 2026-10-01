package com.arata.kitsunelabs.launcher.bridge

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context.CLIPBOARD_SERVICE
import androidx.annotation.Keep
import androidx.core.net.toUri
import com.arata.kitsunelabs.launcher.BuildKeys
import com.arata.kitsunelabs.launcher.context.GlobalContext
import com.arata.kitsunelabs.launcher.game.launch.Launcher
import com.arata.kitsunelabs.launcher.utils.file.shareFile
import com.arata.kitsunelabs.launcher.utils.killProgress
import com.arata.kitsunelabs.launcher.utils.logging.Logger
import com.arata.kitsunelabs.launcher.utils.network.openLink
import java.io.File

private const val TAG = "ZLNativeInvoker"

@Keep
object ZLNativeInvoker {
    @JvmStatic
    var staticLauncher: Launcher? = null

    @Keep
    @JvmStatic
    fun openLink(link: String) {
        (GlobalContext as? Activity)?.let { activity ->
            Logger.info(TAG, "collect link: $link")
            activity.runOnUiThread {
                if (link.startsWith("file:")) {
                    val newLink = formatFilePath(link) ?: return@runOnUiThread
                    Logger.info(TAG, "open link: $newLink")

                    val file = File(newLink)
                    if (link.endsWith('/')) {
                        //可能是一个目录，创建并发起浏览目录请求
                        file.mkdirs()
                        staticLauncher?.openPath(file)
                    } else {
                        shareFile(activity, file)
                        Logger.info(TAG, "In-game Share File: ${file.absolutePath}")
                    }
                } else {
                    activity.openLink(link, "*/*")
                }
            }
        }
    }

    /**
     * 格式化文件路径
     */
    private fun formatFilePath(input: String): String? {
        return try {
            val uri = input.toUri()
            if (uri.scheme == "file") {
                uri.path
            } else {
                null
            }
        } catch (_: Exception) {
            when {
                input.startsWith("file:") -> {
                    input
                        .replace(Regex("^file:/+"), "/")
                        .replace("%20", " ")
                }
                else -> null
            }
        }
    }

    @Keep
    @JvmStatic
    fun querySystemClipboard() {
        (GlobalContext as? Activity)?.let { activity ->
            activity.runOnUiThread {
                val clipData = (activity.getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager)?.primaryClip ?: run {
                    ZLBridge.clipboardReceived(null, null)
                    return@runOnUiThread
                }
                val clipItemText = clipData.getItemAt(0).text ?: run {
                    ZLBridge.clipboardReceived(null, null)
                    return@runOnUiThread
                }
                ZLBridge.clipboardReceived(clipItemText.toString(), "plain")
            }
        }
    }

    @Keep
    @JvmStatic
    fun putClipboardData(data: String, mimeType: String) {
        (GlobalContext as? Activity)?.let { activity ->
            activity.runOnUiThread {
                val clipData = when (mimeType) {
                    "text/plain" -> ClipData.newPlainText(BuildKeys.LAUNCHER_IDENTIFIER, data)
                    "text/html" -> ClipData.newHtmlText(BuildKeys.LAUNCHER_IDENTIFIER, data, data)
                    else -> null
                }
                clipData?.let {
                    (activity.getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager)?.setPrimaryClip(it)
                }
            }
        }
    }

    @Keep
    @JvmStatic
    fun jvmExit(exitCode: Int, isSignal: Boolean) {
        staticLauncher?.exit()
        staticLauncher?.onExit?.invoke(exitCode, isSignal)
        staticLauncher = null
        killProgress()
    }
}