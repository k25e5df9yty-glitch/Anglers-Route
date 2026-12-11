package dev.anglersroute

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val store = JournalStore.get(this)
        ConditionsJob.ensureScheduled(this)
        setContent { JournalApp(store) }
    }
}

private val Blue = Color(0xFF1C529D)
private val Ink = Color(0xFF182D3D)
internal val Muted = Color(0xFF465867)
private val Rule = Color(0xFFD5DEEA)
internal val Paper = Color(0xFFFAF9F5)
private val White = Color.White
private val Tokyo = TimeZone.getTimeZone("Asia/Tokyo")

internal fun japanDate(at: Long, pattern: String): String =
    SimpleDateFormat(pattern, Locale.JAPAN).apply { timeZone = Tokyo }.format(at)

private enum class Tab(val title: String, val icon: String) {
    TIMELINE("タイムライン", "◷"), JOURNAL("釣行日誌", "▤"), RECORD("釣行", "◎"),
    ROUTES("行動記録", "≡"), SETTINGS("設定", "⚙")
}

private sealed interface Page {
    data object Home : Page
    data class TripDetail(val id: Long) : Page
    data class Route(val id: Long) : Page
    data class Photo(val id: Long) : Page
    data class Edit(val id: Long? = null) : Page
    data object Gear : Page
    data object Places : Page
    data class PlaceEditor(val id: Long? = null) : Page
}

private fun Page.savedKey(): String = when (this) {
    Page.Home -> "home"
    Page.Gear -> "gear"
    Page.Places -> "places"
    is Page.PlaceEditor -> "place-edit:" + (id?.toString() ?: "")
    is Page.TripDetail -> "trip:$id"
    is Page.Route -> "route:$id"
    is Page.Photo -> "photo:$id"
    is Page.Edit -> "edit:" + (id?.toString() ?: "")
}

private fun pageFromKey(key: String): Page {
    val id = key.substringAfter(':', "").toLongOrNull()
    return when (key.substringBefore(':')) {
        "gear" -> Page.Gear
        "places" -> Page.Places
        "place-edit" -> Page.PlaceEditor(id)
        "trip" -> Page.TripDetail(requireNotNull(id))
        "route" -> Page.Route(requireNotNull(id))
        "photo" -> Page.Photo(requireNotNull(id))
        "edit" -> Page.Edit(id)
        else -> Page.Home
    }
}

