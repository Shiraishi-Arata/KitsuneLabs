package com.arata.kitsunelabs.launcher.game.plugin

interface Plugin {
    fun getIdentifier(): String
    fun getNativeLibPath(): String
}