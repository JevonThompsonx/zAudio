package com.jsquared.zaudio.ui.screens.item

import com.jsquared.zaudio.AppContainer
import com.jsquared.zaudio.data.api.AbsLibraryItem
import com.jsquared.zaudio.data.download.DownloadEntry
import kotlinx.coroutines.flow.StateFlow

/**
 * The one place the item screens call the download manager. If its API changes, change it here.
 */
internal object ItemDownloads {
    fun entries(container: AppContainer): StateFlow<Map<String, DownloadEntry>> = container.downloadManager.downloads

    fun enqueue(container: AppContainer, item: AbsLibraryItem, episodeId: String?) {
        container.enqueueItemDownload(item, episodeId)
    }

    fun cancel(container: AppContainer, downloadId: String) {
        container.downloadManager.cancelDownload(downloadId)
    }

    fun remove(container: AppContainer, downloadId: String) {
        container.downloadManager.deleteDownload(downloadId)
    }

    fun coverPath(container: AppContainer, itemId: String): String? =
        container.downloadManager.getLocalCoverPath(itemId)
}