@Composable
private fun JournalApp(store: JournalStore) {
    val context = LocalContext.current
    val version by store.changes.collectAsState()
    val snapshot by loadState<Pair<List<Trip>, List<Catch>>>(emptyList<Trip>() to emptyList(), version) {
        withContext(Dispatchers.IO) { store.trips() to store.catches() }
    }
    val (trips, catches) = snapshot
    val tripIndex = remember(trips) { trips.associateBy(Trip::id) }
    val catchIndex = remember(catches) { catches.associateBy(Catch::id) }
    val active by store.currentTrip.collectAsState()
    val places by store.placesState.collectAsState()
    val recordingError by store.recordingError.collectAsState()
    val recordingRunning by store.recordingRunning.collectAsState()
    val catalog = remember(version) { store.catalog() }
    var tab by rememberSaveable { mutableStateOf(Tab.JOURNAL) }
    val pages = rememberSaveable(saver = listSaver(
        save = { stack -> stack.map { it.savedKey() } },
        restore = { saved -> mutableStateListOf<Page>().apply { addAll(saved.map(::pageFromKey)) } }
    )) { mutableStateListOf<Page>() }
    val routeState = rememberSaveableStateHolder()
    val page = pages.lastOrNull() ?: Page.Home
    val back: () -> Unit = { if (pages.isNotEmpty()) pages.removeAt(pages.lastIndex) }
    var message by remember { mutableStateOf<String?>(null) }
    var showSearch by rememberSaveable { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf("") }
    var searchDay by rememberSaveable { mutableStateOf("") }
    var calendar by rememberSaveable { mutableStateOf(false) }

    fun removeMissingTripFromBackStack(id: Long?) {
        if (id == null || Page.TripDetail(id) !in pages) return
        if (store.trips().none { it.id == id }) pages.removeAll { it == Page.TripDetail(id) }
    }

    fun startRecording() {
        runCatching {
            store.beginTrip(System.currentTimeMillis())
            RecordingService.start(context)
        }.onFailure { store.setRecordingError("経路記録を開始できませんでした。釣行画面から再試行できます。") }
    }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted[Manifest.permission.ACCESS_FINE_LOCATION] == true) startRecording()
        else message = "経路の記録には正確な位置情報の許可が必要です。"
    }
    val start: () -> Unit = {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) startRecording()
        else permissions.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
    }

    BackHandler(pages.isNotEmpty() || showSearch) { if (showSearch) showSearch = false else back() }
    Column(Modifier.fillMaxSize().background(Paper).windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicText("Anglers Route", Modifier.weight(1f), style = TextStyle(Blue, 19.sp, FontWeight.Bold))
            if (page == Page.Home && (tab == Tab.JOURNAL || tab == Tab.ROUTES)) {
                Action("検索", { showSearch = true }, filled = false)
            }
            if (page !is Page.Edit) Action("＋ 釣果追加", { pages.add(Page.Edit()) })
        }
        Divider()
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (page) {
                Page.Home -> when (tab) {
                    Tab.TIMELINE -> CatchTimeline(catches) { pages.add(Page.Photo(it)) }
                    Tab.JOURNAL, Tab.ROUTES -> {
                        val visible = remember(trips, catches, search, searchDay) {
                            trips.filter { trip ->
                                val day = japanDate(trip.startedAt, "yyyy-MM-dd")
                                val text = listOf(trip.place, trip.memo) + catches.filter { it.tripId == trip.id }.flatMap {
                                    listOf(it.species, it.memo) + it.gear.values
                                }
                                (searchDay.isBlank() || searchDay == day) && text.any { it.contains(search, ignoreCase = true) }
                            }
                        }
                        TripList(visible.filterNot { tab == Tab.ROUTES && it.routeDeleted }, catches, calendar && tab == Tab.JOURNAL, tab == Tab.ROUTES,
                            search.isNotBlank() || searchDay.isNotBlank(), { search = ""; searchDay = "" },
                            { calendar = !calendar }) {
                            pages.add(if (tab == Tab.JOURNAL) Page.TripDetail(it) else Page.Route(it))
                        }
                    }
                    Tab.RECORD -> RecordingScreen(active, recordingError, recordingRunning, store.showConditions(), places,
                        onPlaces = { pages.add(Page.Places) },
                        readPoint = { id -> withContext(Dispatchers.IO) { store.lastPoint(id) } }, version, start,
                        stop = { expected ->
                            if (store.finishTrip(expected.id, System.currentTimeMillis())) {
                                RecordingService.stop(context)
                                store.setRecordingError(null)
                                ConditionsJob.ensureScheduled(context)
                                tab = Tab.JOURNAL
                                pages.add(Page.TripDetail(expected.id))
                            }
                        })
                    Tab.SETTINGS -> SettingsScreen(store.carAddress(), store.showConditions(), store::setCarAddress,
                        store::setShowConditions, onGear = { pages.add(Page.Gear) }, onPlaces = { pages.add(Page.Places) })
                }
                Page.Places -> SavedPlacesScreen(places, { pages.add(Page.PlaceEditor()) },
                    { pages.add(Page.PlaceEditor(it)) },
                    { if (!runCatching { store.setHomePlace(it) }.getOrDefault(false)) message = "ホームを設定できませんでした。" },
                    { if (!runCatching { store.deletePlace(it) }.getOrDefault(false)) message = "地点を削除できませんでした。" },
                    back)
                is Page.PlaceEditor -> {
                    val place = places.firstOrNull { it.id == page.id }
                    if (page.id == null || place != null) SavedPlaceEditor(place, onSave = { name, location ->
                        if (runCatching { store.savePlace(page.id, name, location) }.getOrDefault(false)) back()
                        else message = "地点を保存できませんでした。"
                    }, onBack = back)
                    else Action("‹ 戻る", back, false)
                }
                Page.Gear -> GearSettings(catalog, { kind, name -> store.updateGear(kind, name) },
                    { kind, name -> store.updateGear(kind, name, remove = true) }, back)
                is Page.Edit -> key(page.id) {
                    val current = page.id?.let(catchIndex::get)
                    if (page.id != null && current == null) {
                        Column(Modifier.padding(18.dp)) { Action("‹ 戻る", back, false); TextLine("読み込み中") }
                    } else CatchEditor(trips, current, catalog,
                        resolveTrip = { at, coordinate -> store.resolveTrip(at, coordinate) },
                        nearestPoint = store::nearestPoint,
                        onAddGear = { kind, name -> store.updateGear(kind, name) },
                        onSave = { item ->
                            val id = store.saveCatch(item)
                            ConditionsJob.ensureScheduled(context)
                            back()
                            if (current?.tripId != item.tripId) removeMissingTripFromBackStack(current?.tripId)
                            if (pages.lastOrNull() != Page.Photo(id)) pages.add(Page.Photo(id))
                        }, onBack = back)
                }
                is Page.Photo -> catchIndex[page.id]?.let { item ->
                    val conditions by loadState<CatchConditions?>(null, page.id, version) {
                        withContext(Dispatchers.IO) { store.conditions(page.id) }
                    }
                    CatchDetail(item, conditions, trips, onEdit = { pages.add(Page.Edit(item.id)) },
                        onDelete = {
                            if (runCatching { store.deleteCatch(item.id) }.getOrDefault(false)) {
                                back()
                                removeMissingTripFromBackStack(item.tripId)
                            } else message = "釣果を削除できませんでした。"
                        }, onBack = back)
                }
                is Page.TripDetail -> tripIndex[page.id]?.let { trip ->
                    TripDetail(trip, catches.filter { it.tripId == trip.id },
                        onSave = { place, memo -> runCatching { store.updateTrip(trip.id, place, memo) }.getOrDefault(false) },
                        onRoute = { pages.add(Page.Route(trip.id)) },
                        onDelete = {
                            if (runCatching { store.deleteTrip(trip.id) }.getOrDefault(false)) {
                                routeState.removeState(routeStateKey(trip))
                                back()
                            } else message = "釣行を削除できませんでした。"
                        },
                        onCatch = { pages.add(Page.Photo(it)) }, onBack = back)
                } ?: Column(Modifier.padding(18.dp)) {
                    Action("‹ 戻る", back, false)
                }
                is Page.Route -> tripIndex[page.id]?.takeUnless(Trip::routeDeleted)?.let { trip ->
                    val associated = catches.filter { it.tripId == trip.id }
                    val route by loadState<RouteData?>(null, page.id, version) {
                        withContext(Dispatchers.IO) {
                            val points = store.points(trip.id)
                            val routeConditions = store.tripConditions(trip.id)
                            val catchConditions = associated.mapNotNull { store.conditions(it.id) }
                            val environment = routeConditions?.takeIf { it.tide.isNotEmpty() }
                                ?: catchConditions.firstOrNull { it.tide.isNotEmpty() }
                                ?: routeConditions ?: catchConditions.firstOrNull()
                            RouteData(points, store.parking(trip.id, points), store.notes(trip.id), environment)
                        }
                    }
                    route?.let {
                        routeState.SaveableStateProvider(routeStateKey(trip)) {
                        RouteScreen(trip, it.points, associated, it.parking, it.notes, it.conditions,
                            { id -> pages.add(Page.Photo(id)) },
                            { candidate -> store.saveParking(trip.id, candidate) },
                            { note -> runCatching { store.saveNote(trip.id, note) }.getOrDefault(false) },
                            { note ->
                                if (!runCatching { store.deleteNote(trip.id, note.id) }.getOrDefault(false)) {
                                    message = "地点メモを削除できませんでした。"
                                }
                            },
                            onDelete = {
                                val deletion = runCatching { store.deleteRoute(trip.id) }.getOrNull()
                                if (deletion == null) {
                                    message = "行動記録を削除できませんでした。"
                                } else {
                                    routeState.removeState(routeStateKey(trip))
                                    back()
                                    if (deletion == RouteDeletion.REMOVE_TRIP && pages.lastOrNull() == Page.TripDetail(trip.id)) back()
                                }
                            },
                            onBack = back)
                        }
                    } ?: Column(Modifier.padding(18.dp)) { Action("‹ 戻る", back, false); TextLine("読み込み中") }
                } ?: Column(Modifier.padding(18.dp)) {
                    Action("‹ 戻る", back, false)
                }
            }
        }
        BottomMenu(tab) { next -> tab = next; pages.clear(); showSearch = false }
    }
    if (showSearch) SearchPanel(search, searchDay, { showSearch = false }) { query, day ->
        search = query.trim()
        searchDay = day.trim()
        showSearch = false
    }
    message?.let { AlertPanel(it, "閉じる", { message = null }, null) }
}

