package dev.anglersroute

import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.LruCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.roundToInt
import kotlin.math.tan

private const val GSI_TILE_SIZE = 256
private const val GSI_MAX_VISIBLE = 12
private const val GSI_MAX_BYTES = 512 * 1024

internal data class GsiTileId(val zoom: Int, val x: Int, val y: Int)

internal data class GsiTilePosition(
    val id: GsiTileId,
    val left: Double,
    val top: Double,
    val right: Double,
    val bottom: Double,
)

internal data class GsiViewport(
    val size: Size,
    val west: Double,
    val north: Double,
    val pixelsPerDegree: Double,
) {
    fun tiles(): List<GsiTilePosition> {
        if (size.width <= 0f || size.height <= 0f || !pixelsPerDegree.isFinite() ||
            pixelsPerDegree <= 0.0 || !west.isFinite() || !north.isFinite()
        ) return emptyList()
        val east = west + size.width / pixelsPerDegree
        val south = north - size.height / pixelsPerDegree
        val idealZoom = log2(pixelsPerDegree * 360.0 / GSI_TILE_SIZE).roundToInt().coerceIn(2, 18)
        for (zoom in idealZoom downTo 2) {
            val count = 1 shl zoom
            val span = 360.0 / count
            val left = floor((west + 180.0) / span).toInt()
            val right = floor((east + 180.0) / span).toInt()
            val top = floor((180.0 - north) / span).toInt().coerceAtLeast(0)
            val bottom = floor((180.0 - south) / span).toInt().coerceAtMost(count - 1)
            if (top > bottom) return emptyList()
            if ((right - left + 1L) * (bottom - top + 1L) > GSI_MAX_VISIBLE) continue
            return buildList {
                for (y in top..bottom) for (x in left..right) {
                    val tileWest = x * span - 180.0
                    val tileNorth = 180.0 - y * span
                    add(
                        GsiTilePosition(
                            GsiTileId(zoom, ((x % count) + count) % count, y),
                            (tileWest - west) * pixelsPerDegree,
                            (north - tileNorth) * pixelsPerDegree,
                            (tileWest + span - west) * pixelsPerDegree,
                            (north - (tileNorth - span)) * pixelsPerDegree,
                        ),
                    )
                }
            }
        }
        return emptyList()
    }
}

internal fun mercatorNorth(latitude: Double): Double =
    Math.toDegrees(ln(tan(PI / 4 + Math.toRadians(latitude.coerceIn(-85.05112878, 85.05112878)) / 2)))

internal class GsiTileCache {
    private val bitmaps = LruCache<GsiTileId, ImageBitmap>(24)
    private val downloads = Semaphore(3)

    suspend fun load(id: GsiTileId): ImageBitmap? = downloads.withPermit {
        withContext(Dispatchers.IO) {
            bitmaps.get(id) ?: downloadGsiTile(id)?.also { bitmaps.put(id, it) }
        }
    }
}

private fun downloadGsiTile(id: GsiTileId): ImageBitmap? {
    val url = URL("https://cyberjapandata.gsi.go.jp/xyz/std/${id.zoom}/${id.x}/${id.y}.png")
    val connection = try {
        url.openConnection() as HttpsURLConnection
    } catch (_: IOException) {
        return null
    } catch (_: SecurityException) {
        return null
    }
    return try {
        val deadline = SystemClock.elapsedRealtime() + 7_500L
        connection.connectTimeout = 2_500
        connection.readTimeout = 2_500
        connection.instanceFollowRedirects = false
        if (connection.responseCode != 200) return null
        val image = connection.inputStream.use { input ->
            val output = ByteArrayOutputStream()
            val chunk = ByteArray(8192)
            while (true) {
                if (SystemClock.elapsedRealtime() > deadline) return null
                val size = input.read(chunk)
                if (size < 0) break
                if (output.size() + size > GSI_MAX_BYTES) return null
                output.write(chunk, 0, size)
            }
            output.toByteArray()
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(image, 0, image.size, bounds)
        if (bounds.outWidth != GSI_TILE_SIZE || bounds.outHeight != GSI_TILE_SIZE) return null
        BitmapFactory.decodeByteArray(image, 0, image.size)?.asImageBitmap()
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    } finally {
        connection.disconnect()
    }
}
