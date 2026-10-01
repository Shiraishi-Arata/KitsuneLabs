package com.arata.kitsunelabs.launcher.game.version.export.platform

import android.content.Context
import com.arata.kitsunelabs.launcher.BuildKeys
import com.arata.kitsunelabs.launcher.R
import com.arata.kitsunelabs.launcher.coroutine.TitledTask
import com.arata.kitsunelabs.launcher.coroutine.addTask
import com.arata.kitsunelabs.launcher.game.addons.modloader.ModLoader
import com.arata.kitsunelabs.launcher.game.download.modpack.platform.multimc.MultiMCConfiguration
import com.arata.kitsunelabs.launcher.game.download.modpack.platform.multimc.MultiMCManifest
import com.arata.kitsunelabs.launcher.game.download.modpack.platform.multimc.UID_FABRIC
import com.arata.kitsunelabs.launcher.game.download.modpack.platform.multimc.UID_FORGE
import com.arata.kitsunelabs.launcher.game.download.modpack.platform.multimc.UID_LITELOADER
import com.arata.kitsunelabs.launcher.game.download.modpack.platform.multimc.UID_MINECRAFT
import com.arata.kitsunelabs.launcher.game.download.modpack.platform.multimc.UID_NEOFORGE
import com.arata.kitsunelabs.launcher.game.download.modpack.platform.multimc.UID_QUILT
import com.arata.kitsunelabs.launcher.game.version.export.AbstractExporter
import com.arata.kitsunelabs.launcher.game.version.export.ExportInfo
import com.arata.kitsunelabs.launcher.game.version.export.PackType
import com.arata.kitsunelabs.launcher.game.version.installed.Version
import com.arata.kitsunelabs.launcher.ui.androidText
import com.arata.kitsunelabs.launcher.utils.GSON
import java.io.File
import java.io.StringWriter

/**
 * MultiMC 整合包导出器
 */
class MultiMCPackExporter: AbstractExporter(
    type = PackType.MultiMC
) {
    override fun MutableList<TitledTask>.buildTasks(
        context: Context,
        version: Version,
        info: ExportInfo,
        tempPath: File
    ) {
        addTask(
            title = androidText(R.string.versions_export_task_pack_manifest),
            icon = R.drawable.ic_build_filled
        ) {
            val gameName = info.gamePath.name
            val blackList = listOf(
                File(info.gamePath, "$gameName.json"),
                File(info.gamePath, "$gameName.jar")
            )

            val minecraftDir = File(tempPath, ".minecraft")
            info.selectedFiles.forEach { file ->
                if (file !in blackList) {
                    val targetFile = generateTargetRoot(
                        file = file,
                        rootPath = info.gamePath.absolutePath,
                        targetPath = minecraftDir.absolutePath
                    )
                    file.copyTo(targetFile)
                }
            }

            val components = buildList {
                //Minecraft 原版组件
                add(
                    MultiMCManifest.Component(
                        cachedName = null,
                        cachedRequires = null,
                        cachedVersion = null,
                        isImportant = true,
                        isDependencyOnly = false,
                        uid = UID_MINECRAFT,
                        version = info.mcVersion
                    )
                )

                info.loader?.let { loader ->
                    when (loader.loader) {
                        ModLoader.FORGE -> UID_FORGE
                        ModLoader.NEOFORGE -> UID_NEOFORGE
                        ModLoader.FABRIC -> UID_FABRIC
                        ModLoader.QUILT -> UID_QUILT
                        ModLoader.LITE_LOADER -> UID_LITELOADER
                        else -> null
                    }?.let { uid ->
                        uid to loader.version
                    }
                }?.let { (componentUid, version) ->
                    add(
                        MultiMCManifest.Component(
                            cachedName = null,
                            cachedRequires = null,
                            cachedVersion = null,
                            isImportant = false,
                            isDependencyOnly = false,
                            uid = componentUid,
                            version = version
                        )
                    )
                }
            }

            //生成 mmc-pack.json
            val manifest = MultiMCManifest(
                formatVersion = 1,
                components = components
            )
            val manifestFile = File(tempPath, "mmc-pack.json")
            val manifestJson = GSON.toJson(manifest)
            manifestFile.writeText(manifestJson)

            //生成实例配置文件
            val configuration = MultiMCConfiguration(
                instanceType = "OneSix",
                name = "${info.name}-${info.version}",
                gameVersion = null,
                permGen = null,
                wrapperCommand = "",
                preLaunchCommand = "",
                postExitCommand = null,
                notes = info.summary,
                javaPath = null,
                jvmArgs = version.getJvmArgs(),
                isFullscreen = false,
                width = null,
                height = null,
                maxMemory = info.maxMemory.takeIf { it > 0 } ?: version.getRamAllocation(context),
                minMemory = info.minMemory.takeIf { it > 0 } ?: version.getRamAllocation(context),
                joinServerOnLaunch = null,
                isShowConsole = false,
                isShowConsoleOnError = true,
                isAutoCloseConsole = false,
                isOverrideMemory = true,
                isOverrideJavaLocation = false,
                isOverrideJavaArgs = true,
                isOverrideConsole = true,
                isOverrideCommands = true,
                isOverrideWindow = true,
                iconKey = null
            ).toProperties()

            val cfgText = StringWriter().use { sw ->
                configuration.store(sw, "Auto generated by ${BuildKeys.LAUNCHER_NAME}")
                sw.toString()
            }
            val cfgFile = File(tempPath, "instance.cfg")
            cfgFile.writeText(cfgText)

            File(tempPath, ".packignore").createNewFile()
        }
    }

    override val fileSuffix: String = "zip"
}