private fun routeStateKey(trip: Trip): String = "route-" + trip.id + "-" + trip.startedAt

private data class RouteData(
    val points: List<TrackPoint>, val parking: List<ParkingCandidate>, val notes: List<PointNote>, val conditions: CatchConditions?
)

@Composable
private fun BottomMenu(tab: Tab, change: (Tab) -> Unit) {
    Spacer(Modifier.height(14.dp))
    Row(Modifier.fillMaxWidth().background(Blue).selectableGroup()) {
        Tab.entries.forEach { item ->
            val selected = item == tab
            Column(
                Modifier.weight(1f).heightIn(min = 60.dp).drawBehind {
                    if (selected) {
                        val height = 15.dp.toPx()
                        val wave = Path().apply {
                            moveTo(0f, 0f)
                            cubicTo(size.width * .22f, 0f, size.width * .23f, -height, size.width / 2, -height)
                            cubicTo(size.width * .77f, -height, size.width * .78f, 0f, size.width, 0f)
                            close()
                        }
                        drawPath(wave, Blue)
                    }
                }.selectable(selected, role = Role.Tab) { change(item) }
                    .semantics { contentDescription = item.title }.padding(horizontal = 1.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                val tint = if (selected) White else Color(0xFFE3EDFE)
                BasicText(item.icon, style = TextStyle(tint, 20.sp))
                BasicText(item.title, style = TextStyle(tint, 10.sp, if (selected) FontWeight.Bold else FontWeight.Medium,
                    textAlign = TextAlign.Center))
            }
        }
    }
}

@Composable
private fun TripList(
    trips: List<Trip>, catches: List<Catch>, calendar: Boolean, routes: Boolean, filtered: Boolean,
    clear: () -> Unit, toggleCalendar: () -> Unit, open: (Long) -> Unit
) {
    val counts = remember(catches) { catches.groupBy(Catch::tripId) }
    val months = remember(trips) { trips.groupBy { japanDate(it.startedAt, "yyyy年 M月") } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Heading(if (routes) "行動記録" else "釣行日誌")
                if (!routes) Action(if (calendar) "一覧に戻る" else "カレンダー", toggleCalendar, false)
            }
        }
        if (filtered) item { Action("絞り込みを解除", clear, false) }
        if (trips.isEmpty()) item { TextLine(if (filtered) "該当する釣行がありません" else "釣行記録はまだありません", Muted) }
        months.forEach { (month, rows) ->
            item { BasicText(month, style = TextStyle(Blue, 15.sp, FontWeight.Bold)); Divider() }
            if (calendar) item { MonthGrid(rows, open) }
            if (!calendar) items(rows, key = Trip::id) { trip ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 62.dp).clickable(role = Role.Button) { open(trip.id) }
                        .padding(vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BasicText(japanDate(trip.startedAt,"d日"), Modifier.width(55.dp), style = TextStyle(Blue, 17.sp, FontWeight.Bold))
                    Column(Modifier.weight(1f)) {
                        BasicText(trip.place.ifBlank { "場所未設定" }, style = TextStyle(Ink, 16.sp, FontWeight.Bold))
                        val summary = if (routes) japanDate(trip.startedAt,"HH:mm") + " – " +
                            (trip.endedAt?.let { japanDate(it,"HH:mm") } ?: "記録中") else trip.memo
                        if (summary.isNotBlank()) TextLine(summary, Muted)
                    }
                    val count = counts[trip.id].orEmpty().size
                    TextLine(if (count == 0) "釣果なし" else "釣果 ${count}件", Muted)
                }
                Divider()
            }
        }
    }
}

