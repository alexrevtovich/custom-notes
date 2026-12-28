package app.pocketnotes

import android.graphics.Bitmap
import android.net.Uri
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

val app: PocketApp get() = RuntimeEnvironment.getApplication() as PocketApp

fun png(): ByteArray = ByteArrayOutputStream().also {
    Bitmap.createBitmap(20, 40, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
}.toByteArray()

/** Synthetic Gallery item. */
fun gallery(bytes: ByteArray, name: String = "1"): Uri {
    val uri = Uri.parse("content://synthetic.gallery/$name")
    shadowOf(app.contentResolver).registerInputStreamSupplier(uri) { ByteArrayInputStream(bytes) }
    return uri
}

fun storedImages() = imageFile(app, "x").parentFile?.list().orEmpty().toList()
