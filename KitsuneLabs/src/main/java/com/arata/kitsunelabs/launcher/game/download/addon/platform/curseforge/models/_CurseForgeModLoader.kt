package com.arata.kitsunelabs.launcher.game.download.addon.platform.curseforge.models

import com.arata.kitsunelabs.launcher.game.addons.modloader.ModLoader
import com.arata.kitsunelabs.launcher.game.download.addon.platform.ModLoaderDisplayLabel
import kotlinx.parcelize.Parcelize
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

@Serializable(with = CurseForgeModLoader.Serializer::class)
@Parcelize
enum class CurseForgeModLoader(val code: Int, val apiName: String) : ModLoaderDisplayLabel {
    ANY(0, "Any") {
        override fun getDisplayName(): String = ""
    },
    FORGE(1, "Forge") {
        override fun getDisplayName(): String = ModLoader.FORGE.displayName
    },
    CAULDRON(2, "Cauldron") {
        override fun getDisplayName(): String = "Cauldron"
    },
    LITE_LOADER(3, "LiteLoader") {
        override fun getDisplayName(): String = ModLoader.LITE_LOADER.displayName
    },
    FABRIC(4, "Fabric") {
        override fun getDisplayName(): String = ModLoader.FABRIC.displayName
    },
    QUILT(5, "Quilt") {
        override fun getDisplayName(): String = ModLoader.QUILT.displayName
    },
    NEOFORGE(6, "NeoForge") {
        override fun getDisplayName(): String = ModLoader.NEOFORGE.displayName
    };

    override fun index(): Int = this.ordinal

    companion object {
        private val map = entries.associateBy { it.code }
        fun fromCode(code: Int): CurseForgeModLoader = map[code] ?: error("Unknown mod loader code: $code")
    }

    object Serializer : KSerializer<CurseForgeModLoader> {
        override val descriptor: SerialDescriptor =
            PrimitiveSerialDescriptor("CurseForgeModLoader", PrimitiveKind.INT)

        override fun deserialize(decoder: Decoder): CurseForgeModLoader {
            val code = decoder.decodeInt()
            return CurseForgeModLoader.fromCode(code)
        }

        override fun serialize(encoder: Encoder, value: CurseForgeModLoader) {
            encoder.encodeInt(value.code)
        }
    }
}

/**
 * 可视化筛选器支持的模组加载器
 */
val curseForgeModLoaderFilters = listOf(
    CurseForgeModLoader.FORGE,
    CurseForgeModLoader.FABRIC,
    CurseForgeModLoader.NEOFORGE,
    CurseForgeModLoader.QUILT
)