@Composable
private fun MonthGrid(rows: List<Trip>, open: (Long) -> Unit) {
    val start = remember(rows) {
        Calendar.getInstance(Tokyo, Locale.JAPAN).apply { timeInMillis = rows.first().startedAt; set(Calendar.DAY_OF_MONTH, 1) }
    }
    val byDay = remember(rows) { rows.groupBy { japanDate(it.startedAt, "d").toInt() } }
    val offset = start.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY
    val days = start.getActualMaximum(Calendar.DAY_OF_MONTH)
    var pickedDay by remember(rows) { mutableStateOf<Int?>(null) }
    Column {
        Row { "日月火水木金土".forEach { day -> Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { TextLine(day.toString(), Muted) } } }
        repeat((days + offset + 6) / 7) { week ->
            Row {
                repeat(7) { col ->
                    val day = week * 7 + col - offset + 1
                    val recorded = byDay[day].orEmpty()
                    val trip = recorded.singleOrNull()
                    val cell = Modifier.weight(1f).height(48.dp)
                    val modifier = if (recorded.isEmpty()) cell else cell.background(Color(0xFFE3ECF9))
                        .clickable(role = Role.Button) {
                            if (trip == null) pickedDay = day else open(trip.id)
                        }
                    Box(modifier, contentAlignment = Alignment.Center) {
                        if (day in 1..days) TextLine(if (recorded.size > 1) "$day*" else day.toString(), if (recorded.isEmpty()) Muted else Blue)
                    }
                }
            }
        }
    }
    pickedDay?.let { day ->
        Dialog(onDismissRequest = { pickedDay = null }) {
            Column(Modifier.fillMaxWidth().background(Paper, RoundedCornerShape(14.dp))
                .heightIn(max = 430.dp).verticalScroll(rememberScrollState()).padding(16.dp)) {
                Heading(day.toString() + "日の釣行")
                byDay[day].orEmpty().forEach { trip ->
                    Action(japanDate(trip.startedAt,"HH:mm") + " " + trip.place.ifBlank { "場所未設定" }, {
                        pickedDay = null
                        open(trip.id)
                    }, false, Modifier.fillMaxWidth())
                }
                Action("閉じる", { pickedDay = null }, false)
            }
        }
    }
}

@Composable
private fun TripDetail(trip: Trip, catches: List<Catch>, onSave: (String, String) -> Boolean,
    onRoute: () -> Unit, onDelete: () -> Unit, onCatch: (Long) -> Unit, onBack: () -> Unit) {
    var editing by rememberSaveable(trip.id) { mutableStateOf(false) }
    if (editing) TripEditDialog(trip, onSave) { editing = false }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Action("‹ 戻る", onBack, false)
                RecordMenu("釣行", { editing = true },
                    "経路・駐車場所・地点メモを削除します。釣果と写真は「未整理」に戻します。",
                    onDelete.takeIf { tripMenuAllowsDeletion(trip) })
            }
            Heading(japanDate(trip.startedAt,"yyyy年M月d日"))
            TextLine(japanDate(trip.startedAt,"HH:mm") + " – " + (trip.endedAt?.let { japanDate(it,"HH:mm") } ?: "記録中"), Muted)
            TextLine(trip.place.ifBlank { "場所未設定" })
            TextLine(trip.memo.ifBlank { "釣行メモなし" }, Muted)
            if (!trip.routeDeleted) Action("行動記録を見る", onRoute, false)
            Divider()
            Heading("釣果")
        }
        if (catches.isEmpty()) item { TextLine("釣果なし", Muted) }
        items(catches, key = Catch::id) { catch ->
            Action((catch.at?.let { japanDate(it,"HH:mm") } ?: "日時不明") + "　" + catch.species.ifBlank { "魚種不明" },
                { onCatch(catch.id) }, false, Modifier.fillMaxWidth())
        }

    }
}

