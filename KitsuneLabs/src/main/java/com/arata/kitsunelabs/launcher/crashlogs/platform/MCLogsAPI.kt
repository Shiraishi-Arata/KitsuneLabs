package com.arata.kitsunelabs.launcher.crashlogs.platform

import com.arata.kitsunelabs.launcher.crashlogs.AbstractAPI

object MCLogsAPI: AbstractAPI(
    api = "https://api.mclo.gs/1/log",
    root = "https://mclo.gs"
)