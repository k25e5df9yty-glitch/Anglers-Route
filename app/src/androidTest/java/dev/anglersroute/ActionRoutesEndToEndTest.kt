package dev.anglersroute

import androidx.test.filters.SdkSuppress
import androidx.test.uiautomator.By
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@SdkSuppress(minSdkVersion = 35)
class ActionRoutesEndToEndTest : JournalUi() {
    @Test
    fun opensBothRouteEntrancesAndScrubsAcrossGpsGap() {
        val fixture = seedRouteWithGap()
        openApp()
        tab("釣行日誌")
        findOnPage(By.textContains(fixture.place)).click()
        findOnPage(By.text("行動記録を見る")).click()
        await(By.text("移動経路"))
        findOnPage(By.textStartsWith("地図には "))

        device.pressBack()
        await(By.text("行動記録を見る"))
        openSavedRoute(fixture)

        val scrubber = findOnPage(By.desc("選択時刻")).visibleBounds
        assertTrue("The timeline scrubber must have a visible touch target", scrubber.width() > 0 && scrubber.height() > 0)
        assertTrue(device.click(scrubber.centerX(), scrubber.centerY()))
        findOnPage(By.text("この時刻に表示できる実測位置はありません。"))
        findOnPage(By.textContains("速度不明"))
        assertAbsent(By.text("この実測位置にメモ"))

        findOnPage(By.text("次の記録")).click()
        findOnPage(By.textStartsWith("地図には "))
        findOnPage(By.text("この実測位置にメモ"))
    }

    @Test
    fun addsAndEditsPointNoteAtRecordedPosition() {
        val fixture = seedRouteWithGap()
        val first = store.points(fixture.id).first()
        openApp()
        openSavedRoute(fixture)

        findOnPage(By.text("この実測位置にメモ")).click()
        await(By.desc("メモの内容")).text = "堤防の入口"
        click(By.text("メモを保存"))
        findOnPage(By.textContains("堤防の入口"))
        val saved = store.notes(fixture.id).single()
        assertEquals(first.at, saved.at)
        assertEquals(first.coordinate, saved.coordinate)

        findOnPage(By.textContains("堤防の入口")).click()
        click(By.desc("地点メモの操作メニュー"))
        click(By.text("編集"))
        await(By.desc("メモの内容")).text = "堤防の東側"
        click(By.text("メモを保存"))
        findOnPage(By.textContains("堤防の東側"))
        assertEquals(saved.copy(text = "堤防の東側"), store.notes(fixture.id).single())
    }

    @Test
    fun confirmsAndCorrectsParkingWithActualTrackPoints() {
        val fixture = seedRouteWithGap()
        val points = store.points(fixture.id)
        openApp()
        openSavedRoute(fixture)

        findOnPage(By.text("この実測位置を駐車場所として保存")).click()
        click(By.text("駐車場所として確定"))
        findOnPage(By.textContains("駐車場所を訂正"))
        assertEquals(ParkingCandidate(points[0].at, points[0].coordinate, confirmed = true), store.parking(fixture.id, points).single())

        openSavedRoute(fixture)
        findOnPage(By.text("次の記録")).click()
        findOnPage(By.textContains("駐車場所を訂正")).click()
        findOnPage(By.textEndsWith("の実測位置に変更")).click()
        findOnPage(By.textContains("駐車場所を訂正"))
        assertEquals(ParkingCandidate(points[0].at, points[1].coordinate, confirmed = true), store.parking(fixture.id, points).single())
    }

    @Test
    fun backgroundMapExplainsConsentAndCanBeCancelled() {
        val fixture = seedRouteWithGap()
        openApp()
        openSavedRoute(fixture)

        findOnPage(By.text("背景地図を取得")).click()
        await(By.text("表示中の地図範囲に対応するタイル番号が、国土地理院に送信されます。"))
        click(By.text("取り消し"))
        await(By.text("背景地図を取得"))
        assertAbsent(By.text("背景地図をオフ"))
        openSavedRoute(fixture)
        await(By.desc("経路図。北が上。拡大・移動できます。"))
    }

    private fun openSavedRoute(trip: Trip) {
        tab("行動記録")
        findOnPage(By.textContains(trip.place)).click()
        await(By.text("移動経路"))
    }

    private fun seedRouteWithGap(): Trip {
        val start = 1_794_108_000_000L
        val trip = store.beginTrip(start)
        val samples = listOf(
            TrackPoint(start, Coordinate(35.0, 139.0), 5f, 1f, CarState.DISCONNECTED),
            TrackPoint(start + 10_000, Coordinate(35.0001, 139.0001), 5f, 1.1f, CarState.DISCONNECTED),
            TrackPoint(start + 70_000, Coordinate(35.0007, 139.0004), 5f, 1.2f, CarState.DISCONNECTED, breakBefore = true),
            TrackPoint(start + 80_000, Coordinate(35.0008, 139.0005), 5f, 1.3f, CarState.DISCONNECTED),
        )
        samples.forEach { assertTrue(store.appendPoint(trip.id, it)) }
        assertTrue(store.finishTrip(trip.id, start + 100_000))
        store.updateTrip(trip.id, "行動記録サンプル", "")
        return store.trips().single { it.id == trip.id }
    }
}