@Composable
private fun TripEditDialog(trip: Trip, onSave: (String, String) -> Boolean, dismiss: () -> Unit) {
    var place by rememberSaveable(trip.id) { mutableStateOf(trip.place) }
    var memo by rememberSaveable(trip.id) { mutableStateOf(trip.memo) }
    var failed by rememberSaveable(trip.id) { mutableStateOf(false) }
    Dialog(onDismissRequest = dismiss) {
        Column(Modifier.fillMaxWidth().background(Paper, RoundedCornerShape(14.dp))
            .verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Heading("釣行を編集")
            JournalInput("釣行場所", place, { place = it })
            JournalInput("釣行メモ", memo, { memo = it }, singleLine = false)
            if (failed) TextLine("変更を保存できませんでした。", Muted)
            Action("変更を保存", {
                if (onSave(place, memo)) dismiss() else failed = true
            }, modifier = Modifier.fillMaxWidth())
            Action("キャンセル", dismiss, false, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun RecordingScreen(
    active: Trip?, error: String?, running: Boolean, showConditions: Boolean, places: List<SavedPlace>,
    onPlaces: () -> Unit, readPoint: suspend (Long) -> TrackPoint?, version: Long, start: () -> Unit, stop: (Trip) -> Unit
) {
    var confirm by rememberSaveable { mutableStateOf(false) }
    val point = key(active?.id, active?.startedAt) {
        val fix by loadState<TrackPoint?>(null, version) { active?.let { readPoint(it.id) } }
        fix
    }
    var selectedPlace by rememberSaveable(active?.id, active?.startedAt) { mutableStateOf<Long?>(null) }
    var pickingPlace by rememberSaveable { mutableStateOf(false) }
    val target = recordingConditionsTarget(active, point, places, selectedPlace)
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val at = System.currentTimeMillis()
                now = at
                delay(millisUntilNextMinute(at))
            }
        }
    }
    val tideDay = japanDayStart(now)
    val requestTime = now
    val tideDays = remember(tideDay) { recordingTideDays(tideDay) }
    var retryWeather by remember { mutableIntStateOf(0) }
    var retryTides by remember { mutableIntStateOf(0) }
    val locationKey = if (showConditions) when (target) {
        is RecordingConditionsTarget.Saved -> target.place.id to target.coordinate
        is RecordingConditionsTarget.Measured -> Triple(target.trip.id, target.trip.startedAt,
            (target.coordinate.latitude * 10).toInt() to (target.coordinate.longitude * 10).toInt())
        null -> null
    } else null
    val conditions = if (target != null && locationKey != null) {
        key(locationKey, requestTime / 3_600_000L, retryWeather) {
            val result by loadState<Result<CatchConditions>?>(null) {
                withContext(Dispatchers.IO) { runCatching { ConditionsProvider.fetchRecordingWeather(requestTime, target.coordinate) } }
            }
            result
        }
    } else null
    val tides = if (target != null && locationKey != null) {
        key(locationKey, tideDay, retryTides) {
            val result by loadState<Result<Map<Long, TideResult>>?>(null) {
                withContext(Dispatchers.IO) { runCatching { ConditionsProvider.fetchRecordingTides(tideDays, target.coordinate) } }
            }
            result
        }
    } else null
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Heading("釣行")
            TextLine(when {
                active == null -> "待機中"
                running && error == null -> "記録中"
                else -> "記録は中断中"
            }, Blue)
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                BasicText(japanDate(now, "HH:mm"), style = TextStyle(Ink, 39.sp, FontWeight.Bold))
                TextLine("現在時刻・日本時間", Muted)
            }
            active?.let {
                TextLine("開始時刻 " + japanDate(it.startedAt, "HH:mm"), Muted)
                TextLine(point?.let { fix -> "最終測位 " + japanDate(fix.at, "HH:mm:ss") } ?: "測位を待っています", Muted)
            }
            if (error != null) TextLine(error, Color(0xFF8D342A))
            if (active != null && !running) Action("記録を再試行", start, false)
            if (showConditions) {
                Divider()
                if (active == null) {
                    if (places.none(SavedPlace::isHome)) Action("登録地点を管理", onPlaces, false)
                    if (places.isNotEmpty()) Action("表示地点を選ぶ", { pickingPlace = true }, false)
                }
                when (target) {
                    null -> if (active != null) TextLine("現在地の天気・風・潮は測位後に表示します。", Muted)
                    else TextLine("登録地点の天気・風・潮を表示できます。", Muted)
                    is RecordingConditionsTarget.Saved -> TextLine(target.place.name + if (target.place.isHome) "（ホーム）" else "", Blue)
                    is RecordingConditionsTarget.Measured -> TextLine("現在地付近の天気・風・潮", Blue)
                }
                if (target != null) {
                    val data = conditions?.getOrNull()
                    if (conditions == null) TextLine("天気・風を取得中", Muted)
                    if (conditions?.isFailure == true) TextLine("天気・風を取得できませんでした。", Muted)
                    if (data != null) {
                        TextLine(data.weather?.value ?: "天気 未取得", Muted)
                        TextLine(data.wind?.value ?: "風 未取得", Muted)
                    }
                    if (conditions?.isFailure == true || data?.transientFailure() == true) {
                        Action("天気・風を再取得", { retryWeather++ }, false)
                    }
                    key(active?.id, active?.startedAt, tideDay) {
                        RecordingTidePager(tideDays, now, tides) { retryTides++ }
                    }
                }
            }
        }
        Action(if (active == null) "● 釣行を開始" else "■ 釣行を終了",
            if (active == null) start else ({ confirm = true }), active == null,
            Modifier.widthIn(max = 246.dp).fillMaxWidth().heightIn(min = 56.dp).align(Alignment.CenterHorizontally))
    }
    if (pickingPlace && active == null) SavedPlacePicker(places, { id ->
        selectedPlace = id
        pickingPlace = false
    }, { pickingPlace = false })
    if (confirm && active != null) AlertPanel("釣行を終了しますか？", "終了して保存", {
        confirm = false
        stop(active)
    }, { confirm = false })
}

