package dev.anglersroute

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun SavedPlacesScreen(
    places: List<SavedPlace>, onAdd: () -> Unit, onEdit: (Long) -> Unit, onHome: (Long) -> Unit,
    onDelete: (Long) -> Unit, onBack: () -> Unit
) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Action("‹ 戻る", onBack, false)
            Heading("登録地点")
            Action("地点を追加", onAdd)
            if (places.isEmpty()) TextLine("地点名を検索して登録できます。", Muted)
        }
        items(places, key = SavedPlace::id) { place ->
            Divider()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    TextLine(place.name)
                    TextLine(place.location.name, Muted)
                    if (place.isHome) TextLine("ホーム", Muted)
                }
                RecordMenu(place.name, { onEdit(place.id) },
                    if (place.isHome) "この地点を削除すると、ホーム設定も解除されます。" else "この登録地点を削除します。",
                    { onDelete(place.id) })
            }
            if (!place.isHome) Action("ホームに設定", { onHome(place.id) }, false)
        }
    }
}

private class PlaceSearchRequest(val query: String)

private val placeResultSaver = listSaver<PlaceSearchResult?, Any>(
    save = { result -> result?.let { listOf(it.name, it.coordinate.latitude, it.coordinate.longitude) }.orEmpty() },
    restore = { values -> PlaceSearchResult(values[0] as String, Coordinate(values[1] as Double, values[2] as Double)) },
)

@Composable
internal fun SavedPlaceEditor(
    place: SavedPlace?, onSave: (String, PlaceSearchResult) -> Unit, onBack: () -> Unit
) {
    var name by rememberSaveable { mutableStateOf(place?.name.orEmpty()) }
    var query by rememberSaveable { mutableStateOf("") }
    var location by rememberSaveable(stateSaver = placeResultSaver) { mutableStateOf(place?.location) }
    var request by remember { mutableStateOf<PlaceSearchRequest?>(null) }
    val search = request?.let { pending ->
        key(pending) {
            val result by loadState<Result<List<PlaceSearchResult>>?>(null, pending) {
                withContext(Dispatchers.IO) { runCatching { PlaceSearchProvider.search(pending.query) } }
            }
            result
        }
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Action("‹ 戻る", onBack, false)
            Heading(if (place == null) "地点を追加" else "地点を編集")
            JournalInput("登録名", name, { name = it })
            location?.let { TextLine("選択した地点  " + it.name, Muted) }
            JournalInput("地点名で検索", query, { query = it; request = null })
            TextLine("検索先  国土地理院", Muted)
            Action("検索", { if (query.isNotBlank()) request = PlaceSearchRequest(query) }, false)
            if (request != null && search == null) TextLine("検索中", Muted)
            if (search?.isFailure == true) TextLine("検索できませんでした。通信を確認して再検索してください。", Muted)
            if (search?.getOrNull()?.isEmpty() == true) {
                TextLine("候補が見つかりません。都道府県や近くの市町村で検索してください。", Muted)
            }
        }
        items(search?.getOrNull().orEmpty()) { result ->
            Action(result.name, {
                location = result
                if (name.isBlank()) name = result.name
                request = null
            }, false, Modifier.fillMaxWidth())
        }
        item {
            val selected = location
            if (selected != null && name.isNotBlank()) Action("保存", { onSave(name, selected) })
        }
    }
}

@Composable
internal fun SavedPlacePicker(places: List<SavedPlace>, onSelect: (Long) -> Unit, onBack: () -> Unit) {
    Dialog(onDismissRequest = onBack) {
        LazyColumn(
            Modifier.fillMaxWidth().heightIn(max = 430.dp).background(Paper, RoundedCornerShape(14.dp)),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item { Heading("表示地点") }
            items(places, key = SavedPlace::id) { place ->
                Action(place.name + if (place.isHome) "（ホーム）" else "", { onSelect(place.id) }, false, Modifier.fillMaxWidth())
            }
            item { Action("閉じる", onBack, false) }
        }
    }
}
