package com.arata.kitsunelabs.launcher.game.addons.modloader.cleanroom

import com.arata.kitsunelabs.launcher.game.addons.modloader.AddonVersion
import java.time.Instant

/**
 * Cleanroom 版本
 * @param version 版本名称（可直接向用户展示）
 * @param createdAt 创建时间
 */
class CleanroomVersion(
    val version: String,
    val createdAt: Instant
): AddonVersion(
    //固定写死 1.12.2
    inherit = "1.12.2"
) {
    /**
     * Cleanroom 安装器下载链接
     */
    val installerUrl: String
        get() = "https://hmcl-dev.github.io/metadata/cleanroom/files/cleanroom-$version-installer.jar"

    override fun getAddonVersion(): String = this.version

    override fun isVersion(versionString: String): Boolean {
        return this.version == versionString
    }
}