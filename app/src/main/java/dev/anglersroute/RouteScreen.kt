package dev.anglersroute

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val RouteBlue = Color(0xFF1C529D)
private val RouteInk = Color(0xFF162635)
private val RouteMuted = Color(0xFF40586A)
private val RouteBorder = Color(0xFFB1C4CC)
private val RouteGreen = Color(0xFF22634F)
private val RouteRed = Color(0xFF8C4527)
private val RoutePurple = Color(0xFF564781)
private val RouteMapBackground = Color(0xFFEBF3EF)
private val RoutePanelBackground = Color(0xFFF4F7FA)
private val RouteShape = RoundedCornerShape(12.dp)
private const val POSITION_WINDOW_MS = 5_000L
private const val TIDE_GRAPH_GAP_MS = 90 * 60_000L

private data class RouteTimeRange(val start: Long, val end: Long) {
    fun fraction(at: Long): Float =
        ((at - start).toDouble() / (end - start)).toFloat().coerceIn(0f, 1f)

    fun at(fraction: Float): Long =
        start + ((end - start) * fraction.coerceIn(0f, 1f).toDouble()).roundToLong()
}

private enum class RoutePinKind { CATCH, PARKING, PARKING_CANDIDATE, NOTE }

private data class RoutePin(
    val kind: RoutePinKind,
    val at: Long?,
    val coordinate: Coordinate,
    val catch: Catch? = null,
)

private data class GsiTileLoad(
    val bitmaps: Map<GsiTileId, ImageBitmap> = emptyMap(),
    val complete: Boolean = false,
)

private data class RouteGraphPoint(val at: Long, val value: Double, val breakBefore: Boolean = false)

