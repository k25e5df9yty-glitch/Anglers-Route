package dev.anglersroute

import androidx.test.uiautomator.By
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedPlacesEndToEndTest : JournalUi() {
    @Test
    fun switchesFromSavedLocationToGpsAndBackToHome() {
        savesHomeAndAnotherEditedLocation()
        openApp()
        tab("釣行")
        await(By.text("$HOME（ホーム）"))
        click(By.text("表示地点を選ぶ"))
        click(By.text(EDITED))
        await(By.text(EDITED))
        assertEquals(HOME, store.savedPlaces().single { it.isHome }.name)

        val started = System.currentTimeMillis()
        val trip = store.beginTrip(started)
        await(By.text("現在地の天気・風・潮は測位後に表示します。"))
        assertAbsent(By.text(EDITED))
        assertTrue(store.appendPoint(trip.id, TrackPoint(started, harbor.coordinate, 5f, null, CarState.UNKNOWN)))
        await(By.text("現在地付近の天気・風・潮"))

        assertTrue(store.finishTrip(trip.id, started + 1))
        await(By.text("$HOME（ホーム）"))
    }

    @Test
    fun savesHomeAndAnotherEditedLocation() {
        assertTrue(store.savePlace(null, HOME, harbor))
        assertTrue(store.savePlace(null, OTHER, harbor))
        val places = store.savedPlaces()
        assertTrue(store.setHomePlace(places.single { it.name == HOME }.id))
        assertTrue(store.savePlace(places.single { it.name == OTHER }.id, EDITED, island))
    }

    @Test
    fun restoresBothPlacesAfterProcessRestartAndDeletesOnlyHome() {
        val places = store.savedPlaces()
        val home = places.single { it.isHome }
        val other = places.single { !it.isHome }
        assertEquals(HOME, home.name)
        assertEquals(harbor, home.location)
        assertEquals(EDITED, other.name)
        assertEquals(island, other.location)
        assertFalse(store.setHomePlace(Long.MAX_VALUE))
        assertEquals(home, store.savedPlaces().single { it.isHome })
        assertTrue(store.setHomePlace(other.id))
        assertEquals(listOf(other.copy(isHome = true), home.copy(isHome = false)), store.savedPlaces())
        assertTrue(store.setHomePlace(home.id))
        assertTrue(store.deletePlace(home.id))
        assertEquals(listOf(other), store.savedPlaces())
        assertTrue(store.setHomePlace(other.id))
        assertEquals(other.copy(isHome = true), store.savedPlaces().single())
    }

    private companion object {
        const val HOME = "合成ホーム"
        const val OTHER = "合成地点"
        const val EDITED = "合成地点（変更後）"
        val harbor = PlaceSearchResult("神奈川県横浜市", Coordinate(35.45, 139.64))
        val island = PlaceSearchResult("神奈川県藤沢市江の島", Coordinate(35.30, 139.48))
    }
}
