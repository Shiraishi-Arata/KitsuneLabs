package com.arata.kitsunelabs.launcher.game.addons.modloader.cleanroom

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ReleaseResult(
    @SerialName("name")
    val name: String,
    @SerialName("created_at")
    val createdAt: String
)
