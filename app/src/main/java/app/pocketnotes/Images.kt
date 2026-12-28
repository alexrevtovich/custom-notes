package app.pocketnotes

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.io.IOException
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

const val MAX_IMAGE_BYTES = 50L * 1024 * 1024

fun imageFile(context: Context, name: String) = File(File(context.filesDir, "images"), name)

/** Copies the original bytes into private storage. Leaves no file behind on failure or cancel. */
suspend fun importImage(context: Context, uri: Uri, name: String, limit: Long = MAX_IMAGE_BYTES) =
    withContext(Dispatchers.IO) {
        // Other schemes could point at this app's own private files.
        require(uri.scheme == "content") { "Not a content URI" }
        val target = imageFile(context, name)
        target.parentFile?.mkdirs()
        try {
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Unreadable")
            input.use {
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > limit) throw IOException("Too large")
                        output.write(buffer, 0, count)
                    }
                    output.fd.sync()
                }
            }
            if (!isImage(target)) throw IOException("Not an image")
        } catch (e: Throwable) {
            target.delete()
            throw e
        }
    }

private fun isImage(file: File): Boolean {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    file.inputStream().use { BitmapFactory.decodeStream(it, null, options) }
    if (options.outWidth <= 0 || options.outHeight <= 0) return false
    var sample = 1
    while (maxOf(options.outWidth, options.outHeight) / sample > 1024) sample *= 2
    options.inJustDecodeBounds = false
    options.inSampleSize = sample
    val bitmap = file.inputStream().use { BitmapFactory.decodeStream(it, null, options) }
    bitmap?.recycle()
    return bitmap != null
}
