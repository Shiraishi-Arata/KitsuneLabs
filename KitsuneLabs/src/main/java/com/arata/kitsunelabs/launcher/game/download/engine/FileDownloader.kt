package com.arata.kitsunelabs.launcher.game.download.engine

/**
 * 单文件下载作业：把 [DownloadRequest] 交给 [Fetcher] 按候选源顺序下载，
 * 期间把落盘字节计入 [stats]。
 */
class FileDownloader(
    private val request: DownloadRequest,
    private val stats: DownloadStats
) {
    suspend fun download() {
        Fetcher.downloadFile(
            urls = request.urls,
            targetFile = request.targetFile,
            sha1 = request.sha1,
            onBytes = stats::addBytes
        )
    }
}
