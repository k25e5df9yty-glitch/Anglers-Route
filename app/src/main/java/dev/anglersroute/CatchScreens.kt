package dev.anglersroute

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.os.Bundle
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val CatchBlue = Color(0xff1c529d)
private val CatchInk = Color(0xff182d3d)
private val CatchMuted = Color(0xff4c6074)
private val CatchLine = Color(0xffdbe4ec)
private val PhotoSurface = Color(0xffe7edf3)
private val CatchShape = RoundedCornerShape(8.dp)

private sealed interface Placement {
    data object Automatic : Placement
    data object Unassigned : Placement
    data class TripId(val id: Long) : Placement
}

private val PlacementSaver = Saver<Placement, Long>(
    save = {
        when (it) {
            Placement.Automatic -> -1L
            Placement.Unassigned -> 0L
            is Placement.TripId -> it.id
        }
    },
    restore = {
        when (it) {
            -1L -> Placement.Automatic
            0L -> Placement.Unassigned
            else -> Placement.TripId(it)
        }
    },
)

private val GearSaver = listSaver<Map<GearKind, String>, String>(
    save = { gear -> GearKind.entries.map { gear[it].orEmpty() } },
    restore = { names -> GearKind.entries.zip(names).filter { it.second.isNotEmpty() }.toMap() },
)

private data class ExistingPhoto(val coordinate: Coordinate?)

private class PhotoDraft(initial: ImportedPhoto? = null) {
    var pending by mutableStateOf(initial)
        private set

    fun replace(photo: ImportedPhoto?) {
        pending?.file?.delete()
        pending = photo
    }
}

private fun photoDraftSaver(context: Context) = Saver<PhotoDraft, Bundle>(
    save = { draft ->
        draft.pending?.let { photo ->
            Bundle().apply {
                putString("file", photo.file.name)
                photo.at?.let { putLong("at", it) }
                photo.coordinate?.let {
                    putDouble("latitude", it.latitude)
                    putDouble("longitude", it.longitude)
                }
            }
        }
    },
    restore = { saved ->
        val file = saved.getString("file")?.let(context::cachedCatchPhoto)
        val at = saved.getLong("at").takeIf { saved.containsKey("at") }
        val coordinate = if (saved.containsKey("latitude") && saved.containsKey("longitude")) {
            Coordinate(saved.getDouble("latitude"), saved.getDouble("longitude"))
        } else null
        PhotoDraft(file?.let { ImportedPhoto(it, at, coordinate) })
    },
)

