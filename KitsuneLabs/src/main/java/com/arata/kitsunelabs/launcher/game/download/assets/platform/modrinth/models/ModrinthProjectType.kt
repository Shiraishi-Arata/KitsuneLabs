package com.arata.kitsunelabs.launcher.game.download.assets.platform.modrinth.models

import com.arata.kitsunelabs.launcher.game.download.assets.platform.PlatformClasses
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class ModrinthProjectType(val platform: PlatformClasses?) {
    @SerialName("mod")
    MOD(PlatformClasses.MOD),

    @SerialName("modpack")
    MODPACK(PlatformClasses.MOD_PACK),

    @SerialName("resourcepack")
    RESOURCEPACK(PlatformClasses.RESOURCE_PACK),

    @SerialName("shader")
    SHADER(PlatformClasses.SHADERS),
}

fun String.mapModrinthType(): ModrinthProjectType? = when (this) {
    "mod" -> ModrinthProjectType.MOD
    "modpack" -> ModrinthProjectType.MODPACK
    "resourcepack" -> ModrinthProjectType.RESOURCEPACK
    "shader" -> ModrinthProjectType.SHADER
    else -> null
}