@Composable
fun RouteScreen(
    trip: Trip,
    points: List<TrackPoint>,
    catches: List<Catch>,
    parking: List<ParkingCandidate>,
    notes: List<PointNote>,
    conditions: CatchConditions?,
    onOpenCatch: (Long) -> Unit,
    onSaveParking: (ParkingCandidate) -> Unit,
    onSaveNote: (PointNote) -> Boolean,
    onDeleteNote: (PointNote) -> Unit,
    onDelete: () -> Unit,
    onBack: () -> Unit,
) {
    val track = remember(points) { points.sortedBy(TrackPoint::at).distinctBy(TrackPoint::at) }
    val tide = remember(conditions) {
        conditions?.tide.orEmpty().filter { it.heightCm.isFinite() }.sortedBy(TidePoint::at).distinctBy(TidePoint::at)
    }
    val range = remember(trip, track) {
        val latest = track.lastOrNull()?.at ?: trip.startedAt
        RouteTimeRange(trip.startedAt, max(trip.startedAt + 1L, trip.endedAt ?: latest))
    }
    var selectedAt by rememberSaveable(trip.id, range.start, range.end) {
        mutableLongStateOf(track.firstOrNull()?.at?.coerceIn(range.start, range.end) ?: range.start)
    }
    var parkingEdit by remember(trip.id) { mutableStateOf<ParkingCandidate?>(null) }
    var notePoint by remember(trip.id) { mutableStateOf<PointNote?>(null) }
    val selectedPoint = remember(track, selectedAt) { recordedPositionAt(track, selectedAt) }
    val activeParking = parking.filterNot(ParkingCandidate::rejected)
    val pins = remember(catches, activeParking, notes) {
        catches.mapNotNull { item ->
            item.coordinate?.let { RoutePin(RoutePinKind.CATCH, item.at, it, item) }
        } + activeParking.map { item ->
            RoutePin(
                if (item.confirmed) RoutePinKind.PARKING else RoutePinKind.PARKING_CANDIDATE,
                item.at,
                item.coordinate,
            )
        } + notes.map { RoutePin(RoutePinKind.NOTE, it.at, it.coordinate) }
    }

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            RouteButton("‹ 戻る", onBack)
            if (trip.endedAt != null) RecordMenu("行動記録", null,
                "移動経路・駐車場所・地点メモを削除します。釣果と写真は残ります。釣果がない場合は、日誌の釣行も削除します。",
                onDelete)
        }
        RouteText("行動記録", 26, strong = true)
        RouteText(
            "${trip.place.ifBlank { "場所不明" }} · ${routeDateTime(trip.startedAt, "M月d日 HH:mm")}–" +
                (trip.endedAt?.let { routeDateTime(it) } ?: "記録中"),
            color = RouteMuted,
        )

        RouteText("移動経路", 19, strong = true)
        if (track.isEmpty() && pins.isEmpty()) {
            RouteText("保存された位置はありません。", color = RouteMuted)
        } else {
            RouteMap(track, pins, selectedPoint, onOpenCatch) { pin ->
                pin.at?.let { selectedAt = it.coerceIn(range.start, range.end) }
            }
            RouteText("━━ 車　┄┄ 徒歩　··· 未判定　空白＝測位欠落", 13, color = RouteMuted)
            RouteText("● 釣果　■ 駐車場所　□ 駐車候補　◆ メモ", 13, color = RouteMuted)
        }

        RouteText("タイムライン", 19, strong = true)
        if (conditions != null) {
            conditions.moonAge?.value?.takeIf(String::isNotBlank)?.let { RouteText("月齢 $it", 13, color = RouteMuted) }
            conditions.tideName?.value?.takeIf(String::isNotBlank)?.let { RouteText("潮名 $it", 13, color = RouteMuted) }
            if (tide.isNotEmpty()) {
                RouteText("潮位 · ${tideKindLabel(conditions.tideKind)}${conditions.tideSource.takeIf(String::isNotBlank)?.let { " · $it" }.orEmpty()}", 13, color = RouteMuted)
            }
        }
        RouteTimeline(range, selectedAt, track, tide, catches, onOpenCatch, onSelect = { selectedAt = it })
        val nearestTide = remember(tide, selectedAt) { tide.minByOrNull { abs(it.at - selectedAt) } }
            ?.takeIf { abs(it.at - selectedAt) <= TIDE_GRAPH_GAP_MS / 2 }
        val speed = selectedPoint?.speedMps?.takeIf { it.isFinite() && it >= 0 }
        RouteText(
            "選択 ${routeDateTime(selectedAt)} · " +
                (speed?.let { "${oneDecimal(it * 3.6)} km/h" } ?: "速度不明") +
                " · " + (nearestTide?.let { "${oneDecimal(it.heightCm)} cm (${routeDateTime(it.at)})" } ?: "潮位未取得"),
            strong = true,
        )
        RouteText(
            selectedPoint?.let { "地図には ${routeDateTime(it.at)} の実測位置を表示" }
                ?: "この時刻に表示できる実測位置はありません。",
            13,
            color = RouteMuted,
        )

        val timedItems = remember(track, catches, activeParking, notes, range) {
            (track.map(TrackPoint::at) + catches.mapNotNull(Catch::at) +
                activeParking.map(ParkingCandidate::at) + notes.map(PointNote::at))
                .filter { it in range.start..range.end }.distinct().sorted()
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val previous = timedItems.lastOrNull { it < selectedAt }
            val next = timedItems.firstOrNull { it > selectedAt }
            RouteButton("前の記録", { previous?.let { selectedAt = it } }, enabled = previous != null)
            RouteButton("次の記録", { next?.let { selectedAt = it } }, enabled = next != null)
        }
        if (selectedPoint != null) {
            RouteButton("この実測位置にメモ", {
                notePoint = PointNote(at = selectedPoint.at, coordinate = selectedPoint.coordinate, text = "")
            }, primary = true)
            if (activeParking.none { it.at == selectedPoint.at }) {
                RouteButton("この実測位置を駐車場所として保存", {
                    parkingEdit = ParkingCandidate(selectedPoint.at, selectedPoint.coordinate)
                })
            }
        }

        if (activeParking.isNotEmpty()) {
            RouteText("駐車場所", 19, strong = true)
            activeParking.forEach { item ->
                RouteButton("${routeDateTime(item.at)} · ${if (item.confirmed) "駐車場所を訂正" else "駐車候補を確認"}", {
                    parkingEdit = item
                })
            }
        }
        if (notes.isNotEmpty()) {
            RouteText("位置メモ", 19, strong = true)
            notes.sortedBy(PointNote::at).forEach { note ->
                RouteButton("${routeDateTime(note.at)} · ${note.text}", {
                    selectedAt = note.at.coerceIn(range.start, range.end)
                    notePoint = note
                })
            }
        }
        if (catches.isNotEmpty()) {
            RouteText("釣果", 19, strong = true)
            catches.forEach { item ->
                RouteButton(item.species.ifBlank { "釣果を開く" }, { onOpenCatch(item.id) })
            }
        }
    }
    parkingEdit?.let { edit ->
        ParkingDialog(
            edit,
            selectedPoint,
            onSave = {
                onSaveParking(it)
                parkingEdit = null
            },
            onDismiss = { parkingEdit = null },
        )
    }
    notePoint?.let { point ->
        PointNoteDialog(
            point,
            onSave = { note ->
                val saved = onSaveNote(note)
                if (saved) notePoint = null
                saved
            },
            onDelete = { onDeleteNote(point); notePoint = null },
            onDismiss = { notePoint = null },
        )
    }
}

