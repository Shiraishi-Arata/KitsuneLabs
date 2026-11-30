package com.arata.kitsunelabs.launcher.game.download.addon.platform.modrinth

import com.arata.kitsunelabs.launcher.game.download.addon.platform.AbstractPlatformSearcher
import com.arata.kitsunelabs.launcher.game.download.addon.platform.Platform
import com.arata.kitsunelabs.launcher.game.download.addon.platform.PlatformClasses
import com.arata.kitsunelabs.launcher.game.download.addon.platform.PlatformSearchFilter
import com.arata.kitsunelabs.launcher.game.download.addon.platform.modrinth.models.ModrinthSingleProject
import com.arata.kitsunelabs.launcher.game.download.addon.platform.modrinth.models.ModrinthVersion
import com.arata.kitsunelabs.launcher.utils.network.httpGetJson
import com.arata.kitsunelabs.launcher.utils.network.httpPostJson
import io.ktor.client.plugins.ClientRequestException
import io.ktor.http.Parameters
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import java.io.File

class ModrinthSearcher(
    val api: String = MODRINTH_API,
    source: String = "Official Modrinth"
): AbstractPlatformSearcher(
    platform = Platform.MODRINTH,
    source = source
) {
    override suspend fun searchAddons(
        query: String,
        searchFilter: PlatformSearchFilter,
        platformClasses: PlatformClasses
    ): ModrinthSearchResult {
        return httpGetJson(
            url = "$api/search",
            parameters = searchFilter.toModrinthRequest(
                query = query,
                platformClasses = platformClasses
            ).toParameters()
        )
    }

    override suspend fun getProject(projectID: String): ModrinthSingleProject {
        val project = httpGetJson<ModrinthSingleProject>(
            url = "$api/project/$projectID"
        )
        // 默认不做处理，不可访问的话，Modrinth 那边自己就会返回 404
//        if (!project.isPublic()) throw NotFoundException("The project {$projectID} is not in a publicly available state.")
        return project
    }

    /**
     * 获取 Modrinth 项目的版本列表
     * @param loaders 按加载器过滤，例如 `fabric`
     * @param gameVersions 按游戏版本过滤，例如 `1.20.1`
     * @param featured 是否仅获取推荐版本
     * @param includeChangelog 是否需要每个版本的更新日志，默认关闭以减少响应体
     */
    suspend fun getProjectVersions(
        projectID: String,
        loaders: List<String>? = null,
        gameVersions: List<String>? = null,
        featured: Boolean? = null,
        includeChangelog: Boolean = false
    ): List<ModrinthVersion> {
        return httpGetJson(
            url = "$api/project/$projectID/version",
            parameters = modrinthVersionsParameters(
                loaders = loaders,
                gameVersions = gameVersions,
                featured = featured,
                includeChangelog = includeChangelog
            )
        )
    }

    override suspend fun getVersions(
        projectID: String,
        pageCallback: (chunk: Int, page: Int) -> Unit
    ): List<ModrinthVersion> {
        return getProjectVersions(projectID = projectID)
    }

    /**
     * 获取 Modrinth 指定Id的单个版本
     */
    suspend fun getVersion(versionID: String): ModrinthVersion {
        return httpGetJson(
            url = "$api/version/$versionID"
        )
    }

    override suspend fun getVersionByLocalFile(
        file: File,
        sha1: String
    ): ModrinthVersion? {
        return try {
            httpGetJson(
                url = "$api/version_file/$sha1",
                parameters = Parameters.build {
                    append("algorithm", "sha1")
                }
            )
        } catch (_: ClientRequestException) {
            null
        }
    }

    /**
     * 通过多个本地文件的 SHA-1 值批量获取对应的版本信息
     * @return 键为 SHA-1 值，值为匹配到的版本，未命中的指纹不在结果中
     */
    suspend fun getVersionFiles(
        sha1List: List<String>
    ): Map<String, ModrinthVersion> {
        if (sha1List.isEmpty()) return emptyMap()
        return httpPostJson(
            url = "$api/version_files",
            body = ModrinthVersionFilesRequest(hashes = sha1List)
        )
    }
}

/**
 * 构造项目版本列表的查询参数，列表值按官方要求编码为 JSON 数组
 */
internal fun modrinthVersionsParameters(
    loaders: List<String>? = null,
    gameVersions: List<String>? = null,
    featured: Boolean? = null,
    includeChangelog: Boolean = false
): Parameters = Parameters.build {
    loaders?.takeIf { it.isNotEmpty() }?.let { values ->
        append("loaders", JsonArray(values.map(::JsonPrimitive)).toString())
    }
    gameVersions?.takeIf { it.isNotEmpty() }?.let { values ->
        append("game_versions", JsonArray(values.map(::JsonPrimitive)).toString())
    }
    featured?.let { append("featured", it.toString()) }
    append("include_changelog", includeChangelog.toString())
}

/**
 * 批量获取版本信息的请求体
 */
@Serializable
private data class ModrinthVersionFilesRequest(
    @SerialName("hashes")
    val hashes: List<String>,
    @SerialName("algorithm")
    val algorithm: String = "sha1"
)