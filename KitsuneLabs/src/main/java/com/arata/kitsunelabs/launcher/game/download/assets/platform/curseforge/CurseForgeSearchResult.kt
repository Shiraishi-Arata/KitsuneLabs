package com.arata.kitsunelabs.launcher.game.download.assets.platform.curseforge

import com.arata.kitsunelabs.launcher.game.download.assets.platform.PlatformClasses
import com.arata.kitsunelabs.launcher.game.download.assets.platform.PlatformSearchResult
import com.arata.kitsunelabs.launcher.game.download.assets.platform.curseforge.models.CurseForgeData
import com.arata.kitsunelabs.launcher.game.download.assets.platform.curseforge.models.CurseForgePagination
import com.arata.kitsunelabs.launcher.game.download.assets.platform.curseforge.models.isApproved
import com.arata.kitsunelabs.launcher.game.download.assets.platform.searchRankWithChineseBias
import com.arata.kitsunelabs.launcher.game.download.assets.utils.getTranslations
import com.arata.kitsunelabs.launcher.ui.screens.content.download.assets.elements.AssetsPage
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class CurseForgeSearchResult(
    /**
     * 响应数据
     */
    @SerialName("data")
    private val data: Array<CurseForgeData>,

    /**
     * 响应分页信息
     */
    @SerialName("pagination")
    private val pagination: CurseForgePagination
): PlatformSearchResult {
    override fun getAssetsPage(classes: PlatformClasses): AssetsPage {
        val mcmodData = data.mapNotNull { data0 ->
            if (!data0.isApproved()) return@mapNotNull null
            data0 to classes.getTranslations().getModBySlugId(data0.slug)
        }
        val pageSize = pagination.pageSize
        val isLastPage = pagination.resultCount < pageSize ||
                (pagination.index + pagination.resultCount) >= pagination.totalCount

        return AssetsPage(
            pageNumber = pagination.index / pageSize + 1,
            pageIndex = pagination.index,
            totalPage = ((pagination.totalCount + pageSize - 1) / pageSize).toInt(),
            isLastPage = isLastPage,
            data = mcmodData
        )
    }

    override fun processChineseSearchResults(
        searchFilter: String,
        classes: PlatformClasses
    ): PlatformSearchResult {
        val newData = data.filter { it.isApproved() }
            .searchRankWithChineseBias(searchFilter, classes) { it.slug }
            .toTypedArray()
        return CurseForgeSearchResult(newData, pagination)
    }
}