internal fun recordedPositionAt(points: List<TrackPoint>, at: Long): TrackPoint? {
    val index = points.binarySearchBy(at, selector = TrackPoint::at)
    if (index >= 0) return points[index]
    val nextIndex = -index - 1
    val previous = points.getOrNull(nextIndex - 1) ?: return null
    val next = points.getOrNull(nextIndex) ?: return null
    if (!routeContinuous(previous, next)) return null
    val nearest = if (at - previous.at <= next.at - at) previous else next
    return nearest.takeIf { abs(at - it.at) <= POSITION_WINDOW_MS }
}

private fun routeContinuous(previous: TrackPoint, current: TrackPoint): Boolean =
    current.at > previous.at && !current.breakBefore && !hasRouteGap(previous.at, current.at)

private fun routeDateTime(at: Long, pattern: String = "HH:mm"): String =
    SimpleDateFormat(pattern, Locale.JAPAN).apply { timeZone = TimeZone.getTimeZone("Asia/Tokyo") }.format(Date(at))

private fun oneDecimal(value: Double): String = String.format(Locale.JAPAN, "%.1f", value)

private fun tideKindLabel(kind: DataKind): String = when (kind) {
    DataKind.OBSERVED -> "観測"
    DataKind.FORECAST -> "予測"
    DataKind.MODELLED -> "モデル"
    DataKind.MANUAL -> "手入力"
    DataKind.CALCULATED -> "算出値"
    DataKind.UNAVAILABLE -> "未取得"
    DataKind.OUTSIDE_COVERAGE -> "対象外"
}

@Composable
private fun RouteText(text: String, size: Int = 15, strong: Boolean = false, color: Color = RouteInk) {
    BasicText(text, style = TextStyle(color = color, fontSize = size.sp, fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Normal, lineHeight = (size + 5).sp))
}

@Composable
private fun RouteButton(
    text: String,
    onClick: () -> Unit,
    primary: Boolean = false,
    enabled: Boolean = true,
) {
    val background = if (primary) RouteBlue else RoutePanelBackground
    val foreground = when {
        !enabled -> RouteMuted
        primary -> Color.White
        else -> RouteBlue
    }
    Box(
        Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).clip(RouteShape)
            .background(if (enabled) background else Color(0xFFEAF0F2))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) { RouteText(text, strong = true, color = foreground) }
}

private data class RouteProjection(
    val anchor: Coordinate,
    val west: Double,
    val east: Double,
    val south: Double,
    val north: Double,
) {
    fun viewport(canvas: Size, zoom: Float, pan: Offset, inset: Float): GsiViewport {
        val width = (canvas.width - 2 * inset).coerceAtLeast(1f)
        val height = (canvas.height - 2 * inset).coerceAtLeast(1f)
        val scale = min(width / (east - west), height / (north - south)) * zoom
        return GsiViewport(
            canvas,
            anchor.longitude + (west + east) / 2 - (canvas.width / 2f + pan.x) / scale,
            (south + north) / 2 + (canvas.height / 2f + pan.y) / scale,
            scale,
        )
    }

    fun project(point: Coordinate, viewport: GsiViewport): Offset {
        val longitude = anchor.longitude + routeLongitudeDelta(point.longitude, anchor.longitude)
        return Offset(
            ((longitude - viewport.west) * viewport.pixelsPerDegree).toFloat(),
            ((viewport.north - mercatorNorth(point.latitude)) * viewport.pixelsPerDegree).toFloat(),
        )
    }
}

private fun routeLongitudeDelta(longitude: Double, anchor: Double): Double =
    (longitude - anchor + 540.0) % 360.0 - 180.0

private fun routeProjection(coordinates: List<Coordinate>): RouteProjection {
    val anchor = coordinates.first()
    val latitudes = coordinates.map { mercatorNorth(it.latitude) }
    val xs = coordinates.map { routeLongitudeDelta(it.longitude, anchor.longitude) }
    val west = xs.minOrNull()!!
    val east = xs.maxOrNull()!!
    val south = latitudes.minOrNull()!!
    val north = latitudes.maxOrNull()!!
    val minSpan = 0.00025
    val widthExtra = (minSpan - (east - west)).coerceAtLeast(0.0) / 2
    val heightExtra = (minSpan - (north - south)).coerceAtLeast(0.0) / 2
    return RouteProjection(anchor, west - widthExtra, east + widthExtra, south - heightExtra, north + heightExtra)
}

private data class RouteLeg(val motion: Motion, val coordinates: MutableList<Coordinate>)

