package com.arata.kitsunelabs.launcher

private val encoded = byteArrayOf(90, 97, 108, 105, 116, 104, 32, 76, 97, 117, 110, 99, 104, 101, 114)
fun launcherName(): String = String(encoded, Charsets.UTF_8)