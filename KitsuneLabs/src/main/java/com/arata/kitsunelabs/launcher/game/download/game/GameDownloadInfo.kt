package com.arata.kitsunelabs.launcher.game.download.game

import com.arata.kitsunelabs.launcher.game.addons.modloader.cleanroom.CleanroomVersion
import com.arata.kitsunelabs.launcher.game.addons.modloader.fabriclike.fabric.FabricVersion
import com.arata.kitsunelabs.launcher.game.addons.modloader.fabriclike.legacyfabric.LegacyFabricVersion
import com.arata.kitsunelabs.launcher.game.addons.modloader.fabriclike.quilt.QuiltVersion
import com.arata.kitsunelabs.launcher.game.addons.modloader.forgelike.forge.ForgeVersion
import com.arata.kitsunelabs.launcher.game.addons.modloader.forgelike.neoforge.NeoForgeVersion
import com.arata.kitsunelabs.launcher.game.addons.modloader.modlike.ModVersion
import com.arata.kitsunelabs.launcher.game.addons.modloader.optifine.OptiFineVersion

data class GameDownloadInfo(
    /** Minecraft 版本 */
    val gameVersion: String,
    /** 自定义版本名称 */
    val customVersionName: String,
    /** 是否进行覆盖安装 */
    val overwrite: Boolean = false,
    val optifine: OptiFineVersion? = null,
    val forge: ForgeVersion? = null,
    val neoforge: NeoForgeVersion? = null,
    val fabric: FabricVersion? = null,
    val fabricAPI: ModVersion? = null,
    val legacyFabric: LegacyFabricVersion? = null,
    val legacyFabricAPI: ModVersion? = null,
    val quilt: QuiltVersion? = null,
    val quiltAPI: ModVersion? = null,
    val cleanroom: CleanroomVersion? = null,
)