@Composable
internal fun CatchEditor(
    trips: List<Trip>,
    current: Catch?,
    catalog: Map<GearKind, List<String>>,
    resolveTrip: (Long?, Coordinate?) -> Pair<Long?, Coordinate?>,
    nearestPoint: (Long, Long) -> Coordinate?,
    onAddGear: (GearKind, String) -> Unit,
    onSave: (Catch) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    val photo = rememberSaveable(current?.id, saver = photoDraftSaver(context)) { PhotoDraft() }
    var species by rememberSaveable(current?.id) { mutableStateOf(current?.species.orEmpty()) }
    var length by rememberSaveable(current?.id) { mutableStateOf(current?.lengthCm?.let(::number).orEmpty()) }
    var weight by rememberSaveable(current?.id) { mutableStateOf(current?.weightG?.let(::number).orEmpty()) }
    var memo by rememberSaveable(current?.id) { mutableStateOf(current?.memo.orEmpty()) }
    var at by rememberSaveable(current?.id) { mutableStateOf(current?.at) }
    var temperature by rememberSaveable(current?.id) { mutableStateOf(current?.waterTemperatureC?.let(::number).orEmpty()) }
    var gear by rememberSaveable(current?.id, stateSaver = GearSaver) { mutableStateOf(current?.gear.orEmpty()) }
    var placement by rememberSaveable(current?.id, stateSaver = PlacementSaver) {
        mutableStateOf(current?.tripId?.let { Placement.TripId(it) } ?: if (current == null) Placement.Automatic else Placement.Unassigned)
    }
    var editPlacement by rememberSaveable(current?.id) { mutableStateOf(false) }
    var showExtras by rememberSaveable(current?.id) { mutableStateOf(false) }
    var busy by remember(current?.id) { mutableStateOf(false) }
    var error by remember(current?.id) { mutableStateOf<String?>(null) }
    DisposableEffect(photo, activity) {
        onDispose {
            if (activity?.isChangingConfigurations != true) photo.replace(null)
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            error = null
            var read: ImportedPhoto? = null
            try {
                withContext(Dispatchers.IO) { read = readPhoto(context, uri) }
                val imported = checkNotNull(read)
                photo.replace(imported)
                read = null
                at = imported.at
                if (current == null) placement = Placement.Automatic
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = "写真を開けませんでした。別の写真を選んでください。"
            } finally {
                read?.file?.delete()
                busy = false
            }
        }
    }
    val existingFile = current?.photo?.let(context::catchPhoto)
    val originalPhoto by loadState<ExistingPhoto?>(null, existingFile) {
        ExistingPhoto(existingFile?.let { withContext(Dispatchers.IO) { photoCoordinate(it) } })
    }
    val hasPhoto = photo.pending != null || current?.photo?.isNotBlank() == true
    val coordinate = if (photo.pending != null) photo.pending?.coordinate else originalPhoto?.coordinate
    fun association(): Pair<Long?, Coordinate?> {
        val selected = placement
        return when (selected) {
            Placement.Automatic -> if (at != null) resolveTrip(at, coordinate) else null to coordinate
            Placement.Unassigned -> null to coordinate
            is Placement.TripId -> {
                val target = trips.find { it.id == selected.id } ?: return null to coordinate
                val moment = at
                val track = if (coordinate == null && moment != null &&
                    moment in target.startedAt..(target.endedAt ?: System.currentTimeMillis())
                ) nearestPoint(target.id, moment) else null
                val unchanged = if (photo.pending == null && current != null && current.tripId == target.id && current.at == moment) {
                    current.coordinate
                } else null
                target.id to (coordinate ?: track ?: unchanged)
            }
        }
    }
    val resolved = remember(at, coordinate, trips, placement, photo.pending) { association() }
    val trip = trips.find { it.id == resolved.first }
    val opened = current?.id != null
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        CatchBack(onBack)
        CatchTitle(if (opened) "釣果を編集" else "釣果を追加")
        val photoFrame = Modifier.fillMaxWidth().aspectRatio(1.6f).clip(CatchShape).background(PhotoSurface)
        if (photo.pending != null) PhotoFromFile(photo.pending?.file, "選択した写真", photoFrame)
        else if (hasPhoto) CatchPhoto(checkNotNull(current).photo, "釣果の写真", photoFrame)
        CatchAction(
            if (busy) "処理中…" else if (hasPhoto) "写真を変更" else "写真を選ぶ",
            Modifier.fillMaxWidth(),
            enabled = !busy,
        ) { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }

        CatchSection("撮影情報")
        PhotoTimeFields(at, { at = it })
        CatchCaption(
            when {
                photo.pending?.coordinate != null -> "写真の位置情報あり"
                resolved.second != null -> "釣果に位置情報あり"
                else -> "位置情報なし"
            },
        )
        Fact("追加先", trip?.let(::tripName) ?: "未整理")
        if (trip == null) CatchCaption("未整理の釣果はタイムラインから見返せます。")
        CatchAction(if (editPlacement) "追加先を閉じる" else "追加先を変更", enabled = !busy) { editPlacement = !editPlacement }
        if (editPlacement) {
            PlacementOption("撮影情報から自動選択", placement == Placement.Automatic) {
                placement = Placement.Automatic
                editPlacement = false
            }
            PlacementOption("未整理", placement == Placement.Unassigned) {
                placement = Placement.Unassigned
                editPlacement = false
            }
            trips.sortedByDescending { it.startedAt }.forEach { candidate ->
                PlacementOption(tripName(candidate), placement == Placement.TripId(candidate.id)) {
                    placement = Placement.TripId(candidate.id)
                    editPlacement = false
                }
            }
        }

        CatchSection("魚の詳細")
        CatchInput("魚種", species, { species = it })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CatchInput("全長（cm）", length, { length = it }, Modifier.weight(1f), KeyboardType.Decimal)
            CatchInput("重さ（g）", weight, { weight = it }, Modifier.weight(1f), KeyboardType.Decimal)
        }
        CatchInput("水温（℃・任意）", temperature, { temperature = it })
        CatchAction(
            "タックル・メモ",
            Modifier.fillMaxWidth().semantics { stateDescription = if (showExtras) "展開済み" else "折りたたみ済み" },
        ) { showExtras = !showExtras }
        if (showExtras) {
            GearKind.entries.forEach { kind ->
                GearChoice(kind, catalog[kind].orEmpty(), gear[kind], onAddGear) { selected ->
                    gear = if (selected == null) gear - kind else gear + (kind to selected)
                }
            }
            CatchInput("メモ", memo, { memo = it }, multiline = true)
        }
        error?.let { CatchCaption(it) }
        CatchAction("保存", Modifier.fillMaxWidth(), filled = true, enabled = !busy && hasPhoto && (photo.pending != null || originalPhoto != null)) {
            val lengthCm = length.trim().toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }
            val weightG = weight.trim().toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }
            val waterTemperatureC = temperature.trim().toDoubleOrNull()?.takeIf(Double::isFinite)
            if (temperature.isNotBlank() && waterTemperatureC == null) {
                error = "水温は数値で入力してください。"
            } else if (length.isNotBlank() && lengthCm == null || weight.isNotBlank() && weightG == null) {
                error = "全長と重さは0より大きい数値で入力してください。"
            } else {
                val (tripId, savedCoordinate) = association()
                val draft = Catch(
                    id = current?.id ?: 0,
                    tripId = tripId,
                    photo = current?.photo.orEmpty(),
                    at = at,
                    coordinate = savedCoordinate,
                    species = species.trim(),
                    lengthCm = lengthCm,
                    weightG = weightG,
                    gear = gear,
                    memo = memo.trim(),
                    waterTemperatureC = waterTemperatureC,
                )
                val pending = photo.pending
                scope.launch {
                    busy = true
                    error = null
                    var copied: String? = null
                    try {
                        if (pending != null) withContext(Dispatchers.IO) { copied = keepPhoto(context, pending) }
                        onSave(draft.copy(photo = copied ?: draft.photo))
                        copied = null
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        error = "釣果を保存できませんでした。もう一度お試しください。"
                    } finally {
                        copied?.let { context.catchPhoto(it)?.delete() }
                        busy = false
                    }
                }
            }
        }
    }
}

