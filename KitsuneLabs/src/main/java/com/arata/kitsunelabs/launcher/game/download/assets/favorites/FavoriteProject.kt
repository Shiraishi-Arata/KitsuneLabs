package com.arata.kitsunelabs.launcher.game.download.assets.favorites

import android.os.Parcelable
import com.arata.kitsunelabs.launcher.game.download.assets.platform.PlatformClasses
import kotlinx.parcelize.Parcelize

/**
 * 收藏的项目本地缓存数据
 * @param projectId 项目在平台上的Id
 * @param iconUrl 项目图标链接
 * @param title 项目名
 * @param description 项目描述
 * @param authors 作者列表
 * @param classes 项目类型
 * @param followTime 收藏时间戳（ms）
 */
@Parcelize
class FavoriteProject(
    val projectId: String,
    val iconUrl: String? = null,
    val title: String,
    val description: String = "",
    val authors: List<String> = emptyList(),
    val classes: PlatformClasses,
    val followTime: Long
) : Parcelable
