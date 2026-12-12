package za.co.skoolswap.utils

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import timber.log.Timber
import java.io.File
import java.util.UUID

/**
 * Keeps photos the user picked in app-private storage until they are uploaded.
 *
 * Gallery URIs (content://...) only stay readable while the picker's grant lasts,
 * so a delayed or retried upload can no longer open them. A copy in filesDir
 * stays readable for as long as the app is installed.
 */
object PendingImageStore {

    private const val TAG = "PendingImageStore"
    private const val DIR_NAME = "pending_uploads"

    private fun dir(context: Context): File =
        File(context.filesDir, DIR_NAME).apply { mkdirs() }

    /** Copy a picked image (gallery or any readable Uri) into private storage. Null if it cannot be read. */
    fun copyToPrivate(context: Context, source: Uri): Uri? {
        val dest = File(dir(context), "${UUID.randomUUID()}.jpg")
        return try {
            val input = context.contentResolver.openInputStream(source)
            if (input == null) {
                Timber.tag(TAG).e("openInputStream returned null for $source")
                return null
            }
            input.use { ins -> dest.outputStream().use { out -> ins.copyTo(out) } }
            if (dest.length() == 0L) {
                dest.delete()
                Timber.tag(TAG).e("Copied file is empty for $source")
                null
            } else {
                Timber.tag(TAG).d("Copied $source -> ${dest.name} (${dest.length()} bytes)")
                Uri.fromFile(dest)
            }
        } catch (e: Exception) {
            dest.delete()
            Timber.tag(TAG).e(e, "Failed to copy $source")
            null
        }
    }

    /** Save a camera bitmap straight into private storage. */
    fun saveBitmap(context: Context, bitmap: Bitmap, quality: Int = 90): Uri? {
        val dest = File(dir(context), "${UUID.randomUUID()}.jpg")
        return try {
            dest.outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out) }
            if (dest.length() == 0L) {
                dest.delete()
                null
            } else {
                Uri.fromFile(dest)
            }
        } catch (e: Exception) {
            dest.delete()
            Timber.tag(TAG).e(e, "Failed to save bitmap")
            null
        }
    }

    /** Delete stored copies once the upload has succeeded. Only touches files in our own folder. */
    fun delete(context: Context, uris: List<Uri>) {
        val base = dir(context).canonicalPath
        uris.forEach { uri ->
            if (uri.scheme == "file") {
                val path = uri.path ?: return@forEach
                val file = File(path)
                if (file.canonicalPath.startsWith(base)) file.delete()
            }
        }
    }
}