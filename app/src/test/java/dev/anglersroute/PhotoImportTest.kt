package dev.anglersroute

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhotoImportTest {
    @Test
    fun interpretsExifWithoutOffsetInJapanAndUsesAnExplicitOffset() {
        val inJapan = parseExifTimestamp("2026:12:05 00:15:20", null)
        val inTaiwan = parseExifTimestamp("2026:12:04 23:15:20", "+08:00")
        assertEquals(Instant.parse("2026-12-04T15:15:20Z").toEpochMilli(), inJapan)
        assertEquals(inJapan, inTaiwan)
    }

    @Test
    fun missingAndImpossibleExifDatesRemainUnknown() {
        assertNull(parseExifTimestamp("", null))
        assertNull(parseExifTimestamp("2026:02:29 09:00:00", "+09:00"))
        assertNull(parseExifTimestamp("2026:12:05 25:00:00", null))
        assertNull(parseExifTimestamp("2026:12:05 09:00:00", "invalid"))
    }
}
