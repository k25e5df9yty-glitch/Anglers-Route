package dev.anglersroute

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class ConditionsProviderTest {
    @Test
    fun parsesOfficialStationLayoutAndRejectsDistantLocations() {
        val html = """
            <td>TK</td><td><a href="suisan.php?stn=TK">東京</a></td>
            <td>35゜39'</td><td>139゜46'</td>
            <td>YK</td><td><a href="suisan.php?stn=YK">横浜</a></td>
            <td>35゜27'</td><td>139゜39'</td>
        """.trimIndent()
        val stations = parseTideStations(html)
        assertEquals("東京", nearestTideStation(stations, Coordinate(35.65, 139.77))?.name)
        assertEquals("横浜", nearestTideStation(stations, Coordinate(35.45, 139.65))?.name)
        assertNull(nearestTideStation(stations, Coordinate(43.06, 141.35)))
    }

    @Test
    fun preservesHourlyOffsetsAndTreatsMissingTideAsAGap() {
        val day = japanDayStart(Instant.parse("2026-01-01T03:00:00Z").toEpochMilli())
        val data = (0 until 24).joinToString("") { (if (it == 1) 999 else it - 3).toString().padStart(3) }
        val jmaRow = data + "26 1 1TK"
        val tide = parseHourlyTide(jmaRow, "TK", day)
        assertEquals(23, tide.size)
        assertEquals(Instant.parse("2025-12-31T15:00:00Z").toEpochMilli(), tide.first().at)
        assertEquals(-3.0, tide.first().heightCm, 0.0)
        assertEquals(Instant.parse("2025-12-31T17:00:00Z").toEpochMilli(), tide[1].at)
        assertEquals(20.0, tide.last().heightCm, 0.0)
        assertTrue(parseHourlyTide(jmaRow, "YK", day).isEmpty())
    }

    @Test
    fun classifiesTideNamesAcrossBothHalvesOfTheMoonCycle() {
        val examples = mapOf(
            0.0 to "大潮", 31.0 to "中潮", 67.0 to "小潮", 103.0 to "長潮", 115.0 to "若潮",
            127.0 to "中潮", 180.0 to "大潮", 211.0 to "中潮", 247.0 to "小潮", 283.0 to "長潮",
            295.0 to "若潮", 307.0 to "中潮", 343.0 to "大潮", 360.0 to "大潮",
        )
        examples.forEach { (angle, name) -> assertEquals(name, japaneseTideName(angle)) }
    }

    @Test
    fun approximateMoonAgeResetsAtTheApril2024NewMoon() {
        assertTrue(lunarAge(Instant.parse("2024-04-08T15:00:00Z").toEpochMilli()) > 28)
        val after = lunarAge(Instant.parse("2024-04-08T21:00:00Z").toEpochMilli())
        assertTrue(after in 0.0..0.3)
        val full = lunarAge(Instant.parse("2024-04-23T23:49:00Z").toEpochMilli())
        assertTrue(full in 14.8..15.7)
    }
}