@Composable
private fun PhotoTimeFields(at: Long?, change: (Long?) -> Unit) {
    val context = LocalContext.current
    val calendar = Calendar.getInstance(TimeZone.getTimeZone("Asia/Tokyo"))
    at?.let { calendar.timeInMillis = it }
    fun pickTime() {
        TimePickerDialog(
            context,
            { _, hour, minute ->
                calendar.set(Calendar.HOUR_OF_DAY, hour)
                calendar.set(Calendar.MINUTE, minute)
                calendar.set(Calendar.SECOND, 0)
                calendar.set(Calendar.MILLISECOND, 0)
                change(calendar.timeInMillis)
            },
            calendar[Calendar.HOUR_OF_DAY], calendar[Calendar.MINUTE], true,
        ).show()
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CatchAction(at?.let { japanDate(it, "yyyy/MM/dd") } ?: "撮影日時を選ぶ", Modifier.weight(1f)) {
            DatePickerDialog(
                context,
                { _, year, month, day ->
                    calendar.set(year, month, day)
                    if (at == null) pickTime() else change(calendar.timeInMillis)
                },
                calendar[Calendar.YEAR], calendar[Calendar.MONTH], calendar[Calendar.DAY_OF_MONTH],
            ).show()
        }
        if (at != null) CatchAction(japanDate(at, "HH:mm"), Modifier.weight(1f), onClick = ::pickTime)
    }
    CatchCaption(if (at == null) "撮影日時不明" else "日本時間")
    if (at != null) CatchAction("撮影日時を不明にする") { change(null) }
}

