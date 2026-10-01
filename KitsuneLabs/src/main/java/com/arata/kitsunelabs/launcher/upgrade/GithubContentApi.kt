package com.arata.kitsunelabs.launcher.upgrade

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class GithubContentApi(
    @SerialName("_links")
    val links: Links,
    @SerialName("content")
    val content: String,
    @SerialName("download_url")
    val downloadUrl: String,
    @SerialName("encoding")
    val encoding: String,
    @SerialName("git_url")
    val gitUrl: String,
    @SerialName("html_url")
    val htmlUrl: String,
    @SerialName("name")
    val name: String,
    @SerialName("path")
    val path: String,
    @SerialName("sha")
    val sha: String,
    @SerialName("size")
    val size: Int,
    @SerialName("type")
    val type: String,
    @SerialName("url")
    val url: String
) {
    @Serializable
    data class Links(
        @SerialName("git")
        val git: String,
        @SerialName("html")
        val html: String,
        @SerialName("self")
        val self: String
    )
}