private fun routeLegs(track: List<TrackPoint>): List<RouteLeg> = buildList {
    var lastLeg: RouteLeg? = null
    track.zipWithNext().forEach { (previous, next) ->
        if (!routeContinuous(previous, next)) {
            lastLeg = null
        } else {
            val from = classifyMotion(previous)
            val motion = if (from == classifyMotion(next)) from else Motion.UNKNOWN
            val current = lastLeg
            if (current?.motion == motion) {
                current.coordinates.add(next.coordinate)
            } else {
                val leg = RouteLeg(motion, mutableListOf(previous.coordinate, next.coordinate))
                add(leg)
                lastLeg = leg
            }
        }
    }
}

private data class RoutePhotoGroup(val center: Offset, val catches: MutableList<Catch>)

private fun routePhotoGroups(anchors: List<Pair<Catch, Offset>>, panel: Size, touch: Float): List<RoutePhotoGroup> {
    val half = touch / 2
    val maxX = (panel.width - half).coerceAtLeast(half)
    val maxY = (panel.height - half).coerceAtLeast(half)
    return buildList {
        anchors.forEach { (item, anchor) ->
            val center = Offset(anchor.x.coerceIn(half, maxX), anchor.y.coerceIn(half, maxY))
            val overlap = firstOrNull { abs(it.center.x - center.x) < touch && abs(it.center.y - center.y) < touch }
            if (overlap == null) add(RoutePhotoGroup(center, mutableListOf(item))) else overlap.catches.add(item)
        }
    }
}

@Composable
private fun RoutePhotoCallouts(anchors: List<Pair<Catch, Offset>>, panel: Size, onOpen: (Long) -> Unit) {
    var chooser by remember { mutableStateOf<List<Catch>>(emptyList()) }
    val touch = with(LocalDensity.current) { 48.dp.roundToPx() }
    val groups = remember(anchors, panel, touch) { routePhotoGroups(anchors, panel, touch.toFloat()) }
    val shape = RoundedCornerShape(7.dp)
    groups.forEach { group ->
        val item = group.catches.first()
        val count = group.catches.size
        Box(
            Modifier.offset {
                IntOffset((group.center.x - touch / 2f).roundToInt(), (group.center.y - touch / 2f).roundToInt())
            }.size(48.dp).clickable(role = Role.Button) {
                if (count == 1) onOpen(item.id) else chooser = group.catches.toList()
            },
            contentAlignment = Alignment.Center,
        ) {
            CatchPhoto(
                item.photo,
                if (count == 1) "${item.species.ifBlank { "釣果" }}の写真を開く" else "釣果 $count 件を表示",
                Modifier.size(36.dp).clip(shape).background(RoutePanelBackground).border(2.dp, Color.White, shape),
                maxDimension = 128,
            )
            if (count > 1) {
                Box(
                    Modifier.align(Alignment.BottomEnd).background(RouteBlue, shape)
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                ) {
                    RouteText(count.toString(), 12, strong = true, color = Color.White)
                }
            }
        }
    }
    if (chooser.isNotEmpty()) {
        RouteDialog("釣果を選ぶ", { chooser = emptyList() }) {
            chooser.forEach { item ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(shape)
                        .clickable(role = Role.Button) {
                            chooser = emptyList()
                            onOpen(item.id)
                        }.padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CatchPhoto(item.photo, "釣果の写真", Modifier.size(40.dp).clip(shape), maxDimension = 128)
                    RouteText(listOfNotNull(item.species.ifBlank { "釣果" }, item.at?.let { routeDateTime(it) }).joinToString(" · "))
                }
            }
            RouteButton("閉じる", { chooser = emptyList() })
        }
    }
}

