package za.co.skoolswap.workers

import android.content.Context
import android.net.Uri
import androidx.work.CoroutineWorker
import androidx.work.ListenableWorker
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkerParameters
import za.co.skoolswap.common.constants.AppConstants
import za.co.skoolswap.common.constants.AppConstants.LogTags
import za.co.skoolswap.data.mapper.toDomain
import za.co.skoolswap.domain.repository.EditItemWorkerEntryPoint
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.util.concurrent.TimeUnit

// Private constants - internal to this file only
private const val BACKOFF_DELAY_MINUTES = 30L
private const val WORKER_TAG = "edit_item"

class EditItemWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    private val entryPoint = EntryPointAccessors.fromApplication(
        applicationContext,
        EditItemWorkerEntryPoint::class.java
    )

    private val itemDao = entryPoint.itemDao()
    private val itemImageDao = entryPoint.itemImageDao()
    private val itemRepository = entryPoint.itemRepository()

    override suspend fun doWork(): ListenableWorker.Result {
        val itemId = inputData.getString(KEY_ITEM_ID) ?: run {
            Timber.tag(LogTags.SERVICE).e("❌ No item ID provided")
            return ListenableWorker.Result.failure()
        }

        val imageUriStrings = inputData.getStringArray(KEY_ADD_IMAGE_URIS)
        val removeImageIds = inputData.getLongArray(KEY_REMOVE_IMAGE_IDS)?.toList() ?: emptyList()

        val addImageUris = imageUriStrings?.mapNotNull {
            try { Uri.parse(it) } catch (e: Exception) { null }
        } ?: emptyList()

        Timber.tag(LogTags.SERVICE).d("🚀 EditItemWorker.doWork() START")
        Timber.tag(LogTags.SERVICE).d("   Item ID: $itemId")
        Timber.tag(LogTags.SERVICE).d("   Add images: ${addImageUris.size}")
        Timber.tag(LogTags.SERVICE).d("   Remove image IDs: ${removeImageIds.size}")

        return try {
            Timber.tag(LogTags.SERVICE).d("🔍 Step 1: Fetching local item...")
            val localItem = itemDao.getItemById(itemId)
            if (localItem == null) {
                Timber.tag(LogTags.SERVICE).e("❌ Item not found")
                return ListenableWorker.Result.failure()
            }

            Timber.tag(LogTags.SERVICE).d("✅ Local item found: ${localItem.name}")
            Timber.tag(LogTags.SERVICE).d("   syncStatus: ${localItem.syncStatus}")

            // ── Step 2: Update item fields on server FIRST
            Timber.tag(LogTags.SERVICE).d("🔄 Step 2: Updating item fields on server...")
            val domainItem = localItem.toDomain()

            val updateResult = itemRepository.updateItemSimple(
                itemId = itemId,
                name = domainItem.name,
                description = domainItem.description,
                mainCategoryId = domainItem.mainCategoryId,
                subCategoryId = domainItem.subCategoryId,
                brandId = domainItem.brandId,
                price = domainItem.price,
                quantity = domainItem.quantity,
                itemConditionId = domainItem.itemConditionId,
                provinceId = domainItem.provinceId,
                locationId = domainItem.locationId,
                genderId = domainItem.genderId,
                schoolId = domainItem.schoolId,
                sizeId = domainItem.sizeId,
                colorId = domainItem.colorId,
                tagIds = null,
                status = domainItem.status as String?
            )

            if (updateResult.isFailure) {
                val error = updateResult.exceptionOrNull()?.message ?: "Unknown error"
                Timber.tag(LogTags.SERVICE).e("❌ API update failed: $error")
                updateItemStatus(itemId, AppConstants.SyncStatus.UPDATE_FAILED, error)

                return if (error.contains("network", true) ||
                    error.contains("timeout", true) ||
                    error.contains("502", true))
                    ListenableWorker.Result.retry()
                else ListenableWorker.Result.failure()
            }

            val serverItem = updateResult.getOrNull()!!
            Timber.tag(LogTags.SERVICE).d("✅ Item updated on server: ${serverItem.id}")

            // ── Step 3: Remove deleted images on server
            removeImageIds.forEach { imageId ->
                val r = itemRepository.removeItemImage(serverItem.id, imageId)
                Timber.tag(LogTags.SERVICE).d(
                    if (r.isSuccess) "✅ Removed image $imageId"
                    else "⚠️ Failed to remove image $imageId: ${r.exceptionOrNull()?.message}"
                )
            }

            // ── Step 4: Upload NEW images via multipart (NOT the stub uploadImages)
            var imageUploadOk = true
            var imageUploadError: String? = null

            if (addImageUris.isNotEmpty()) {
                Timber.tag(LogTags.SERVICE).d("📤 Uploading ${addImageUris.size} new images via multipart...")

                val imageResult: kotlin.Result<List<za.co.skoolswap.domain.model.ItemImage>> =
                    try {
                        itemRepository.addItemImages(
                            context = applicationContext,
                            itemId = serverItem.id,
                            imageUris = addImageUris
                        )
                    } catch (e: Exception) {
                        Timber.tag(LogTags.SERVICE).e(e, "❌ Image upload exception")
                        kotlin.Result.failure(e)
                    }

                val uploaded = imageResult.getOrNull()
                imageUploadOk = imageResult.isSuccess && !uploaded.isNullOrEmpty()

                if (imageUploadOk) {
                    uploaded?.forEachIndexed { i, img ->
                        Timber.tag(LogTags.SERVICE).d("   Image[$i]: ${img.url}")
                    }
                } else {
                    imageUploadError = imageResult.exceptionOrNull()?.message
                        ?: "Upload returned no images"
                    Timber.tag(LogTags.SERVICE).e("❌ Image upload failed: $imageUploadError")
                }
            } else {
                Timber.tag(LogTags.SERVICE).d("📤 No new images to upload")
            }

            // ── Step 5: Refresh full item + images from server into Room
            if (imageUploadOk) {
                try {
                    itemRepository.getItemWithRefresh(serverItem.id)
                    Timber.tag(LogTags.SERVICE).d("✅ Refreshed item + image list from server")
                } catch (e: Exception) {
                    Timber.tag(LogTags.SERVICE).w(e, "⚠️ getItemWithRefresh failed (non-fatal)")
                }
            }

            // ── Step 6: Determine final status and update local row
            val noImageChanges = addImageUris.isEmpty() && removeImageIds.isEmpty()
            val finalSyncStatus = if (imageUploadOk || noImageChanges)
                AppConstants.SyncStatus.SYNCED
            else
                AppConstants.SyncStatus.IMAGES_FAILED

            // Re-read from Room: Step 5 saved the fresh server images/cover, and the
            // row read at the start is stale. Copying it back would wipe them (grey images).
            val freshFromRoom = itemDao.getItemById(serverItem.id) ?: localItem

            val updatedEntity = freshFromRoom.copy(
                syncStatus = finalSyncStatus,
                syncError = imageUploadError,
                retryCount = if (finalSyncStatus == AppConstants.SyncStatus.SYNCED)
                    0 else localItem.retryCount + 1,
                lastSyncAttempt = System.currentTimeMillis(),
                updatedAt = serverItem.updatedAt,
                price = serverItem.price,
                quantity = serverItem.quantity,
                status = serverItem.status?.toString() ?: freshFromRoom.status
            )
            itemDao.insertItem(updatedEntity)

            Timber.tag(LogTags.SERVICE).d("✅ Local item updated, syncStatus=$finalSyncStatus")

            if (finalSyncStatus == AppConstants.SyncStatus.IMAGES_FAILED) {
                ListenableWorker.Result.retry()
            } else {
                ListenableWorker.Result.success()
            }

        } catch (e: Exception) {
            Timber.tag(LogTags.SERVICE).e(e, "❌ Worker failed with exception")
            updateItemStatus(itemId, AppConstants.SyncStatus.UPDATE_FAILED, e.message)

            when {
                e.message?.contains("network", ignoreCase = true) == true ||
                        e.message?.contains("timeout", ignoreCase = true) == true ||
                        e.message?.contains("502", ignoreCase = true) == true -> {
                    Timber.tag(LogTags.SERVICE).d("🔁 Retryable error, will retry")
                    ListenableWorker.Result.retry()
                }
                else -> {
                    Timber.tag(LogTags.SERVICE).d("❌ Non-retryable error")
                    ListenableWorker.Result.failure()
                }
            }
        }
    }

    private suspend fun updateItemStatus(itemId: String, status: String, error: String? = null) {
        withContext(Dispatchers.IO) {
            try {
                val item = itemDao.getItemById(itemId)
                if (item != null) {
                    val updated = item.copy(
                        syncStatus = status,
                        syncError = error,
                        lastSyncAttempt = System.currentTimeMillis(),
                        retryCount = item.retryCount + 1
                    )
                    itemDao.insertItem(updated)
                    Timber.tag(LogTags.SERVICE).d("📝 Updated item status: $status (retry: ${updated.retryCount})")
                }
            } catch (e: Exception) {
                Timber.tag(LogTags.SERVICE).e(e, "Failed to update status")
            }
        }
    }

    companion object {
        const val KEY_ITEM_ID = "item_id"
        const val KEY_ADD_IMAGE_URIS = "add_image_uris"
        const val KEY_REMOVE_IMAGE_IDS = "remove_image_ids"

        fun createOneTimeRequest(
            itemId: String,
            addImageUris: List<Uri> = emptyList(),
            removeImageIds: List<Long> = emptyList()
        ): OneTimeWorkRequest {
            Timber.tag(LogTags.SERVICE).d("📦 Creating EditItemWorker for: $itemId")
            Timber.tag(LogTags.SERVICE).d("   Add images: ${addImageUris.size}")
            Timber.tag(LogTags.SERVICE).d("   Remove image IDs: ${removeImageIds.size}")

            val inputData = androidx.work.Data.Builder()
                .putString(KEY_ITEM_ID, itemId)
                .putStringArray(
                    KEY_ADD_IMAGE_URIS,
                    addImageUris.map { it.toString() }.toTypedArray()
                )
                .putLongArray(
                    KEY_REMOVE_IMAGE_IDS,
                    removeImageIds.toLongArray()
                )
                .build()

            return OneTimeWorkRequest.Builder(EditItemWorker::class.java)
                .setInputData(inputData)
                .setConstraints(
                    androidx.work.Constraints.Builder()
                        .setRequiredNetworkType(androidx.work.NetworkType.CONNECTED)
                        .build()
                )
                .setBackoffCriteria(
                    androidx.work.BackoffPolicy.EXPONENTIAL,
                    BACKOFF_DELAY_MINUTES,
                    TimeUnit.MINUTES
                )
                .addTag(WORKER_TAG)
                .build()
        }
    }
}