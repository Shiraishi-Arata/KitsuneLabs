package com.arata.kitsunelabs.launcher.game.download.assets.platform

/**
 * 不受支持的项目类别
 */
class UnsupportedClassesException(classes: Any?): IllegalArgumentException("Unsupported classes: $classes")