package com.arata.kitsunelabs.launcher.upgrade

/**
 * 更新检查太频繁
 */
class TooFrequentOperationException : RuntimeException(
    "Update check too frequent"
)