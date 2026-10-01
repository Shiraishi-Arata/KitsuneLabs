package com.arata.kitsunelabs.ui.layercontroller.data.lang

import com.arata.kitsunelabs.ui.layercontroller.observable.Modifiable
import com.arata.kitsunelabs.ui.layercontroller.utils.compareLangTag
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.Locale

/**
 * 本地化显示字符串
 * @param languageTag 语言标签
 */
@Serializable
data class LocalizedString(
    @SerialName("language_tag")
    val languageTag: String,
    @SerialName("value")
    val value: String
): Modifiable<LocalizedString> {
    override fun isModified(other: LocalizedString): Boolean {
        return this.languageTag != other.languageTag ||
                this.value != other.value
    }
}

val EmptyLocalizedString = LocalizedString(languageTag = "", value = "")

/**
 * 尝试检查语言是否匹配
 */
fun LocalizedString.check(
    locale: Locale = Locale.getDefault()
): String? = value.takeIf {
    locale.compareLangTag(languageTag)
}