@Composable
private fun RecordingTidePager(
    days: List<Long>, now: Long, result: Result<Map<Long, TideResult>>?, retry: () -> Unit
) {
    val pager = rememberPagerState(initialPage = RECORDING_TIDE_SIDE_DAYS) { days.size }
    TextLine("タイドグラフ 前後7日", Blue)
    TextLine("左右にスワイプして日付を切り替え", Muted)
    HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth()) { page ->
        val day = days[page]
        val today = day == days[RECORDING_TIDE_SIDE_DAYS]
        val tide = result?.getOrNull()?.get(day)
        val retryable = result?.isFailure == true ||
            (tide?.kind == DataKind.UNAVAILABLE && tide.source.contains("再取得可能"))
        Column(Modifier.fillMaxWidth().heightIn(min = 158.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            TextLine(japanDate(day, "M月d日（E）") + if (today) " 今日" else "")
            TextLine(tideNameAt(day), Muted)
            when {
                result == null -> TextLine("潮位を取得中", Muted)
                retryable || tide == null -> TextLine("潮位を取得できませんでした。", Muted)
                tide.points.size > 1 -> CurrentTide(tide.points, day, now.takeIf { today })
                tide.kind == DataKind.OUTSIDE_COVERAGE -> TextLine("潮位 対象外", Muted)
                else -> TextLine("この日の潮位データはありません。", Muted)
            }
            if (retryable) Action("潮位を再取得", retry, false)
        }
    }
}

@Composable
private fun CurrentTide(tide: List<TidePoint>, day: Long, now: Long?) {
    val axis = remember(tide) { LiveTideHeightAxis(tide.minOf { it.heightCm }, tide.maxOf { it.heightCm }) }
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = TextStyle(color = Muted, fontSize = 12.sp)
    val tickLabels = axis.ticksCm.map { tick ->
        tick to textMeasurer.measure("$tick cm", style = labelStyle, maxLines = 1, softWrap = false)
    }
    val density = LocalDensity.current
    val labelWidth = with(density) { tickLabels.maxOf { it.second.size.width }.toDp() }
    val labelHeight = with(density) { tickLabels.maxOf { it.second.size.height }.toDp() }
    val labelGutter = labelWidth + 6.dp
    val plotHeight = maxOf(86.dp, labelHeight * 4)
    val axisDescription = "潮位目盛り " + axis.ticksCm.asReversed().joinToString("、") + " cm"
    Canvas(Modifier.fillMaxWidth().height(plotHeight + labelHeight + 2.dp)
        .semantics { contentDescription = axisDescription }) {
        val dataStroke = 2.dp.toPx()
        val gridStroke = 1.dp.toPx()
        val gridColor = Muted.copy(alpha = 0.35f)
        val right = size.width - dataStroke / 2
        val left = labelGutter.toPx().coerceAtMost(right)
        val top = (labelHeight.toPx() + dataStroke) / 2
        fun xAt(fraction: Float) = left + fraction * (right - left)
        fun yAt(fraction: Float) = top + fraction * (size.height - 2 * top)

        for (fraction in liveTideGridFractions) {
            val x = xAt(fraction)
            drawLine(gridColor, Offset(x, yAt(0f)), Offset(x, yAt(1f)), gridStroke)
        }
        for ((tick, label) in tickLabels) {
            val y = yAt(axis.fractionFromTop(tick.toDouble()))
            drawLine(gridColor, Offset(left, y), Offset(right, y), gridStroke)
            drawText(label, topLeft = Offset(left - 6.dp.toPx() - label.size.width, y - label.size.height / 2f))
        }

        val path = Path()
        tide.forEachIndexed { index, point ->
            val x = xAt(liveTideDayFraction(point.at, day))
            val y = yAt(axis.fractionFromTop(point.heightCm))
            if (index == 0 || point.at - tide[index - 1].at != 3_600_000L) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, Blue, style = Stroke(width = dataStroke))
        if (now != null) {
            val x = xAt(liveTideDayFraction(now, day))
            drawLine(Color(0xFF9A4D19), Offset(x, yAt(0f)), Offset(x, yAt(1f)), dataStroke)
        }
    }
    Row(Modifier.fillMaxWidth().padding(start = labelGutter, end = 1.dp)) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) { TextLine("0時", Muted) }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { TextLine("12時", Muted) }
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { TextLine("24時", Muted) }
    }
    if (now != null) TextLine("橙線は現在時刻", Color(0xFF9A4D19))
}

