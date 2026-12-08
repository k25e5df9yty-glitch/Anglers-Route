package dev.anglersroute

import android.os.SystemClock
import androidx.test.filters.SdkSuppress
import androidx.test.uiautomator.By
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

@SdkSuppress(minSdkVersion = 35)
class JournalEndToEndTest : JournalUi() {
    @Test
    fun recordTripWithPhoto() {
        openApp()
        click(By.desc("釣行"))
        click(By.textContains("釣行を開始"))
        await(By.text("記録中"))
        val trip = requireNotNull(store.activeTrip())
        val nextSecond = ((trip.startedAt / 1000) + 1) * 1000
        SystemClock.sleep((nextSecond - System.currentTimeMillis()).coerceAtLeast(0))
        val fixture = publishPhoto(System.currentTimeMillis())
        try {
            click(By.textContains("釣果追加"))
            findOnPage(By.text("写真を選ぶ")).click()
            selectLatestPhoto()
            findOnPage(By.text("写真を変更"))
            findOnPage(By.desc("魚種")).text = SAMPLE_SPECIES
            findOnPage(By.text("保存")).click()
            await(By.desc("釣果の操作メニュー"))
            await(By.text(SAMPLE_SPECIES))
            val item = store.catches().single { it.species == SAMPLE_SPECIES }
            assertEquals(trip.id, item.tripId)
            assertNotNull(item.at)
            assertTrue(context.catchPhoto(item.photo)?.isFile == true)

            click(By.desc("設定"))
            await(By.text("タックルを管理"))
            click(By.desc("釣行"))
            await(By.text("記録中"))
            assertEquals(trip.id, store.activeTrip()?.id)
            click(By.textContains("釣行を終了"))
            click(By.text("記録を続ける"))
            await(By.text("記録中"))
            assertEquals(trip.id, store.activeTrip()?.id)
            click(By.textContains("釣行を終了"))
            device.pressBack()
            await(By.text("記録中"))
            assertEquals(trip.id, store.activeTrip()?.id)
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
        await(By.desc("釣果の操作メニュー"))
    }

    private companion object {
        const val SAMPLE_SPECIES = "E2Eサンプル"
    }
}
