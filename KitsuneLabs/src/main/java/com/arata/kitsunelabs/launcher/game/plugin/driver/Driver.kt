package com.arata.kitsunelabs.launcher.game.plugin.driver

import com.arata.kitsunelabs.launcher.game.plugin.ApkPlugin
import com.arata.kitsunelabs.launcher.game.plugin.Plugin

class Driver(
    val id: String,
    appName: String,
    appVersion: String,
    val name: String,
    val summary: String? = null,
    val path: String,
    val isLauncher: Boolean,
): ApkPlugin(
    packageName = id,
    appName = appName,
    appVersion = appVersion
), Plugin {
    override fun getIdentifier(): String = id
    override fun getNativeLibPath(): String = path
}