@Composable
private fun RouteMap(
    track: List<TrackPoint>,
    pins: List<RoutePin>,
    selected: TrackPoint?,
    onOpenCatch: (Long) -> Unit,
    onPin: (RoutePin) -> Unit,
) {
    val projection = remember(track, pins) { routeProjection(track.map(TrackPoint::coordinate) + pins.map(RoutePin::coordinate)) }
    val legs = remember(track) { routeLegs(track) }
    val isolated = remember(track) {
        track.filterIndexed { index, point ->
            val previous = track.getOrNull(index - 1)
            val next = track.getOrNull(index + 1)
            (previous == null || !routeContinuous(previous, point)) && (next == null || !routeContinuous(point, next))
        }
    }
    var zoom by remember(projection) { mutableFloatStateOf(1f) }
    var pan by remember(projection) { mutableStateOf(Offset.Zero) }
    val onPinState = rememberUpdatedState(onPin)
    val onOpenCatchState = rememberUpdatedState(onOpenCatch)
    val uriHandler = LocalUriHandler.current
    val tileCache = remember { GsiTileCache() }
    var backgroundEnabled by remember { mutableStateOf(false) }
    var showBackgroundConsent by remember { mutableStateOf(false) }
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(250.dp).clip(RouteShape)
            .background(RouteMapBackground).border(1.dp, RouteBorder, RouteShape),
    ) {
        val panel = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
        val inset = with(LocalDensity.current) { 25.dp.toPx() }
        val viewport = projection.viewport(panel, zoom, pan, inset)
        val visibleTiles = if (backgroundEnabled) viewport.tiles() else emptyList()
        val tileIds = visibleTiles.map(GsiTilePosition::id).distinct()
        var tileLoad by remember { mutableStateOf(GsiTileLoad()) }
        LaunchedEffect(backgroundEnabled, tileIds) {
            tileLoad = GsiTileLoad()
            if (backgroundEnabled) {
                delay(350)
                coroutineScope {
                    tileIds.forEach { id ->
                        launch {
                            tileCache.load(id)?.let { bitmap ->
                                tileLoad = GsiTileLoad(bitmaps = tileLoad.bitmaps + (id to bitmap))
                            }
                        }
                    }
                }
                tileLoad = tileLoad.copy(complete = true)
            }
        }
        Canvas(
            Modifier.matchParentSize()
                .semantics { contentDescription = "経路図。北が上。拡大・移動できます。" }
                .pointerInput(projection) {
                    detectTransformGestures { centroid, movement, scale, _ ->
                        val newZoom = (zoom * scale).coerceIn(1f, 12f)
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val ratio = newZoom / zoom
                        val moved = (pan + center - centroid) * ratio + centroid - center + movement
                        pan = Offset(
                            moved.x.coerceIn(-size.width * newZoom, size.width * newZoom),
                            moved.y.coerceIn(-size.height * newZoom, size.height * newZoom),
                        )
                        zoom = newZoom
                    }
                }
                .pointerInput(projection, pins) {
                    detectTapGestures { tap ->
                        val canvas = Size(size.width.toFloat(), size.height.toFloat())
                        val currentViewport = projection.viewport(canvas, zoom, pan, 25.dp.toPx())
                        val closest = pins.minByOrNull {
                            (projection.project(it.coordinate, currentViewport) - tap).getDistance()
                        }
                        if (closest != null &&
                            (projection.project(closest.coordinate, currentViewport) - tap).getDistance() <= 24.dp.toPx()
                        ) {
                            closest.catch?.let { onOpenCatchState.value(it.id) } ?: onPinState.value(closest)
                        }
                    }
                },
        ) {
            fun position(value: Coordinate) = projection.project(value, viewport)
            val grid = Color(0xFFD3E1D9)
            for (index in 1..3) {
                val x = size.width * index / 4f
                val y = size.height * index / 4f
                drawLine(grid, Offset(x, 0f), Offset(x, size.height))
                drawLine(grid, Offset(0f, y), Offset(size.width, y))
            }
            visibleTiles.forEach { tile ->
                val bitmap = tileLoad.bitmaps[tile.id] ?: return@forEach
                val left = tile.left.roundToInt()
                val top = tile.top.roundToInt()
                drawImage(
                    image = bitmap,
                    dstOffset = IntOffset(left, top),
                    dstSize = IntSize((tile.right.roundToInt() - left).coerceAtLeast(1), (tile.bottom.roundToInt() - top).coerceAtLeast(1)),
                )
            }
            val footDash = PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 4.dp.toPx()))
            val unknownDots = PathEffect.dashPathEffect(floatArrayOf(1.dp.toPx(), 5.dp.toPx()))
            legs.forEach { leg ->
                val path = Path()
                leg.coordinates.forEachIndexed { index, coordinate ->
                    val point = position(coordinate)
                    if (index == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
                }
                val (color, dash) = when (leg.motion) {
                    Motion.CAR -> RouteBlue to null
                    Motion.FOOT -> RouteGreen to footDash
                    Motion.UNKNOWN -> RouteMuted to unknownDots
                }
                drawPath(path, Color.White, style = Stroke(6.dp.toPx(), cap = StrokeCap.Round))
                drawPath(path, color, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, pathEffect = dash))
            }
            isolated.forEach { drawCircle(RouteMuted, 3.dp.toPx(), position(it.coordinate)) }
            pins.forEach { pin ->
                val point = position(pin.coordinate)
                val radius = 7.dp.toPx()
                drawCircle(Color.White, 10.dp.toPx(), point)
                when (pin.kind) {
                    RoutePinKind.CATCH -> drawCircle(RouteRed, radius, point)
                    RoutePinKind.PARKING -> drawRect(RouteBlue, point - Offset(radius, radius), Size(radius * 2, radius * 2))
                    RoutePinKind.PARKING_CANDIDATE -> {
                        drawRect(RouteBlue, point - Offset(radius, radius), Size(radius * 2, radius * 2))
                        val inner = 4.dp.toPx()
                        drawRect(Color.White, point - Offset(inner, inner), Size(inner * 2, inner * 2))
                    }
                    RoutePinKind.NOTE -> {
                        val diamond = Path().apply {
                            moveTo(point.x, point.y - radius)
                            lineTo(point.x + radius, point.y)
                            lineTo(point.x, point.y + radius)
                            lineTo(point.x - radius, point.y)
                            close()
                        }
                        drawPath(diamond, RoutePurple)
                    }
                }
            }
            selected?.let {
                val point = position(it.coordinate)
                drawCircle(Color.White, 6.dp.toPx(), point)
                drawCircle(RouteBlue, 5.dp.toPx(), point, style = Stroke(2.dp.toPx()))
            }
        }
        if (backgroundEnabled && tileLoad.complete && tileLoad.bitmaps.isEmpty()) {
            Box(Modifier.align(Alignment.TopStart).padding(8.dp).background(RoutePanelBackground, RouteShape).padding(6.dp)) {
                RouteText("背景地図を取得できません", 13, color = RouteMuted)
            }
        }
        val calloutOffset = with(LocalDensity.current) { 29.dp.toPx() }
        val anchors = pins.mapNotNull { pin ->
            val item = pin.catch ?: return@mapNotNull null
            val point = projection.project(pin.coordinate, viewport)
            if (point.x in 0f..panel.width && point.y in 0f..panel.height) {
                item to (point - Offset(0f, calloutOffset))
            } else {
                null
            }
        }
        RoutePhotoCallouts(anchors, panel, onOpenCatch)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        RouteText("経路図 · 北が上", 13, color = RouteMuted)
        RouteButton("全体表示", {
            zoom = 1f
            pan = Offset.Zero
        })
    }
    RouteButton(if (backgroundEnabled) "背景地図をオフ" else "背景地図を取得", {
        if (backgroundEnabled) backgroundEnabled = false else showBackgroundConsent = true
    })
    if (backgroundEnabled) {
        RouteButton("出典：国土地理院（標準地図）", {
            uriHandler.openUri("https://maps.gsi.go.jp/development/ichiran.html")
        })
    }
    if (showBackgroundConsent) {
        RouteDialog("背景地図を取得", { showBackgroundConsent = false }) {
            RouteText("表示中の地図範囲に対応するタイル番号が、国土地理院に送信されます。")
            RouteButton("取得する", {
                showBackgroundConsent = false
                backgroundEnabled = true
            }, primary = true)
            RouteButton("取り消し", { showBackgroundConsent = false })
        }
    }
}

