package com.arata.kitsunelabs.launcher.utils.file

interface ZipEntryBase {
    val name: String
    val isDirectory: Boolean
}