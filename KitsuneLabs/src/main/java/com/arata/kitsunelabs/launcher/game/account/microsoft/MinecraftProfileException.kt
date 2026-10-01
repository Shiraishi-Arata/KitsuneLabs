package com.arata.kitsunelabs.launcher.game.account.microsoft

import com.arata.kitsunelabs.launcher.R
import com.arata.kitsunelabs.launcher.game.account.microsoft.MinecraftProfileException.ExceptionStatus.BLOCKED_IP
import com.arata.kitsunelabs.launcher.game.account.microsoft.MinecraftProfileException.ExceptionStatus.FREQUENT
import com.arata.kitsunelabs.launcher.game.account.microsoft.MinecraftProfileException.ExceptionStatus.PROFILE_NOT_EXISTS
import com.arata.kitsunelabs.launcher.ui.AndroidStringText
import com.arata.kitsunelabs.launcher.ui.androidText

/**
 * Minecraft 配置获取异常
 */
class MinecraftProfileException(val status: ExceptionStatus) : RuntimeException() {
    enum class ExceptionStatus {
        /**
         * 登陆过于频繁
         */
        FREQUENT,

        /**
         * IP 地址被禁止
         */
        BLOCKED_IP,

        /**
         * 未创建配置
         */
        PROFILE_NOT_EXISTS
    }
}

fun MinecraftProfileException.toLocal(): AndroidStringText {
    return androidText(
        when (status) {
            FREQUENT -> R.string.account_logging_frequent
            BLOCKED_IP -> R.string.account_logging_blocked_ip
            PROFILE_NOT_EXISTS -> R.string.account_logging_profile_not_exists
        }
    )
}