@Composable
private fun RouteTimeline(
    range: RouteTimeRange,
    selectedAt: Long,
    points: List<TrackPoint>,
    tide: List<TidePoint>,
    catches: List<Catch>,
    onOpenCatch: (Long) -> Unit,
    onSelect: (Long) -> Unit,
) {
    val speed = remember(points) {
        points.mapIndexedNotNull { index, point ->
            point.speedMps?.takeIf { it.isFinite() && it >= 0 }?.let {
                val previous = points.getOrNull(index - 1)
                RouteGraphPoint(point.at, it * 3.6, previous == null || previous.speedMps?.let { speed -> speed.isFinite() && speed >= 0 } != true || !routeContinuous(previous, point))
            }
        }
    }
    val tideGraph = remember(tide) {
        tide.mapIndexedNotNull { index, point ->
            point.heightCm.takeIf(Double::isFinite)?.let {
                val previous = tide.getOrNull(index - 1)
                RouteGraphPoint(point.at, it, previous == null || point.at - previous.at > TIDE_GRAPH_GAP_MS)
            }
        }
    }
    val speedHigh = max(5.0, speed.maxOfOrNull(RouteGraphPoint::value) ?: 0.0)
    val tideLow = tideGraph.minOfOrNull(RouteGraphPoint::value) ?: 0.0
    val tideHigh = max(tideLow + 1, tideGraph.maxOfOrNull(RouteGraphPoint::value) ?: 1.0)
    val inRangeCatches = remember(catches, range) {
        catches.filter { it.at?.let { at -> at in range.start..range.end } == true }.sortedBy(Catch::at)
    }
    val onSelectState = rememberUpdatedState(onSelect)
    val scrubberModifier = Modifier.fillMaxWidth().height(48.dp)
        .semantics {
            contentDescription = "選択時刻"
            stateDescription = routeDateTime(selectedAt)
            progressBarRangeInfo = ProgressBarRangeInfo(range.fraction(selectedAt), 0f..1f)
            setProgress {
                onSelectState.value(range.at(it))
                true
            }
        }
        .routeTimelineGestures(range) { onSelectState.value(it) }

    if (speed.isEmpty() && tideGraph.isEmpty()) {
        RouteText("速度・潮位のデータはありません。", color = RouteMuted)
    }
    if (speed.isNotEmpty() || tideGraph.isNotEmpty() || inRangeCatches.isNotEmpty()) {
        BoxWithConstraints(
            Modifier.fillMaxWidth().height(if (inRangeCatches.isEmpty()) 135.dp else 166.dp)
                .clip(RouteShape).background(RoutePanelBackground),
        ) {
            val panel = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
            val hasCatchPhotos = inRangeCatches.isNotEmpty()
            Canvas(
                Modifier.matchParentSize()
                    .semantics { contentDescription = "速度と潮位の時系列グラフ" }
                    .routeTimelineGestures(range) { onSelectState.value(it) },
            ) {
                val horizontalInset = 12.dp.toPx()
                val top = (if (hasCatchPhotos) 62.dp else 12.dp).toPx()
                val bottom = size.height - 12.dp.toPx()
                val chartWidth = (size.width - horizontalInset * 2).coerceAtLeast(1f)
                val chartHeight = (bottom - top).coerceAtLeast(1f)
                fun x(at: Long) = horizontalInset + chartWidth * ((at - range.start).toDouble() / (range.end - range.start)).toFloat()
                for (index in 0..4) {
                    val y = top + chartHeight * index / 4f
                    drawLine(RouteBorder, Offset(horizontalInset, y), Offset(size.width - horizontalInset, y))
                }
                fun drawSeries(
                    samples: List<RouteGraphPoint>,
                    minimum: Double,
                    maximum: Double,
                    color: Color,
                    dash: PathEffect? = null,
                ) {
                    fun point(sample: RouteGraphPoint): Offset =
                        Offset(x(sample.at), bottom - chartHeight * ((sample.value - minimum) / (maximum - minimum)).toFloat())
                    val path = Path()
                    val pointsInWindow = samples.zipWithNext().filter { (a, b) ->
                        a.at <= range.end && b.at >= range.start && !b.breakBefore
                    }
                    pointsInWindow.forEach { (a, b) ->
                        val first = point(a)
                        val second = point(b)
                        path.moveTo(first.x, first.y)
                        path.lineTo(second.x, second.y)
                    }
                    drawPath(path, color, style = Stroke(2.dp.toPx(), pathEffect = dash))
                    if (dash == null) {
                        samples.filter { it.at in range.start..range.end }.forEach { drawCircle(color, 2.dp.toPx(), point(it)) }
                    }
                }
                clipRect(horizontalInset, top, size.width - horizontalInset, bottom) {
                    drawSeries(speed, 0.0, speedHigh, RouteBlue)
                    drawSeries(tideGraph, tideLow, tideHigh, RouteGreen, PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))
                    val cursor = x(selectedAt)
                    drawLine(RouteInk, Offset(cursor, top), Offset(cursor, bottom), 1.dp.toPx())
                }
                inRangeCatches.forEach { item ->
                    val markerX = x(requireNotNull(item.at))
                    drawCircle(RouteRed, 3.dp.toPx(), Offset(markerX, top))
                    drawLine(RouteRed, Offset(markerX, top - 10.dp.toPx()), Offset(markerX, top), 1.dp.toPx())
                }
            }
            val anchors = with(LocalDensity.current) {
                val inset = 12.dp.toPx()
                val width = (panel.width - inset * 2).coerceAtLeast(1f)
                val y = 27.dp.toPx()
                inRangeCatches.map { item ->
                    item to Offset(inset + width * range.fraction(requireNotNull(item.at)), y)
                }
            }
            RoutePhotoCallouts(anchors, panel, onOpenCatch)
        }
        val speedLabel = if (speed.isEmpty()) "速度未取得" else "━━ 速度 0–${oneDecimal(speedHigh)} km/h"
        val tideLabel = if (tideGraph.isEmpty()) "潮位未取得"
            else "┄┄ 潮位 ${oneDecimal(tideLow)}–${oneDecimal(tideHigh)} cm"
        RouteText("$speedLabel　$tideLabel　● 釣果", 13, color = RouteMuted)
    }
    Canvas(scrubberModifier) {
        val inset = 12.dp.toPx()
        val width = (size.width - inset * 2).coerceAtLeast(1f)
        val y = size.height / 2f
        val x = inset + range.fraction(selectedAt) * width
        drawLine(RouteBorder, Offset(inset, y), Offset(size.width - inset, y), 3.dp.toPx(), StrokeCap.Round)
        inRangeCatches.forEach { item ->
            drawCircle(RouteRed, 4.dp.toPx(), Offset(inset + range.fraction(requireNotNull(item.at)) * width, y))
        }
        drawCircle(Color.White, 10.dp.toPx(), Offset(x, y))
        drawCircle(RouteBlue, 8.dp.toPx(), Offset(x, y))
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        RouteText(routeDateTime(range.start), 13, color = RouteMuted)
        RouteText(routeDateTime(range.end), 13, color = RouteMuted)
    }
}

