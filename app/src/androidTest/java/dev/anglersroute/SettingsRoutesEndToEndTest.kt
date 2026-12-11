package dev.anglersroute

import android.Manifest
import android.content.pm.PackageManager
import androidx.test.filters.SdkSuppress
import androidx.test.uiautomator.By
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.regex.Pattern

@SdkSuppress(minSdkVersion = 35)
class SettingsRoutesEndToEndTest : JournalUi() {
    @Test
    fun bluetoothPermissionDenialExplainsHowToSelectCar() {
        openSettings()
        click(By.text("車載Bluetoothを選ぶ"))
        permissionButton("permission_deny_button")

        await(By.text("車を選ぶには付近のデバイスへのアクセスを許可してください。"))
        await(By.text("車載機器 未選択"))
        assertEquals(PackageManager.PERMISSION_DENIED, context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT))
        assertNull(store.carAddress())
    }

    @Test
    fun unpairedBluetoothAllowsClosingAndClearingCarSelection() {
        store.setCarAddress(TEST_CAR_ADDRESS)
        openSettings()
        await(By.text("車載機器 選択済み・次回の記録から適用"))
        click(By.text("車載Bluetoothを選ぶ"))
        permissionButton("permission_allow_button")

        await(By.text("Androidの設定で車載機器とのペアリングを済ませてください。"))
        click(By.text("閉じる"))
        assertAbsent(By.text("選択を解除"))
        assertEquals(TEST_CAR_ADDRESS, store.carAddress())
        click(By.text("車載Bluetoothを選ぶ"))
        click(By.text("選択を解除"))
        await(By.text("車載機器 未選択"))
        assertAbsent(By.text("選択を解除"))
        assertNull(store.carAddress())
    }

    @Test
    fun notificationPermissionDenialAndGrantAreReflectedInAndroid() {
        openSettings()
        click(By.text("記録中の通知を許可"))
        permissionButton("permission_deny_button")
        await(By.text("記録中の通知を許可"))
        assertEquals(PackageManager.PERMISSION_DENIED, context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS))

        click(By.text("記録中の通知を許可"))
        permissionButton("permission_allow_button")
        await(By.text("記録中の通知を許可"))
        assertEquals(PackageManager.PERMISSION_GRANTED, context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS))
    }

    @Test
    fun recordingConditionsSettingSurvivesActivityRelaunch() {
        openSettings()
        click(By.text("釣行画面の天気・風・潮 オン"))
        await(By.text("釣行画面の天気・風・潮 オフ"))
        assertFalse(store.showConditions())

        openSettings()
        await(By.text("釣行画面の天気・風・潮 オフ"))
    }

    @Test
    fun verifyRecordingConditionsAfterProcessRelaunch() {
        openSettings()
        click(By.text("釣行画面の天気・風・潮 オフ"))
        await(By.text("釣行画面の天気・風・潮 オン"))
        assertEquals(true, store.showConditions())
    }

    @Test
    fun tackleCatalogRejectsDuplicatesAndKeepsHistoricalCatchAfterRemoval() {
        openSettings()
        click(By.text("タックルを管理"))
        await(By.text("タックル設定"))
        assertFalse(findOnPage(By.text("登録")).isEnabled)
        findOnPage(By.desc("ルアーの名前")).text = TEST_LURE
        findOnPage(By.text("登録")).click()
        await(By.text(TEST_LURE))

        findOnPage(By.desc("ルアーの名前")).text = TEST_LURE
        findOnPage(By.text("登録")).click()
        device.waitForIdle()
        assertEquals(listOf(TEST_LURE), store.catalog().getValue(GearKind.LURE))
        assertEquals(1, device.findObjects(By.text(TEST_LURE)).size)

        store.saveCatch(Catch(photo = "", at = null, coordinate = null, species = TEST_SPECIES, gear = mapOf(GearKind.LURE to TEST_LURE)))
        click(By.text("削除"))
        click(By.text("取消"))
        await(By.text(TEST_LURE))
        click(By.text("削除"))
        click(By.text("削除する"))
        assertAbsent(By.text(TEST_LURE))

        tab("タイムライン")
        click(By.text(TEST_SPECIES))
        await(By.desc("釣果の操作メニュー"))
        findOnPage(By.text(TEST_LURE))
        assertEquals(emptyList<String>(), store.catalog().getValue(GearKind.LURE))
    }

    private fun openSettings() {
        openApp()
        tab("設定")
        await(By.text("車載Bluetoothを選ぶ"))
    }

    private fun permissionButton(id: String) {
        val selector = By.res(Pattern.compile(".*permissioncontroller:id/$id"))
        click(selector)
        assertAbsent(selector)
    }

    private companion object {
        const val TEST_LURE = "E2Eミノー"
        const val TEST_SPECIES = "E2Eタックル釣果"
        const val TEST_CAR_ADDRESS = "02:00:00:00:00:01"
    }
}
