package za.co.skoolswap.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream

object ImageMultipartHelper {

    private const val TAG = "ImageMultipartHelper"
    private const val MAX_SIDE_PX = 1600
    private const val JPEG_QUALITY = 85

    fun createImagePart(
        context: Context,
        uri: Uri,
        partName: String = "images[]"
    ): MultipartBody.Part? {
        return try {
            val file = compressToJpeg(context, uri) ?: return null
            val body = file.asRequestBody("image/jpeg".toMediaType())
            MultipartBody.Part.createFormData(partName, file.name, body)
        } catch (e: Exception) {
            Timber.tag(TAG).e(e, "createImagePart failed for $uri")
            null
        }
    }

    fun createImageParts(context: Context, uris: List<Uri>): List<MultipartBody.Part> {
        return uris.mapNotNull { uri -> createImagePart(context, uri) }
    }

    private fun compressToJpeg(context: Context, uri: Uri): File? {
        return try {
            // Pass 1: read only the image size.
            // NOTE: with inJustDecodeBounds = true, decodeStream() ALWAYS returns null,
            // so its result must not be used. Only the `bounds` object is checked.
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            val boundsStream = context.contentResolver.openInputStream(uri)
            if (boundsStream == null) {
                Timber.tag(TAG).e("openInputStream returned null for $uri")
                return null
            }
            boundsStream.use { input ->
                BitmapFactory.decodeStream(input, null, bounds)
            }

            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                Timber.tag(TAG).e("Could not read image size for $uri (${bounds.outWidth}x${bounds.outHeight})")
                return null
            }

            var sample = 1
            while (bounds.outWidth / sample > MAX_SIDE_PX * 2 ||
                bounds.outHeight / sample > MAX_SIDE_PX * 2) {
                sample *= 2
            }

            // Pass 2: decode the (possibly down-sampled) bitmap.
            val decodeStream = context.contentResolver.openInputStream(uri)
            if (decodeStream == null) {
                Timber.tag(TAG).e("openInputStream returned null (decode) for $uri")
                return null
            }
            val bitmap = decodeStream.use { input ->
                BitmapFactory.decodeStream(
                    input, null,
                    BitmapFactory.Options().apply { inSampleSize = sample }
                )
            }
            if (bitmap == null) {
                Timber.tag(TAG).e("decodeStream returned null for $uri")
                return null
            }

            val rotated = rotateByExif(context, uri, bitmap)

            val file = File.createTempFile("item_image_", ".jpg", context.cacheDir)
            FileOutputStream(file).use { out ->
                rotated.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            }
            if (rotated !== bitmap) rotated.recycle()
            bitmap.recycle()

            Timber.tag(TAG).d("Prepared ${file.name} (${file.length()} bytes) from $uri")
            file
        } catch (e: Exception) {
            Timber.tag(TAG).e(e, "compressToJpeg failed for $uri")
            null
        }
    }

    private fun rotateByExif(context: Context, uri: Uri, bitmap: Bitmap): Bitmap {
        return try {
            val exif = context.contentResolver.openInputStream(uri)?.use {
                ExifInterface(it)
            } ?: return bitmap

            val matrix = Matrix()
            when (exif.getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )) {
                ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
                else -> return bitmap
            }
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        } catch (e: Exception) {
            bitmap
        }
    }
}