private fun Modifier.routeTimelineGestures(range: RouteTimeRange, onSelect: (Long) -> Unit): Modifier =
    pointerInput(range) {
        detectTapGestures { tap ->
            val inset = 12.dp.toPx()
            onSelect(range.at((tap.x - inset) / (size.width - 2 * inset).coerceAtLeast(1f)))
        }
    }.pointerInput(range) {
        detectHorizontalDragGestures { change, _ ->
            val inset = 12.dp.toPx()
            onSelect(range.at((change.position.x - inset) / (size.width - 2 * inset).coerceAtLeast(1f)))
            change.consume()
        }
    }

@Composable
private fun ParkingDialog(
    candidate: ParkingCandidate,
    selected: TrackPoint?,
    onSave: (ParkingCandidate) -> Unit,
    onDismiss: () -> Unit,
) {
    RouteDialog(if (candidate.confirmed) "駐車場所を訂正" else "駐車候補を確認", onDismiss) {
        RouteText("${routeDateTime(candidate.at)} の駐車${if (candidate.confirmed) "場所" else "候補"}")
        if (!candidate.confirmed) {
            RouteButton("駐車場所として確定", { onSave(candidate.copy(confirmed = true, rejected = false)) }, primary = true)
        }
        if (selected != null && selected.coordinate != candidate.coordinate) {
            RouteButton("${routeDateTime(selected.at)} の実測位置に変更", {
                onSave(candidate.copy(coordinate = selected.coordinate, confirmed = true, rejected = false))
            })
        }
        if (candidate.confirmed && (selected == null || selected.coordinate == candidate.coordinate)) {
            RouteText("変更するときは、タイムラインで別の実測位置を選んでください。", 13, color = RouteMuted)
        }
        RouteButton("駐車ではない", { onSave(candidate.copy(confirmed = false, rejected = true)) })
        RouteButton("取り消し", onDismiss)
    }
}