@Composable
private fun SettingsScreen(
    carAddress: String?, conditions: Boolean, onCar: (String?) -> Unit,
    onConditions: (Boolean) -> Unit, onGear: () -> Unit, onPlaces: () -> Unit
) {
    val context = LocalContext.current
    var list by remember { mutableStateOf<List<Pair<String,String>>?>(null) }
    var bluetoothHelp by remember { mutableStateOf<String?>(null) }
    @SuppressLint("MissingPermission")
    fun showDevices() {
        val devices = runCatching {
            context.getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices.orEmpty()
                .map { it.address to (it.name ?: "名称未設定") }.sortedBy { it.second }
        }
        list = devices.getOrDefault(emptyList())
    }
    val bluetoothPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) showDevices() else bluetoothHelp = "車を選ぶには付近のデバイスへのアクセスを許可してください。"
    }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
        item {
            Heading("設定")
            Action("車載Bluetoothを選ぶ", {
                if (Build.VERSION.SDK_INT >= 31 &&
                    context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                    bluetoothPermission.launch(Manifest.permission.BLUETOOTH_CONNECT)
                } else showDevices()
            }, false)
            TextLine(if (carAddress == null) "車載機器 未選択" else "車載機器 選択済み・次回の記録から適用", Muted)
            bluetoothHelp?.let { TextLine(it, Muted) }
            Divider()
            Action(if (conditions) "釣行画面の天気・風・潮 オン" else "釣行画面の天気・風・潮 オフ", { onConditions(!conditions) }, false)
            Action("登録地点を管理", onPlaces, false)
            Action("タックルを管理", onGear, false)
            if (Build.VERSION.SDK_INT >= 33) Action("記録中の通知を許可", {
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }, false)
            TextLine("表示時刻 日本時間", Muted)
            TextLine("釣果の気象・海面水温の取得には、撮影日時と付近のおおまかな座標を外部データ提供元に送ります。", Muted)
            TextLine("釣行画面の気象取得には登録地点や測位場所のおおまかな座標を外部サービスに、地点検索には検索語を国土地理院に送ります。", Muted)
        }
    }
    list?.let { devices ->
        Dialog(onDismissRequest = { list = null }) {
            Column(Modifier.fillMaxWidth().background(Paper, RoundedCornerShape(14.dp)).padding(16.dp)
                .heightIn(max = 430.dp).verticalScroll(rememberScrollState())) {
                Heading("車載Bluetooth")
                if (devices.isEmpty()) TextLine("Androidの設定で車載機器とのペアリングを済ませてください。", Muted)
                devices.forEach { (address,name) ->
                    Action(if (address == carAddress) "✓ $name" else name, { onCar(address); list = null }, false)
                }
                Action("選択を解除", { onCar(null); list = null }, false)
                Action("閉じる", { list = null }, false)
            }
        }
    }
}

@Composable
private fun SearchPanel(query: String, day: String, dismiss: () -> Unit, apply: (String,String) -> Unit) {
    var keyword by remember { mutableStateOf(query) }
    var date by remember { mutableStateOf(day) }
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Row(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxHeight().weight(4f).background(Paper).verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Heading("釣行を検索")
                JournalInput("場所・魚種・ルアー・メモ", keyword, { keyword = it })
                JournalInput("釣行日（年-月-日）", date, { date = it })
                Action("検索", { apply(keyword,date) })
                Action("条件を解除", { apply("","") }, false)
                Action("閉じる", dismiss, false)
            }
            Box(Modifier.fillMaxHeight().weight(1f).clickable(onClick = dismiss, onClickLabel = "検索を閉じる"))
        }
    }
}

