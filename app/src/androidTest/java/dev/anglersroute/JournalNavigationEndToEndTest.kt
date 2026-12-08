package dev.anglersroute

import androidx.test.filters.SdkSuppress
import androidx.test.uiautomator.By
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.regex.Pattern

@SdkSuppress(minSdkVersion = 35)
class JournalNavigationEndToEndTest : JournalUi() {
    @Test
    fun opensAndCancelsPhotoEditorFromEveryTab() {
        openApp()
        await(By.text("釣行記録はまだありません"))
        val destinations = mapOf(
            "タイムライン" to "釣果写真はまだありません。",
            "釣行日誌" to "釣行記録はまだありません",
            "釣行" to "待機中",
            "行動記録" to "行動記録",
            "設定" to "タックルを管理",
        )
        destinations.forEach { (name, expected) ->
            tab(name)
            await(By.text(expected))
            click(By.textContains("釣果追加"))
            await(By.text("写真を選ぶ"))
            click(By.textContains("戻る"))
            await(By.text(expected))
            click(By.textContains("釣果追加"))
            await(By.text("写真を選ぶ"))
            device.pressBack()
            await(By.text(expected))
        }
        assertEquals(0, store.catches().size)
    }

    @Test
    fun filtersClearsAndCancelsSearchFromBothLists() {
        seedTrip(DAY_5, DAY_5 + 600_000, "E2E北浜")
        seedTrip(DAY_6, DAY_6 + 600_000, "E2E南浜")
        openApp()
        for (name in listOf("釣行日誌", "行動記録")) {
            tab(name)
            await(By.textContains("E2E北浜"))
            click(By.text("検索"))
            await(By.desc(KEYWORD)).text = "E2E北浜"
            click(By.text("閉じる"))
            await(By.textContains("E2E南浜"))
            click(By.text("検索"))
            await(By.desc(KEYWORD)).text = "E2E北浜"
            click(By.text("検索"))
            await(By.textContains("E2E北浜"))
            assertAbsent(By.textContains("E2E南浜"))
            click(By.text("検索"))
            await(By.desc(KEYWORD)).text = "E2E存在しない釣り場"
            click(By.text("検索"))
            await(By.text("該当する釣行がありません"))
            click(By.text("絞り込みを解除"))
            await(By.textContains("E2E南浜"))
        }
    }

    @Test
    fun calendarOpensSingleTripAndOffersChoiceForSharedDay() {
        seedTrip(DAY_5, DAY_5 + 600_000, "E2Eひとつ")
        seedTrip(DAY_6, DAY_6 + 600_000, "E2E朝")
        seedTrip(DAY_6 + 3_600_000, DAY_6 + 4_200_000, "E2E昼")
        openApp()
        click(By.text("カレンダー"))
        click(By.text("5"))
        await(By.text("行動記録を見る"))
        click(By.textContains("戻る"))
        click(By.text("6*"))
        await(By.text("6日の釣行"))
        click(By.text("閉じる"))
        click(By.text("6*"))
        click(By.textContains("E2E昼"))
        click(By.desc("釣行の操作メニュー"))
        click(By.text("編集"))
        await(By.desc("釣行場所"))
        assertEquals("E2E昼", await(By.desc("釣行場所")).text)
        click(By.textContains("戻る"))
        click(By.text("一覧に戻る"))
        await(By.textContains("E2E朝"))
    }

    @Test
    fun tripEditsOnlyPersistWhenSaved() {
        val trip = seedTrip(DAY_5, DAY_5 + 600_000, "E2E元の場所")
        openApp()
        click(By.textContains("E2E元の場所"))
        click(By.desc("釣行の操作メニュー"))
        click(By.text("編集"))
        await(By.desc("釣行場所")).text = "E2E未保存"
        click(By.text("キャンセル"))
        assertEquals("E2E元の場所", store.trips().single { it.id == trip.id }.place)
        click(By.desc("釣行の操作メニュー"))
        click(By.text("編集"))
        await(By.desc("釣行場所")).text = "E2E保存済み"
        findOnPage(By.desc("釣行メモ")).text = "合成メモ"
        findOnPage(By.text("変更を保存")).click()
        click(By.desc("釣行日誌"))
        await(By.textContains("E2E保存済み"))
        assertEquals("合成メモ", store.trips().single { it.id == trip.id }.memo)
    }

    @Test
    fun rejectedLocationPermissionLeavesRecordingStoppedAndCanRetry() {
        openApp()
        tab("釣行")
        click(By.textContains("釣行を開始"))
        click(By.res(Pattern.compile(".*:id/permission_deny_button")))
        await(By.text("経路の記録には正確な位置情報の許可が必要です。"))
        assertNull(store.activeTrip())
        click(By.text("閉じる"))
        click(By.textContains("釣行を開始"))
        click(By.res(Pattern.compile(".*:id/permission_allow_foreground_only_button")))
        await(By.text("記録中"))
        click(By.textContains("釣行を終了"))
        click(By.text("終了して保存"))
        await(By.text("行動記録を見る"))
    }

    private companion object {
        const val DAY_5 = 1_796_412_000_000L
        const val DAY_6 = DAY_5 + 86_400_000L
        const val KEYWORD = "場所・魚種・ルアー・メモ"
    }
}
