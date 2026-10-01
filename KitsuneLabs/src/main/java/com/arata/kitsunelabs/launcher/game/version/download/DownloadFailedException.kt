package com.arata.kitsunelabs.launcher.game.version.download

class DownloadFailedException(
    message: String? = null,
    cause: Throwable? = null
) : RuntimeException(message, cause)
