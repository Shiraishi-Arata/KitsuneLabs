package com.arata.kitsunelabs.launcher.game.account.microsoft

import com.arata.kitsunelabs.launcher.R
import com.arata.kitsunelabs.launcher.ui.AndroidStringText
import com.arata.kitsunelabs.launcher.ui.androidText

class NotPurchasedMinecraftException : RuntimeException()

fun toLocal(): AndroidStringText {
    return androidText(R.string.account_logging_not_purchased_minecraft)
}
