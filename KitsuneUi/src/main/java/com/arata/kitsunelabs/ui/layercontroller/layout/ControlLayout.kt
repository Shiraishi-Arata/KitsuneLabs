package com.arata.kitsunelabs.ui.layercontroller.layout

import com.arata.kitsunelabs.ui.layercontroller.EDITOR_VERSION
import com.arata.kitsunelabs.ui.layercontroller.data.ButtonStyle
import com.arata.kitsunelabs.ui.layercontroller.data.JoystickStyle
import com.arata.kitsunelabs.ui.layercontroller.data.lang.EmptyTranslatableString
import com.arata.kitsunelabs.ui.layercontroller.data.lang.TranslatableString
import com.arata.kitsunelabs.ui.layercontroller.data.legacy.LegacySpecial
import com.arata.kitsunelabs.ui.layercontroller.layout.ControlLayout.Info
import com.arata.kitsunelabs.ui.layercontroller.observable.Modifiable
import com.arata.kitsunelabs.ui.layercontroller.observable.isModified
import com.arata.kitsunelabs.ui.layercontroller.updateLayoutToNew
import com.arata.kitsunelabs.ui.layercontroller.utils.layoutJson
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/**
 * 描述一个控制布局结构
 * @param info 控制布局基本信息
 * @param layers 控制层级列表
 * @param editorVersion 使用编辑器版本
 */
@Serializable
data class ControlLayout(
    @SerialName("info")
    val info: Info,
    @SerialName("layers")
    val layers: List<ControlLayer> = emptyList(),
    @SerialName("styles")
    val styles: List<ButtonStyle> = emptyList(),
    @SerialName("joystickStyles")
    val joystickStyles: List<JoystickStyle> = emptyList(),
    @SerialName("editorVersion")
    val editorVersion: Int
): Modifiable<ControlLayout> {
    @Serializable
    data class Info(
        @SerialName("name")
        val name: TranslatableString,
        @SerialName("author")
        val author: TranslatableString,
        @SerialName("description")
        val description: TranslatableString,
        @SerialName("versionCode")
        val versionCode: Int,
        @SerialName("versionName")
        val versionName: String
    ): Modifiable<Info> {
        override fun isModified(other: Info): Boolean {
            return other.name.isModified(this.name) ||
                    other.author.isModified(this.author) ||
                    other.description.isModified(this.description) ||
                    this.versionCode != other.versionCode ||
                    this.versionName != other.versionName
        }
    }

    override fun isModified(other: ControlLayout): Boolean {
        return this.info.isModified(other.info) ||
                this.layers.isModified(other.layers) ||
                this.styles.isModified(other.styles) ||
                this.joystickStyles.isModified(other.joystickStyles) ||
                this.editorVersion != other.editorVersion
    }
}

val EmptyLayoutInfo = Info(
    name = EmptyTranslatableString,
    author = EmptyTranslatableString,
    description = EmptyTranslatableString,
    versionCode = 0,
    versionName = ""
)

val EmptyControlLayout = ControlLayout(
    editorVersion = EDITOR_VERSION,
    info = EmptyLayoutInfo,
    layers = emptyList(),
    styles = emptyList(),
    joystickStyles = emptyList(),
)

/**
 * 从文件加载控制布局配置（检查版本号，大于编辑器版本则抛出`IllegalArgumentException`）
 */
fun loadLayoutFromFile(file: File): ControlLayout {
    val jsonString = file.readText()
    return loadLayoutFromString(jsonString)
}

fun loadLayoutFromString(jsonString: String): ControlLayout {
    val jsonObject = layoutJson.decodeFromString<JsonObject>(jsonString)
    if (jsonObject["editorVersion"] == null) throw SerializationException("The file does not contain the key \"editorVersion\".")
    val version = jsonObject["editorVersion"]!!.jsonPrimitive.int
    if (version <= EDITOR_VERSION) {
        val legacyJoystickStyle = if (version < 12) {
            jsonObject["special"]?.let { specialElement ->
                //在反序列化前尝试提取旧版 special 字段
                try {
                    layoutJson.decodeFromJsonElement(LegacySpecial.serializer(), specialElement).joystickStyle?.toJoystickStyle()
                } catch (_: Exception) {
                    null
                }
            }
        } else null

        var layout = layoutJson.decodeFromString<ControlLayout>(jsonString)
        if (version < EDITOR_VERSION) layout = updateLayoutToNew(layout)

        if (legacyJoystickStyle != null) {
            //迁移至新版摇杆样式列表
            layout = layout.copy(
                joystickStyles = layout.joystickStyles + legacyJoystickStyle
            )
        }

        return layout
    } else {
        throw IllegalArgumentException("Control layout versions are not supported!")
    }
}

/**
 * 从文件加载控制布局配置（不检查版本号）
 */
fun loadLayoutFromFileUncheck(file: File): ControlLayout {
    val jsonString = file.readText()
    return layoutJson.decodeFromString<ControlLayout>(jsonString)
}