package com.arata.kitsunelabs.launcher.legal

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 可用协议数据类
 */
@Serializable
data class AvailableAgreement(
    /** 协议版本 */
    @SerialName("version")
    val version: String,
    @SerialName("files")
    val files: List<DocumentFile>
) {
    @Serializable
    data class DocumentFile(
        /** 生效/执行地区 */
        @SerialName("effective_region")
        val effectiveRegion: String,
        /** 可显示的协议文件 */
        @SerialName("data_list")
        val dataList: List<Data>
    ) {
        @Serializable
        data class Data(
            /** 协议的显示名称/标题 */
            @SerialName("title")
            val title: String,
            /** 协议文件在assets/内的相对路径 */
            @SerialName("path")
            val path: String
        )
    }
}