@Composable
internal fun Heading(value: String) =
    BasicText(value, style = TextStyle(Ink, 25.sp, FontWeight.Bold))

@Composable
internal fun TextLine(value: String, color: Color = Ink) =
    BasicText(value, style = TextStyle(color, 14.sp, lineHeight = 20.sp))

@Composable
internal fun Divider() {
    Spacer(Modifier.fillMaxWidth().height(1.dp).background(Rule))
}

@Composable
internal fun Action(label: String, action: () -> Unit, filled: Boolean = true, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(100)
    Box(modifier.heightIn(min = 48.dp).clip(shape).background(if (filled) Blue else Color.Transparent)
        .then(if (filled) Modifier else Modifier.border(1.dp, Blue, shape))
        .clickable(role = Role.Button, onClick = action).padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center) {
        BasicText(label, style = TextStyle(if (filled) White else Blue, 13.sp, FontWeight.Bold, textAlign = TextAlign.Center))
    }
}

@Composable
internal fun JournalInput(label: String, value: String, set: (String) -> Unit, singleLine: Boolean = true) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        TextLine(label, Muted)
        BasicTextField(value, set,
            Modifier.fillMaxWidth().heightIn(min = 48.dp).border(1.dp, Rule, RoundedCornerShape(6.dp))
                .background(White).semantics { contentDescription = label }.padding(11.dp), singleLine = singleLine, textStyle = TextStyle(Ink, 16.sp))
    }
}

@Composable
private fun AlertPanel(title: String, positive: String, onPositive: () -> Unit, cancel: (() -> Unit)?) {
    Dialog(onDismissRequest = cancel ?: onPositive) {
        Column(Modifier.fillMaxWidth().background(Paper, RoundedCornerShape(14.dp)).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Heading(title)
            Action(positive, onPositive, modifier = Modifier.fillMaxWidth())
            if (cancel != null) Action("記録を続ける", cancel, false, Modifier.fillMaxWidth())
        }
    }
}

@Composable
internal fun <T> loadState(initial: T, vararg keys: Any?, load: suspend () -> T): State<T> {
    val result = remember { mutableStateOf(initial) }
    LaunchedEffect(*keys) { result.value = load() }
    return result
}

@Composable
internal fun RecordMenu(subject: String, onEdit: (() -> Unit)?, deleteExplanation: String, onDelete: (() -> Unit)?) {
    var state by rememberSaveable { mutableStateOf(RecordMenuState.CLOSED) }
    val canDelete = onDelete != null
    fun dispatch(event: RecordMenuEvent) {
        val transition = state.handle(event, canDelete)
        state = transition.state
        when (transition.action) {
            RecordMenuAction.EDIT -> onEdit?.invoke()
            RecordMenuAction.DELETE -> onDelete?.invoke()
            null -> Unit
        }
    }
    val danger = Color(0xFF892E2A)
    Box {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(24.dp))
            .semantics { contentDescription = subject + "の操作メニュー" }
            .clickable(role = Role.Button) { dispatch(RecordMenuEvent.TOGGLE) }, contentAlignment = Alignment.Center) {
            BasicText("⋮", style = TextStyle(Blue, 25.sp, FontWeight.Bold))
        }
        if (state == RecordMenuState.OPEN) Popup(
            alignment = Alignment.TopEnd,
            offset = IntOffset(0, with(LocalDensity.current) { 48.dp.roundToPx() }),
            onDismissRequest = { dispatch(RecordMenuEvent.DISMISS) },
            properties = PopupProperties(focusable = true),
        ) {
            val shape = RoundedCornerShape(8.dp)
            Column(Modifier.width(164.dp).background(White, shape).border(1.dp, Rule, shape)) {
                if (onEdit != null) MenuOption("編集", Ink) { dispatch(RecordMenuEvent.EDIT) }
                if (canDelete) MenuOption("削除", danger) { dispatch(RecordMenuEvent.REQUEST_DELETE) }
            }
        }
    }
    if (state == RecordMenuState.CONFIRMING_DELETE && canDelete) Dialog(onDismissRequest = { dispatch(RecordMenuEvent.DISMISS) }) {
        Column(Modifier.fillMaxWidth().background(Paper, RoundedCornerShape(14.dp)).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Heading(subject + "を削除しますか？")
            TextLine(deleteExplanation, Muted)
            Action("キャンセル", { dispatch(RecordMenuEvent.DISMISS) }, filled = false, modifier = Modifier.fillMaxWidth())
            BasicText("削除する", Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .clip(RoundedCornerShape(24.dp)).background(danger)
                .clickable(role = Role.Button) { dispatch(RecordMenuEvent.CONFIRM_DELETE) }.padding(12.dp),
                style = TextStyle(White, 14.sp, FontWeight.Bold, textAlign = TextAlign.Center))
        }
    }
}

@Composable
private fun MenuOption(label: String, color: Color, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
        BasicText(label, style = TextStyle(color, 15.sp, FontWeight.Medium))
    }
}
