package dev.anglersroute

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone
import javax.net.ssl.HttpsURLConnection
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

private const val HOUR_MS = 3_600_000L
private const val DAY_MS = 24 * HOUR_MS
private const val MAX_STATION_DISTANCE_KM = 50.0
private const val MAX_MARINE_GRID_DISTANCE_KM = 20.0
private const val JMA = "気象庁 潮位表"
private const val JMA_HOST = "https://www.data.jma.go.jp/kaiyou"
private const val MARINE_SOURCE = "Open-Meteo Marine・Météo-France"

object ConditionsProvider {
    fun fetch(at: Long, coordinate: Coordinate): CatchConditions {
        val startOfDay = japanDayStart(at)
        val moon = ConditionValue(formatDecimal(lunarAge(at), "日"), DataKind.CALCULATED, "撮影時刻の月齢を概算")
        val tideName = ConditionValue(tideNameAt(startOfDay), DataKind.CALCULATED, "日本水路協会の区分・日本時間0時の黄経差の概算")
        if (!coordinate.inJapanCoverage()) {
            val outside = ConditionValue(null, DataKind.OUTSIDE_COVERAGE, "日本周辺が対象")
            return CatchConditions(
                weather = outside,
                wind = outside,
                waterTemperature = outside,
                moonAge = moon,
                tideName = tideName,
                tideKind = DataKind.OUTSIDE_COVERAGE,
                tideSource = outside.source,
            )
        }
        val weather = weatherFor(at, coordinate)
        val waterTemperature = marineFor(at, coordinate)
        val tide = tideFor(listOf(startOfDay), coordinate).getValue(startOfDay)
        return CatchConditions(
            weather = weather.first,
            wind = weather.second,
            waterTemperature = waterTemperature,
            moonAge = moon,
            tideName = tideName,
            tide = tide.points,
            tideKind = tide.kind,
            tideSource = tide.source,
        )
    }

    internal fun fetchRecordingWeather(at: Long, coordinate: Coordinate): CatchConditions {
        val outside = ConditionValue(null, DataKind.OUTSIDE_COVERAGE, "日本周辺が対象")
        val (weather, wind) = if (coordinate.inJapanCoverage()) weatherFor(at, coordinate) else outside to outside
        return CatchConditions(weather = weather, wind = wind)
    }

    internal fun fetchRecordingTides(
        days: List<Long>, coordinate: Coordinate, download: (String) -> String = ::downloadConditionData
    ): Map<Long, TideResult> {
        if (!coordinate.inJapanCoverage()) return days.associateWith {
            TideResult(emptyList(), DataKind.OUTSIDE_COVERAGE, "日本周辺が対象")
        }
        return days.groupBy { dateText(it, "yyyy") }.values.flatMap { yearDays ->
            tideFor(yearDays, coordinate, download).entries
        }.associate { it.key to it.value }
    }

    private fun weatherFor(at: Long, coordinate: Coordinate): Pair<ConditionValue, ConditionValue> {
        val recent = at >= System.currentTimeMillis() - 7 * DAY_MS
        val host = if (recent) "https://api.open-meteo.com/v1/forecast" else "https://archive-api.open-meteo.com/v1/archive"
        val source = if (recent) "Open-Meteo 時間別予報モデル" else "Open-Meteo 過去気象再解析"
        val kind = if (recent) DataKind.FORECAST else DataKind.MODELLED
        return fetchOr(source, { it to it }) {
            val hourly = hourlyData(host, at, coordinate, "weather_code,wind_speed_10m,wind_direction_10m", "&wind_speed_unit=ms")
            val weather = hourly.number("weather_code")?.let { weatherLabel(it.toInt()) }
            val speed = hourly.number("wind_speed_10m")
            val direction = hourly.number("wind_direction_10m")
            val wind = speed?.let {
                listOfNotNull(direction?.let(::windDirection), formatDecimal(it, "m/s")).joinToString(" ")
            }
            condition(weather, kind, source) to condition(wind, kind, source)
        }
    }

