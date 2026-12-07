package dev.anglersroute

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import java.io.File
import java.io.IOException
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class ImportedPhoto(val file: File, val at: Long?, val coordinate: Coordinate?)

private val japanTime: TimeZone = TimeZone.getTimeZone("Asia/Tokyo")
private val photoName = Regex("[a-zA-Z0-9_-]+\\.image")

internal fun Context.catchPhoto(path: String): File? {
    val file = File(path)
    val directory = File(filesDir, "catches")
    return file.takeIf { it.parentFile == directory && photoName.matches(it.name) }
}

private fun Context.catchPhotoCache(): File = File(cacheDir, "catch-photos")

internal fun Context.cachedCatchPhoto(name: String): File? =
    if (photoName.matches(name)) File(catchPhotoCache(), name).takeIf(File::isFile) else null

internal fun readPhoto(context: Context, uri: Uri): ImportedPhoto {
    val target = File.createTempFile("catch-", ".image", context.catchPhotoCache().apply { mkdirs() })
    try {
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Photo unavailable")
        input.use { from -> target.outputStream().use { to -> from.copyTo(to) } }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(target.path, bounds)
        if (bounds.outWidth < 1 || bounds.outHeight < 1) throw IOException("Invalid photo")
        val exif = openExif(target)
        val at = exif?.getAttribute("DateTimeOriginal")?.let { timestamp ->
            parseExifTimestamp(timestamp, exif.getAttribute("OffsetTimeOriginal"))
        }
        return ImportedPhoto(target, at, exifCoordinate(exif))
    } catch (error: Exception) {
        target.delete()
        throw error
    }
}

internal fun photoCoordinate(file: File): Coordinate? = try {
    exifCoordinate(openExif(file))
} catch (_: RuntimeException) {
    null
}

private fun exifCoordinate(exif: ExifInterface?): Coordinate? {
    val location = exif?.latLong ?: return null
    return Coordinate(location[0], location[1]).takeIf {
        it.latitude in -90.0..90.0 && it.longitude in -180.0..180.0
    }
}

internal fun keepPhoto(context: Context, imported: ImportedPhoto): String {
    val directory = File(context.filesDir, "catches").apply { mkdirs() }
    val target = File.createTempFile("catch-", ".image", directory)
    try {
        imported.file.copyTo(target, overwrite = true)
        return target.absolutePath
    } catch (error: IOException) {
        target.delete()
        throw error
    }
}

private fun openExif(file: File): ExifInterface? = try {
    ExifInterface(file.path)
} catch (_: IOException) {
    null
} catch (_: RuntimeException) {
    null
}

internal fun parseExifTimestamp(exifDate: String, offset: String?): Long? {
    if (!Regex("[0-9]{4}:[0-9]{2}:[0-9]{2} [0-9]{2}:[0-9]{2}:[0-9]{2}").matches(exifDate)) return null
    return when {
        offset.isNullOrBlank() -> parseStrict("yyyy:MM:dd HH:mm:ss", exifDate)
        Regex("[+-][0-9]{2}:[0-9]{2}").matches(offset) ->
            parseStrict("yyyy:MM:dd HH:mm:ssZ", exifDate + offset.replace(":", ""))
        else -> null
    }
}

private fun parseStrict(pattern: String, text: String): Long? {
    val parser = SimpleDateFormat(pattern, Locale.JAPAN).apply {
        timeZone = japanTime
        isLenient = false
    }
    val position = ParsePosition(0)
    val parsed = parser.parse(text, position)
    return parsed?.time?.takeIf { position.index == text.length }
}

private fun decodePhoto(file: File, maxDimension: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxDimension) sample *= 2
    val bitmap = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
        ?: return null
    val orientation = openExif(file)?.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    val transform = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> transform.setRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> transform.setRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> transform.setRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> transform.setScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> transform.setScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> { transform.setRotate(90f); transform.postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_TRANSVERSE -> { transform.setRotate(270f); transform.postScale(-1f, 1f) }
    }
    return if (transform.isIdentity) bitmap else Bitmap.createBitmap(
        bitmap, 0, 0, bitmap.width, bitmap.height, transform, true,
    ).also { if (it !== bitmap) bitmap.recycle() }
}

@Composable
internal fun CatchPhoto(
    name: String,
    label: String,
    modifier: Modifier = Modifier,
    maxDimension: Int = 1200,
) {
    PhotoFromFile(LocalContext.current.catchPhoto(name), label, modifier, maxDimension)
}

@Composable
internal fun PhotoFromFile(file: File?, label: String, modifier: Modifier = Modifier, maxDimension: Int = 1200) {
    val bitmap by loadState<Bitmap?>(null, file, maxDimension) {
        file?.let { withContext(Dispatchers.IO) { decodePhoto(it, maxDimension) } }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        bitmap?.let {
            Image(it.asImageBitmap(), label, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}