@Composable
internal fun CatchTimeline(catches: List<Catch>, onOpen: (Long) -> Unit) {
    val ordered = remember(catches) {
        catches.sortedWith(compareByDescending<Catch> { it.at }.thenByDescending { it.id })
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { Box(Modifier.padding(top = 18.dp)) { CatchTitle("タイムライン") } }
        if (ordered.isEmpty()) item { CatchCaption("釣果写真はまだありません。") }
        items(ordered, key = Catch::id) { item ->
            Column(
                Modifier.fillMaxWidth().clickable(role = Role.Button) { onOpen(item.id) },
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CatchPhoto(
                    item.photo, "${speciesName(item)}の写真",
                    Modifier.fillMaxWidth().aspectRatio(1.55f).clip(CatchShape).background(PhotoSurface),
                )
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { CatchSection(speciesName(item)) }
                    if (item.tripId == null) {
                        Box(Modifier.clip(CatchShape).background(PhotoSurface).padding(horizontal = 8.dp, vertical = 4.dp)) {
                            CatchCaption("未整理")
                        }
                    }
                }
                CatchCaption(item.at?.let { japanDate(it, "yyyy/MM/dd HH:mm") } ?: "撮影日時不明")
            }
        }
    }
}

@Composable
internal fun CatchDetail(
    item: Catch,
    conditions: CatchConditions?,
    trips: List<Trip>,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onBack: () -> Unit,
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CatchBack(onBack)
        CatchPhoto(item.photo, "${speciesName(item)}の写真", Modifier.fillMaxWidth().aspectRatio(1.55f).clip(CatchShape).background(PhotoSurface))
        CatchTitle(speciesName(item))
        CatchCaption(item.at?.let { japanDate(it, "yyyy/MM/dd HH:mm") + "（日本時間）" } ?: "撮影日時不明")
        Fact("釣行", trips.find { it.id == item.tripId }?.let(::tripName) ?: "未整理")
        item.coordinate?.let {
            Fact("位置", String.format(Locale.JAPAN, "%.5f, %.5f", it.latitude, it.longitude))
        }
        CatchAction("編集する", onClick = onEdit)
        CatchSection("魚の詳細")
        Fact("全長", item.lengthCm?.let { "${number(it)} cm" } ?: "未記録")
        Fact("重さ", item.weightG?.let { "${number(it)} g" } ?: "未記録")
        CatchSection("釣れたときの条件")
        ConditionFact("天気", conditions?.weather)
        ConditionFact("風向・風速", conditions?.wind)
        val waterTemperature = item.waterTemperatureC?.let { ConditionValue("${number(it)} ℃", DataKind.MANUAL, "") }
        ConditionFact("水温", waterTemperature ?: conditions?.waterTemperature)
        ConditionFact("月齢", conditions?.moonAge)
        ConditionFact("潮名", conditions?.tideName)
        CatchTide(conditions, item.at)
        CatchSection("タックル")
        GearKind.entries.forEach { kind -> Fact(kind.label, item.gear[kind] ?: "未記録") }
        CatchSection("メモ")
        CatchCaption(item.memo.ifBlank { "なし" })
        DeleteAction("釣果を削除", "釣果とアプリ内の写真を削除します。端末の元写真は残ります。", onDelete)
    }
}