    private fun marineFor(at: Long, coordinate: Coordinate): ConditionValue {
        return fetchOr(MARINE_SOURCE, { it }) {
            val data = hourlyData("https://marine-api.open-meteo.com/v1/marine", at, coordinate, "sea_surface_temperature", "")
            val grid = data.coordinate
            if (grid != null && distanceKm(grid, coordinate) > MAX_MARINE_GRID_DISTANCE_KM) {
                ConditionValue(null, DataKind.OUTSIDE_COVERAGE, "$MARINE_SOURCE・20 km以内に海面格子なし")
            } else {
                condition(data.number("sea_surface_temperature")?.let { formatDecimal(it, "℃") }, DataKind.MODELLED, MARINE_SOURCE)
            }
        }
    }

    private fun tideFor(
        days: List<Long>, coordinate: Coordinate, download: (String) -> String = ::downloadConditionData
    ): Map<Long, TideResult> {
        return fetchOr(JMA, { issue -> days.associateWith { TideResult(emptyList(), issue.kind, issue.source) } }) {
            val year = dateText(days.first(), "yyyy")
            val catalog = download("$JMA_HOST/db/tide/suisan/station$year.php")
            val stations = parseTideStations(catalog)
            if (stations.isEmpty()) throw IOException("Missing tide station list")
            val station = nearestTideStation(stations, coordinate)
            if (station == null) {
                days.associateWith { TideResult(emptyList(), DataKind.OUTSIDE_COVERAGE, "$JMA・50 km以内に掲載地点なし") }
            } else {
                val source = "$JMA・${station.name}・潮位表基準面"
                val file = download("$JMA_HOST/data/db/tide/suisan/txt/$year/${station.code}.txt")
                parseHourlyTides(file, station.code, days).mapValues { (_, points) ->
                    TideResult(points, if (points.isEmpty()) DataKind.UNAVAILABLE else DataKind.FORECAST, source)
                }
            }
        }
    }

    private fun hourlyData(host: String, at: Long, coordinate: Coordinate, fields: String, options: String): HourlyData {
        val date = dateText(at, "yyyy-MM-dd")
        val time = dateText(at, "yyyy-MM-dd'T'HH':00'")
        val url = "$host?latitude=${weatherCoordinate(coordinate.latitude)}&longitude=${weatherCoordinate(coordinate.longitude)}" +
            "&start_date=$date&end_date=$date&hourly=$fields&timezone=Asia%2FTokyo$options"
        val response = JSONObject(downloadConditionData(url))
        val hourly = response.getJSONObject("hourly")
        val times = hourly.getJSONArray("time")
        val latitude = response.optDouble("latitude")
        val longitude = response.optDouble("longitude")
        val grid = if (latitude in -90.0..90.0 && longitude in -180.0..180.0) Coordinate(latitude, longitude) else null
        return HourlyData(hourly, (0 until times.length()).firstOrNull { times.optString(it) == time }, grid)
    }

    private fun <T> fetchOr(source: String, unavailable: (ConditionValue) -> T, request: () -> T): T = try {
        request()
    } catch (error: ResponseError) {
        val reason = when {
            error.status == 404 || error.status == 400 -> "対象日時のデータなし"
            else -> "取得できません・再取得可能"
        }
        unavailable(ConditionValue(null, DataKind.UNAVAILABLE, "$source・$reason"))
    } catch (_: IOException) {
        unavailable(ConditionValue(null, DataKind.UNAVAILABLE, "$source・取得できません・再取得可能"))
    } catch (_: JSONException) {
        unavailable(ConditionValue(null, DataKind.UNAVAILABLE, "$source・応答を読み取れません・再取得可能"))
    }
}

