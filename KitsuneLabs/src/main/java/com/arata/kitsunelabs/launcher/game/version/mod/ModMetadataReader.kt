package com.arata.kitsunelabs.launcher.game.version.mod

import com.arata.kitsunelabs.launcher.game.version.mod.reader.FabricModMetadataReader
import com.arata.kitsunelabs.launcher.game.version.mod.reader.ForgeNewModMetadataReader
import com.arata.kitsunelabs.launcher.game.version.mod.reader.ForgeOldModMetadataReader
import com.arata.kitsunelabs.launcher.game.version.mod.reader.LiteModMetadataReader
import com.arata.kitsunelabs.launcher.game.version.mod.reader.OptiFineModReader
import com.arata.kitsunelabs.launcher.game.version.mod.reader.PackMcMetadataReader
import com.arata.kitsunelabs.launcher.game.version.mod.reader.QuiltModMetadataReader
import java.io.File

interface ModMetadataReader {
    suspend fun fromLocal(modFile: File): LocalMod
}

private val NORMAL_READERS = arrayOf(
    OptiFineModReader,
    ForgeOldModMetadataReader,
    ForgeNewModMetadataReader,
    FabricModMetadataReader,
    QuiltModMetadataReader,
    PackMcMetadataReader
)

val MOD_READERS = mapOf<String, Array<ModMetadataReader>>(
    "zip" to NORMAL_READERS,
    "jar" to NORMAL_READERS,
    "litemod" to arrayOf(
        LiteModMetadataReader
    )
)