@Composable
private fun ConditionFact(label: String, value: ConditionValue?) {
    Fact(label, value?.value ?: if (value?.kind == DataKind.OUTSIDE_COVERAGE) "対象外" else "未取得")
    if (value != null) CatchCaption(listOf(kindLabel(value.kind), value.source).filter(String::isNotBlank).joinToString(" · "))
}

@Composable
private fun CatchTide(conditions: CatchConditions?, at: Long?) {
    val samples = conditions?.tide.orEmpty().filter { it.heightCm.isFinite() }.sortedBy(TidePoint::at).distinctBy(TidePoint::at)
    val source = conditions?.tideSource?.takeUnless(String::isBlank)?.let { "出典：$it" }
    val first = samples.firstOrNull()
    val last = samples.lastOrNull()
    if (first == null || last == null || last.at <= first.at) {
        val value = when {
            first != null -> "${number(first.heightCm)} cm · ${japanDate(first.at, "HH:mm")}"
            conditions?.tideKind == DataKind.OUTSIDE_COVERAGE -> "対象外"
            else -> "未取得"
        }
        Fact("潮位", value)
        source?.let { CatchCaption(it) }
        return
    }
    val low = samples.minOf(TidePoint::heightCm)
    val high = samples.maxOf(TidePoint::heightCm)
    CatchCaption("タイドグラフ（cm）　${number(low)}〜${number(high)}")
    Canvas(
        Modifier.fillMaxWidth().height(112.dp).clip(CatchShape).background(PhotoSurface)
            .semantics { contentDescription = "潮位の推移、最低 ${number(low)}、最高 ${number(high)} センチメートル" },
    ) {
        fun x(time: Long) = ((time - first.at).toDouble() / (last.at - first.at) * size.width).toFloat()
        fun point(sample: TidePoint) = Offset(
            x(sample.at),
            size.height * (0.85f - 0.70f * ((sample.heightCm - low) / (high - low).coerceAtLeast(1.0)).toFloat()),
        )
        for (line in 1..3) {
            val y = size.height * line / 4
            drawLine(CatchLine, Offset(0f, y), Offset(size.width, y))
        }
        for ((left, right) in samples.zipWithNext()) {
            if (right.at - left.at == 3_600_000L) drawLine(CatchBlue, point(left), point(right), strokeWidth = 2.dp.toPx())
        }
        samples.forEach { drawCircle(CatchBlue, radius = 2.dp.toPx(), center = point(it)) }
        at?.takeIf { it in first.at..last.at }?.let {
            drawLine(CatchInk, Offset(x(it), 0f), Offset(x(it), size.height))
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        CatchCaption(japanDate(first.at, "HH:mm"))
        CatchCaption(japanDate(last.at, "HH:mm"))
    }
    CatchCaption(listOfNotNull(kindLabel(checkNotNull(conditions).tideKind), source).joinToString(" · "))
}

private fun kindLabel(kind: DataKind): String = when (kind) {
    DataKind.OBSERVED -> "観測値"
    DataKind.FORECAST -> "予報値"
    DataKind.MODELLED -> "推算値"
    DataKind.MANUAL -> "手入力"
    DataKind.CALCULATED -> "計算値"
    DataKind.UNAVAILABLE -> "未取得"
    DataKind.OUTSIDE_COVERAGE -> "対象外"
}

@Composable
internal fun GearSettings(
    catalog: Map<GearKind, List<String>>,
    onAddGear: (GearKind, String) -> Unit,
    onRemoveGear: (GearKind, String) -> Unit,
    onBack: () -> Unit,
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CatchBack(onBack)
        CatchTitle("タックル設定")
        GearKind.entries.forEach { kind ->
            CatchSection(kind.label)
            catalog[kind].orEmpty().forEach { name ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BasicText(name, Modifier.weight(1f), style = TextStyle(color = CatchInk, fontSize = 15.sp))
                    var confirming by remember(kind, name) { mutableStateOf(false) }
                    if (confirming) {
                        CatchAction("取消") { confirming = false }
                        CatchAction("削除する") { confirming = false; onRemoveGear(kind, name) }
                    } else CatchAction("削除") { confirming = true }
                }
            }
            GearNameEntry(kind, onAdd = { name -> onAddGear(kind, name) })
        }
    }
}