internal fun downloadConditionData(url: String): String {
    val connection = URL(url).openConnection() as HttpsURLConnection
    try {
        connection.connectTimeout = 7_000
        connection.readTimeout = 7_000
        connection.instanceFollowRedirects = false
        if (connection.responseCode != 200) throw ResponseError(connection.responseCode)
        return connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
            val buffer = CharArray(4_096)
            val content = StringBuilder()
            while (true) {
                val count = reader.read(buffer)
                if (count == -1) break
                if (content.length + count > 512_000) throw IOException("Response exceeds limit")
                content.append(buffer, 0, count)
            }
            content.toString()
        }
    } finally {
        connection.disconnect()
    }
}

private class ResponseError(val status: Int) : IOException()

internal data class TideResult(val points: List<TidePoint>, val kind: DataKind, val source: String)

private data class HourlyData(val values: JSONObject, val index: Int?, val coordinate: Coordinate?) {
    fun number(field: String): Double? {
        val position = index ?: return null
        val measurements: JSONArray = values.optJSONArray(field) ?: return null
        return (measurements.opt(position) as? Number)?.toDouble()?.takeIf(Double::isFinite)
    }
}

private fun condition(value: String?, kind: DataKind, source: String) =
    ConditionValue(value, if (value == null) DataKind.UNAVAILABLE else kind, source)

private fun formatDecimal(value: Double, unit: String) = String.format(Locale.JAPAN, "%.1f %s", value, unit)

private fun weatherLabel(code: Int): String? = when (code) {
    0 -> "快晴"
    1 -> "晴れ"
    2 -> "晴れ時々曇り"
    3 -> "曇り"
    45, 48 -> "霧"
    in 51..57 -> "霧雨"
    in 61..67 -> "雨"
    in 71..77 -> "雪"
    in 80..82 -> "にわか雨"
    85, 86 -> "にわか雪"
    95, 96, 99 -> "雷雨"
    else -> null
}

private fun windDirection(degrees: Double): String? {
    if (degrees !in 0.0..360.0) return null
    val labels = listOf("北", "北東", "東", "南東", "南", "南西", "西", "北西")
    return labels[floor((degrees + 22.5) / 45).toInt() % labels.size]
}

internal data class TideStation(val code: String, val name: String, val coordinate: Coordinate)

private val stationPattern = Regex(
    """<td>([A-Z0-9]{2})</td>\s*<td><a\b[^>]*>([^<]+)</a></td>\s*<td>(\d+)゜\s*(\d+)'</td>\s*<td>(\d+)゜\s*(\d+)'</td>""",
    RegexOption.IGNORE_CASE,
)

internal fun parseTideStations(html: String): List<TideStation> =
    stationPattern.findAll(html).mapNotNull { match ->
        val (code, name, lat, latMinutes, lon, lonMinutes) = match.destructured
        val latitude = lat.toInt() + latMinutes.toInt() / 60.0
        val longitude = lon.toInt() + lonMinutes.toInt() / 60.0
        if (latitude !in 20.0..46.0 || longitude !in 122.0..155.0) return@mapNotNull null
        TideStation(code.uppercase(Locale.ROOT), name.trim(), Coordinate(latitude, longitude))
    }.toList()

internal fun nearestTideStation(stations: List<TideStation>, coordinate: Coordinate): TideStation? =
    stations.map { it to distanceKm(it.coordinate, coordinate) }
        .minByOrNull { it.second }
        ?.takeIf { it.second <= MAX_STATION_DISTANCE_KM }
        ?.first

private fun distanceKm(a: Coordinate, b: Coordinate): Double {
    val latitude = Math.toRadians(b.latitude - a.latitude)
    val longitude = Math.toRadians(b.longitude - a.longitude)
    val h = sin(latitude / 2) * sin(latitude / 2) + cos(Math.toRadians(a.latitude)) *
        cos(Math.toRadians(b.latitude)) * sin(longitude / 2) * sin(longitude / 2)
    return 12_742 * asin(sqrt(h.coerceIn(0.0, 1.0)))
}

