package com.arata.kitsunelabs.launcher.crashlogs.platform

import com.arata.kitsunelabs.launcher.crashlogs.AbstractAPI

object MirroredAPI: AbstractAPI(
    api = "https://api.logshare.cn/1/log",
    root = "https://logshare.cn"
)