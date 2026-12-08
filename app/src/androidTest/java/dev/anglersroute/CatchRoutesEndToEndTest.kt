package dev.anglersroute

import androidx.test.filters.SdkSuppress
import androidx.test.uiautomator.By
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.regex.Pattern

@SdkSuppress(minSdkVersion = 35)
class CatchRoutesEndToEndTest : JournalUi() {
    @Test
    fun pickerCancelKeepsUnsavedEditor() {
        val fixture = publishPhoto(null)
        try {
            openApp()
            click(By.textContains("釣果追加"))
            click(By.text("写真を選ぶ"))
            val thumbnail = By.res(Pattern.compile(".*:id/icon_thumbnail"))
            await(thumbnail)
            device.pressBack()
            await(By.text("写真を選ぶ"))
            assertAbsent(thumbnail)
            assertAbsent(By.desc("選択した写真"))
            assertTrue(store.catches().isEmpty())
        } finally {
            context.contentResolver.delete(fixture, null, null)
        }
    }

    @Test
    fun photoWithoutExifCanBeAttachedAndEdited() {
        val now = System.currentTimeMillis()
        val trip = seedTrip(now - 180_000, now - 60_000, "手動紐づけ先")
        val fixture = publishPhoto(null)
        try {
            openApp()
            choosePhoto()
            findOnPage(By.text("撮影日時不明"))
            findOnPage(By.desc("魚種")).text = "未整理サンプル"
            findOnPage(By.text("保存")).click()
            await(By.desc("釣果の操作メニュー"))
            val unassigned = store.catches().single()
            assertNull(unassigned.at)
            assertNull(unassigned.tripId)
            assertTrue(context.catchPhoto(unassigned.photo)?.isFile == true)

            tab("タイムライン")
            findOnPage(By.text("未整理"))
            findOnPage(By.text("未整理サンプル")).click()
            findOnPage(By.desc("釣果の操作メニュー")).click()
            click(By.text("編集"))
            findOnPage(By.text("追加先を変更")).click()
            findOnPage(By.textContains(trip.place)).click()
            findOnPage(By.desc("魚種")).text = "手動登録サンプル"
            findOnPage(By.desc("全長（cm）")).text = "54.5"
            findOnPage(By.desc("重さ（g）")).text = "1200"
            findOnPage(By.desc("水温（℃・任意）")).text = "14.5"
            findOnPage(By.text("保存")).click()
            await(By.desc("釣果の操作メニュー"))
            await(By.text("手動登録サンプル"))
            findOnPage(By.text("54.5 cm"))
            findOnPage(By.text("1200 g"))
            findOnPage(By.text("14.5 ℃"))
            findOnPage(By.text("手入力"))

            val edited = store.catches().single()
            assertEquals(unassigned.id, edited.id)
            assertEquals(unassigned.photo, edited.photo)
            assertEquals(trip.id, edited.tripId)
            assertNull(edited.at)
            assertEquals(54.5, requireNotNull(edited.lengthCm), 0.0)
            assertEquals(1200.0, requireNotNull(edited.weightG), 0.0)
            assertEquals(14.5, requireNotNull(edited.waterTemperatureC), 0.0)
        } finally {
            context.contentResolver.delete(fixture, null, null)
        }
    }

    @Test
    fun rejectsInvalidMeasurements() {
        val fixture = publishPhoto(null)
        try {
            openApp()
            choosePhoto()
            findOnPage(By.desc("全長（cm）")).text = "0"
            findOnPage(By.text("保存")).click()
            findOnPage(By.text("全長と重さは0より大きい数値で入力してください。"))
            assertTrue(store.catches().isEmpty())
        } finally {
            context.contentResolver.delete(fixture, null, null)
        }
    }

    @Test
    fun timelineSortsByCaptureTime() {
        val fixture = publishPhoto(null)
        try {
            val imported = readPhoto(context, fixture)
            val photo = try {
                keepPhoto(context, imported)
            } finally {
                imported.file.delete()
            }
            val now = System.currentTimeMillis()
            store.saveCatch(Catch(photo = photo, at = now - 60_000, coordinate = null, species = "新しい撮影"))
            store.saveCatch(Catch(photo = photo, at = null, coordinate = null, species = "撮影日不明の釣果"))
            store.saveCatch(Catch(photo = photo, at = now - 120_000, coordinate = null, species = "古い撮影"))

            openApp()
            tab("タイムライン")
            val newer = await(By.descContains("新しい撮影の写真"))
            device.findObject(By.descContains("古い撮影の写真"))?.let { older ->
                assertTrue(newer.visibleBounds.top < older.visibleBounds.top)
            }
            val older = findOnPage(By.descContains("古い撮影の写真"))
            device.findObject(By.descContains("撮影日不明の釣果の写真"))?.let { unknown ->
                assertTrue(older.visibleBounds.top < unknown.visibleBounds.top)
            }
            findOnPage(By.text("撮影日不明の釣果")).click()
            await(By.desc("釣果の操作メニュー"))
            await(By.text("撮影日時不明"))
        } finally {
            context.contentResolver.delete(fixture, null, null)
        }
    }

    private fun choosePhoto() {
        click(By.textContains("釣果追加"))
        click(By.text("写真を選ぶ"))
        selectLatestPhoto()
        findOnPage(By.text("写真を変更"))
    }
}
