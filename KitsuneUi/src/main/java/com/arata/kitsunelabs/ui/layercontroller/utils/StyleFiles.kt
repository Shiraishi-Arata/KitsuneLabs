package com.arata.kitsunelabs.ui.layercontroller.utils

import com.arata.kitsunelabs.ui.layercontroller.data.ButtonStyle
import com.arata.kitsunelabs.ui.layercontroller.data.JoystickStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 将控件外观样式保存到目标文件夹，文件名为样式 uuid
 * @return 保存的文件
 */
suspend fun ButtonStyle.saveToStyleFile(dir: File): File {
    val style = this
    return writeStyleFile(dir, uuid) {
        layoutJson.encodeToString(ButtonStyle.serializer(), style)
    }
}

/**
 * 将摇杆样式保存到目标文件夹，文件名为样式 uuid
 * @return 保存的文件
 */
suspend fun JoystickStyle.saveToStyleFile(dir: File): File {
    val style = this
    return writeStyleFile(dir, uuid) {
        layoutJson.encodeToString(JoystickStyle.serializer(), style)
    }
}

/**
 * 从文件加载控件外观样式
 */
fun loadButtonStyle(file: File): ButtonStyle {
    return layoutJson.decodeFromString(ButtonStyle.serializer(), file.readText())
}

/**
 * 从文件加载摇杆样式
 */
fun loadJoystickStyle(file: File): JoystickStyle {
    return layoutJson.decodeFromString(JoystickStyle.serializer(), file.readText())
}

private suspend fun writeStyleFile(
    dir: File,
    uuid: String,
    encode: () -> String
): File = withContext(Dispatchers.IO) {
    val file = File(dir, "$uuid.json")
    val parentDir = file.parentFile ?: File(".")
    parentDir.mkdirs()

    // 先写入临时文件再替换目标文件
    val tempFile = File(parentDir, "${file.name}.tmp")
    try {
        tempFile.writeText(encode())
        if (!tempFile.renameTo(file)) {
            tempFile.copyTo(file, overwrite = true)
            tempFile.delete()
        }
    } catch (e: Exception) {
        tempFile.delete()
        throw e
    }
    file
}
