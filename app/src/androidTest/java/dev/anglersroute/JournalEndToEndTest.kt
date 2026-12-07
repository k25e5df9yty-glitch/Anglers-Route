package dev.anglersroute

import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.SystemClock
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.regex.Pattern

@SdkSuppress(minSdkVersion = 35)
class JournalEndToEndTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private val store = JournalStore.get(context)

    @Test
    fun recordTripWithPhoto() {
        openApp()
        click(By.desc("釣行"))
        click(By.textContains("釣行を開始"))
        await(By.text("記録中"))
        val trip = requireNotNull(store.activeTrip())
        val fixture = publishPhoto(trip.startedAt)
        try {
            click(By.textContains("釣果追加"))
            findOnPage(By.text("写真を選ぶ")).click()
            selectLatestPhoto()
            findOnPage(By.text("写真を変更"))
            findOnPage(By.desc("魚種")).text = SAMPLE_SPECIES
            findOnPage(By.text("保存")).click()
            await(By.text("編集する"))
            await(By.text(SAMPLE_SPECIES))
            val item = store.catches().single { it.species == SAMPLE_SPECIES }
            assertEquals(trip.id, item.tripId)
            assertNotNull(item.at)
            assertTrue(context.catchPhoto(item.photo)?.isFile == true)

            click(By.desc("釣行"))
            click(By.textContains("釣行を終了"))
            click(By.text("終了して保存"))
            await(By.text("行動記録を見る"))
            assertNotNull(store.trips().single { it.id == trip.id }.endedAt)
        } finally {
            context.contentResolver.delete(fixture, null, null)
        }
    }

    @Test
    fun verifyTripAfterRelaunch() {
        openApp()
        click(By.textContains("釣果 1件"))
        findOnPage(By.textContains(SAMPLE_SPECIES)).click()
        await(By.text(SAMPLE_SPECIES))
        assertTrue(store.catches().single { it.species == SAMPLE_SPECIES }.let { item ->
            item.tripId == store.trips().single().id && context.catchPhoto(item.photo)?.isFile == true
        })
        click(By.desc("タイムライン"))
        click(By.text(SAMPLE_SPECIES))
        await(By.text("編集する"))
    }

    private fun openApp() {
        context.startActivity(Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        })
        await(By.text("Anglers Route"))
    }

    private fun publishPhoto(startedAt: Long): Uri {
        val nextSecond = ((startedAt / 1000) + 1) * 1000
        SystemClock.sleep((nextSecond - System.currentTimeMillis()).coerceAtLeast(0))
        val now = System.currentTimeMillis()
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
                setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, timestamp)
                setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, "+09:00")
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

    private fun selectLatestPhoto() {
        val thumbnail = await(By.res(Pattern.compile(".*:id/icon_thumbnail")))
        thumbnail.click()
    }

    private fun click(selector: BySelector) = await(selector).click()

    private fun await(selector: BySelector): UiObject2 =
        requireNotNull(device.wait(Until.findObject(selector), TIMEOUT_MS)) { "Missing UI: $selector" }

    private fun findOnPage(selector: BySelector): UiObject2 {
        val screen = device.displayHeight
        val width = device.displayWidth
        repeat(7) {
            device.wait(Until.findObject(selector), 1_500)?.let { return it }
            device.swipe(width / 2, (screen * .55).toInt(), width / 2, (screen * .31).toInt(), 22)
        }
        return await(selector)
    }

    private companion object {
        const val TIMEOUT_MS = 15_000L
        const val SAMPLE_SPECIES = "E2Eサンプル"
    }
}