@Composable
private fun GearChoice(
    kind: GearKind,
    choices: List<String>,
    selected: String?,
    onAddGear: (GearKind, String) -> Unit,
    onSelect: (String?) -> Unit,
) {
    var expanded by remember(kind) { mutableStateOf(false) }
    CatchAction("${kind.label}　${selected ?: "未選択"}", Modifier.fillMaxWidth()) { expanded = !expanded }
    if (expanded) {
        PlacementOption("未選択", selected == null) { onSelect(null); expanded = false }
        (choices + listOfNotNull(selected)).distinct().forEach { name ->
            PlacementOption(name, selected == name) { onSelect(name); expanded = false }
        }
        GearNameEntry(kind) { name ->
            onAddGear(kind, name)
            onSelect(name)
            expanded = false
        }
    }
}

@Composable
private fun GearNameEntry(kind: GearKind, onAdd: (String) -> Unit) {
    var name by remember(kind) { mutableStateOf("") }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CatchInput("${kind.label}の名前", name, { name = it }, Modifier.weight(1f))
        CatchAction("登録", enabled = name.isNotBlank()) {
            onAdd(name.trim())
            name = ""
        }
    }
}

@Composable
private fun CatchInput(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    keyboard: KeyboardType = KeyboardType.Text,
    multiline: Boolean = false,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        CatchCaption(label)
        BasicTextField(
            value,
            onChange,
            Modifier.fillMaxWidth().heightIn(min = if (multiline) 72.dp else 48.dp)
                .border(1.dp, CatchLine, CatchShape).padding(12.dp)
                .semantics { contentDescription = label },
            textStyle = TextStyle(color = CatchInk, fontSize = 16.sp),
            keyboardOptions = KeyboardOptions(keyboardType = keyboard),
            singleLine = !multiline,
        )
    }
}

@Composable
private fun PlacementOption(label: String, selected: Boolean, onClick: () -> Unit) {
    CatchAction(if (selected) "✓  $label" else label, Modifier.fillMaxWidth(), filled = selected, onClick = onClick)
}

@Composable
private fun Fact(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(0.38f)) { CatchCaption(label) }
        BasicText(value, Modifier.weight(0.62f), style = TextStyle(color = CatchInk, fontSize = 15.sp))
    }
}

@Composable
private fun CatchTitle(text: String) =
    BasicText(text, style = TextStyle(color = CatchInk, fontWeight = FontWeight.Bold, fontSize = 27.sp))

@Composable
private fun CatchSection(text: String) =
    BasicText(text, style = TextStyle(color = CatchInk, fontWeight = FontWeight.Bold, fontSize = 17.sp))

@Composable
private fun CatchCaption(text: String) = BasicText(text, style = TextStyle(color = CatchMuted, fontSize = 13.sp))

@Composable
private fun CatchBack(onBack: () -> Unit) = CatchAction("‹ 戻る", onClick = onBack)

@Composable
private fun CatchAction(
    label: String,
    modifier: Modifier = Modifier,
    filled: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier.heightIn(min = 48.dp).clip(CatchShape)
            .background(if (filled) if (enabled) CatchBlue else CatchLine else Color.Transparent)
            .border(1.dp, if (enabled) CatchBlue else CatchLine, CatchShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            label,
            style = TextStyle(
                color = if (filled && enabled) Color.White else if (enabled) CatchBlue else CatchMuted,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
            ),
        )
    }
}

private fun tripName(trip: Trip): String =
    japanDate(trip.startedAt, "yyyy/MM/dd HH:mm") + if (trip.place.isBlank()) "" else " · ${trip.place}"

private fun speciesName(item: Catch): String = item.species.ifBlank { "魚種不明" }

private fun number(value: Double): String = value.toString().removeSuffix(".0")