internal fun parseHourlyTides(text: String, code: String, days: List<Long>): Map<Long, List<TidePoint>> {
    val byDate = days.associateBy { dateText(it, "yyMMdd").chunked(2).map(String::toInt) }
    val samples = mutableMapOf<Long, List<TidePoint>>()
    for (row in text.lineSequence()) {
        if (row.length < 80 || row.substring(78, 80) != code) continue
        val date = row.substring(72, 78).chunked(2).map { it.trim().toIntOrNull() }
        val day = byDate[date] ?: continue
        if (day in samples) continue
        samples[day] = (0 until 24).mapNotNull { hour ->
            val height = row.substring(hour * 3, hour * 3 + 3).trim().toDoubleOrNull()
                ?.takeIf { it.isFinite() && it != 999.0 } ?: return@mapNotNull null
            TidePoint(day + hour * HOUR_MS, height)
        }
        if (samples.size == byDate.size) break
    }
    return days.associateWith { samples[it].orEmpty() }
}

internal fun tideNameAt(day: Long): String = japaneseTideName(lunarElongation(day))

private fun Coordinate.inJapanCoverage(): Boolean = latitude in 20.0..46.0 && longitude in 122.0..155.0

private val japanTimeZone = TimeZone.getTimeZone("Asia/Tokyo")

private fun dateText(at: Long, pattern: String): String =
    SimpleDateFormat(pattern, Locale.ROOT).apply { timeZone = japanTimeZone }.format(at)

internal fun japanDayStart(at: Long): Long = GregorianCalendar(japanTimeZone).apply {
    timeInMillis = at
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}.timeInMillis

private fun normalizedDegrees(value: Double): Double = (value % 360.0 + 360.0) % 360.0

internal fun lunarElongation(at: Long): Double {
    val days = (at - 946_728_000_000L) / DAY_MS.toDouble()
    val sunMeanLongitude = 280.460 + 0.9856474 * days
    val sunAnomaly = 357.528 + 0.9856003 * days
    val moonMeanLongitude = 218.316 + 13.176396 * days
    val moonAnomaly = 134.963 + 13.064993 * days
    val meanElongation = 297.850 + 12.190749 * days
    val latitudeArgument = 93.272 + 13.229350 * days
    fun sinDegrees(degrees: Double) = sin(Math.toRadians(normalizedDegrees(degrees)))
    val sunLongitude = sunMeanLongitude + 1.915 * sinDegrees(sunAnomaly) + 0.020 * sinDegrees(2 * sunAnomaly)
    val moonLongitude = moonMeanLongitude + 6.289 * sinDegrees(moonAnomaly) +
        1.274 * sinDegrees(2 * meanElongation - moonAnomaly) + 0.658 * sinDegrees(2 * meanElongation) +
        0.214 * sinDegrees(2 * moonAnomaly) - 0.186 * sinDegrees(sunAnomaly) - 0.114 * sinDegrees(2 * latitudeArgument)
    return normalizedDegrees(moonLongitude - sunLongitude)
}

internal fun lunarAge(at: Long): Double {
    var later = at
    repeat(33) {
        var earlier = later - DAY_MS
        if (lunarElongation(earlier) - lunarElongation(later) > 180.0) {
            repeat(14) {
                val middle = earlier + (later - earlier) / 2
                if (lunarElongation(middle) >= 180.0) earlier = middle else later = middle
            }
            return (at - later).coerceAtLeast(0) / DAY_MS.toDouble()
        }
        later = earlier
    }
    return lunarElongation(at) * 29.53059 / 360.0
}

internal fun japaneseTideName(elongation: Double): String = when (val degrees = normalizedDegrees(elongation)) {
    in 103.0..<115.0, in 283.0..<295.0 -> "長潮"
    in 115.0..<127.0, in 295.0..<307.0 -> "若潮"
    in 67.0..<103.0, in 247.0..<283.0 -> "小潮"
    in 163.0..<211.0 -> "大潮"
    else -> if (degrees >= 343.0 || degrees < 31.0) "大潮" else "中潮"
}

private fun weatherCoordinate(degrees: Double): Double = kotlin.math.round(degrees * 100) / 100
