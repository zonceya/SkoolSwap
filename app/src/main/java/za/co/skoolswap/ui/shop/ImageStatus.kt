package za.co.skoolswap.ui.shop

import za.co.skoolswap.common.constants.AppConstants.SyncStatus
import za.co.skoolswap.domain.model.Item

fun imageStatusMessage(item: Item): String? = when {
    item.syncStatus == SyncStatus.UPLOADING ||
            item.syncStatus == SyncStatus.UPDATING ||
            item.syncStatus == SyncStatus.IMAGES_FAILED ->
        "Image not uploaded"
    item.images.none { it.url.startsWith("http", ignoreCase = true) } ->
        "Image not uploaded"
    else -> null
}

fun hasUsableImage(item: Item): Boolean =
    item.images.any { it.url.startsWith("http", ignoreCase = true) } ||
            item.coverImage?.startsWith("http", ignoreCase = true) == true