@Composable
private fun PointNoteDialog(point: PointNote, onSave: (PointNote) -> Boolean, onDelete: () -> Unit, onDismiss: () -> Unit) {
    var editing by rememberSaveable(point.id, point.at) { mutableStateOf(point.id == 0L) }
    var text by rememberSaveable(point.id, point.at) { mutableStateOf(point.text) }
    var failed by rememberSaveable(point.id, point.at) { mutableStateOf(false) }
    val title = when {
        point.id == 0L -> "地点メモを追加"
        editing -> "地点メモを編集"
        else -> "地点メモ"
    }
    RouteDialog(title, onDismiss, titleAction = {
        if (!editing) RecordMenu("地点メモ", { editing = true }, "この地点のメモを削除します。", onDelete)
    }) {
        RouteText("${routeDateTime(point.at)} の実測位置")
        if (!editing) {
            RouteText(point.text)
            RouteButton("閉じる", onDismiss)
            return@RouteDialog
        }
        BasicTextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).border(1.dp, RouteBorder, RouteShape)
                .padding(12.dp).semantics { contentDescription = "メモの内容" },
            textStyle = TextStyle(color = RouteInk, fontSize = 16.sp),
            decorationBox = { content ->
                Box {
                    if (text.isEmpty()) RouteText("メモを入力", color = RouteMuted)
                    content()
                }
            },
        )
        if (failed) RouteText("メモを保存できませんでした。", color = RouteMuted)
        RouteButton("メモを保存", {
            failed = !onSave(point.copy(text = text))
        }, primary = true, enabled = text.isNotBlank())
        RouteButton("取り消し", onDismiss)
    }
}

@Composable
private fun RouteDialog(title: String, onDismiss: () -> Unit, titleAction: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().clip(RouteShape).background(Color.White)
                .verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                RouteText(title, 19, strong = true)
                titleAction?.invoke()
            }
            content()
        }
    }
}
