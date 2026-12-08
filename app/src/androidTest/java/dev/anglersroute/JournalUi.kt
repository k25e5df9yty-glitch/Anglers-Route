package dev.anglersroute

import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.regex.Pattern

abstract class JournalUi {
    protected val instrumentation = InstrumentationRegistry.getInstrumentation()
    protected val context = instrumentation.targetContext
    protected val device = UiDevice.getInstance(instrumentation)
    protected val store = JournalStore.get(context)

    protected fun openApp() {
        context.startActivity(Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        })
        await(By.text("Anglers Route"))
    }

    protected fun publishPhoto(at: Long?): Uri {
        val now = at ?: System.currentTimeMillis()
        val timestamp = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.JAPAN).apply {
            timeZone = TimeZone.getTimeZone("Asia/Tokyo")
        }.format(Date(now))
        val file = File.createTempFile("e2e-", ".jpg", context.cacheDir)
        try {
            val sample = Bitmap.createBitmap(80, 60, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
            try {
                file.outputStream().use { check(sample.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
            } finally {
                sample.recycle()
            }
            ExifInterface(file).apply {
                if (at != null) {
                    setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, timestamp)
                    setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, "+09:00")
                }
                saveAttributes()
            }
            val resolver = context.contentResolver
            val uri = requireNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "anglers-e2e.jpg")
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.DATE_TAKEN, now)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }))
            try {
                requireNotNull(resolver.openOutputStream(uri)).use { out -> file.inputStream().use { it.copyTo(out) } }
                resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
                return uri
            } catch (error: Exception) {
                resolver.delete(uri, null, null)
                throw error
            }
        } finally {
            file.delete()
        }
    }

    protected fun selectLatestPhoto() {
        val thumbnail = await(By.res(Pattern.compile(".*:id/icon_thumbnail")))
        thumbnail.click()
    }

    protected fun click(selector: BySelector) = await(selector).click()

    protected fun await(selector: BySelector): UiObject2 =
        requireNotNull(device.wait(Until.findObject(selector), TIMEOUT_MS)) { "Missing UI: $selector" }

    protected fun findOnPage(selector: BySelector): UiObject2 {
        val screen = device.displayHeight
        val gutter = (10 * context.resources.displayMetrics.density).toInt()
        repeat(7) {
            device.wait(Until.findObject(selector), 1_500)?.let { return it }
            device.swipe(gutter, (screen * .55).toInt(), gutter, (screen * .31).toInt(), 22)
        }
        return await(selector)
    }

    protected fun tab(title: String) = click(By.desc(title))

    protected fun assertAbsent(selector: BySelector) {
        check(device.wait(Until.gone(selector), TIMEOUT_MS)) { "Unexpected UI: $selector" }
    }

    protected fun seedTrip(start: Long, end: Long, place: String): Trip {
        val trip = store.beginTrip(start)
        store.updateTrip(trip.id, place, "")
        check(store.finishTrip(trip.id, end))
        return trip.copy(endedAt = end, place = place)
    }

    private companion object { const val TIMEOUT_MS = 15_000L }
}
