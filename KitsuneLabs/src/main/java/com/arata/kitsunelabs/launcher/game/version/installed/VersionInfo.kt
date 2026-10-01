package com.arata.kitsunelabs.launcher.game.version.installed

import android.os.Parcelable
import androidx.annotation.Keep
import com.arata.kitsunelabs.launcher.game.addons.modloader.ModLoader
import kotlinx.parcelize.Parcelize

@Keep
@Parcelize
class VersionInfo(
    val minecraftVersion: String,
    val quickPlay: QuickPlay,
    val loaderInfo: LoaderInfo?
): Parcelable {
    /**
     * 拼接Minecraft的版本信息，包括ModLoader信息
     * @return 用", "分割的信息字符串
     */
    fun getInfoString(): String {
        val infoList = mutableListOf<String>().apply {
            add(minecraftVersion)
            loaderInfo?.takeIf { it.version.isNotBlank() }?.let { info ->
                add("${info.loader.displayName} - ${info.version}")
            }
        }
        return infoList.joinToString(", ")
    }

    @Keep
    @Parcelize
    data class LoaderInfo(
        val loader: ModLoader,
        val version: String
    ): Parcelable {
        /**
         * 通过加载器名称，获得对应的环境变量键名
         */
        fun getLoaderEnvKey(): String? {
            return when(loader) {
                ModLoader.OPTIFINE -> "INST_OPTIFINE"
                ModLoader.FORGE -> "INST_FORGE"
                ModLoader.NEOFORGE -> "INST_NEOFORGE"

                ModLoader.FABRIC,
                ModLoader.LEGACY_FABRIC,
                ModLoader.BABRIC
                    -> "INST_FABRIC"

                ModLoader.QUILT -> "INST_QUILT"
                ModLoader.LITE_LOADER -> "INST_LITELOADER"
                ModLoader.CLEANROOM -> "INST_CLEANROOM"
                else -> null
            }
        }
    }

    @Keep
    @Parcelize
    data class QuickPlay(
        val hasQuickPlaysSupport: Boolean,
        val isQuickPlaySingleplayer: Boolean,
        val isQuickPlayMultiplayer: Boolean
    ): Parcelable
}