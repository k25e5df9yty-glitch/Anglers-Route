package dev.anglersroute

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

class JournalStore private constructor(private val context: Context) :
    SQLiteOpenHelper(context, "fishing-journal.db", null, 3) {

    private val preferences = context.getSharedPreferences("journal-settings", Context.MODE_PRIVATE)
    private val mutableChanges = MutableStateFlow(0L)
    val changes = mutableChanges.asStateFlow()
    private val mutableRecordingError = MutableStateFlow<String?>(null)
    val recordingError = mutableRecordingError.asStateFlow()
    private val mutableRecordingRunning = MutableStateFlow(false)
    val recordingRunning = mutableRecordingRunning.asStateFlow()
    private val mutableCurrentTrip by lazy { MutableStateFlow(activeTrip()) }
    val currentTrip by lazy { mutableCurrentTrip.asStateFlow() }
    private val mutablePlaces by lazy { MutableStateFlow(savedPlaces()) }
    internal val placesState by lazy { mutablePlaces.asStateFlow() }

    fun setRecordingRunning(running: Boolean) { mutableRecordingRunning.value = running }

    fun setRecordingError(message: String?) { mutableRecordingError.value = message }

    override fun onConfigure(db: SQLiteDatabase) { db.setForeignKeyConstraintsEnabled(true) }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE trips(id INTEGER PRIMARY KEY, started INTEGER NOT NULL, ended INTEGER, vehicle TEXT, place TEXT NOT NULL DEFAULT '', memo TEXT NOT NULL DEFAULT '', route_deleted INTEGER NOT NULL DEFAULT 0)")
        db.execSQL("CREATE TABLE points(trip INTEGER NOT NULL REFERENCES trips(id), at INTEGER NOT NULL, lat REAL NOT NULL, lon REAL NOT NULL, accuracy REAL NOT NULL, speed REAL, car TEXT NOT NULL, gap INTEGER NOT NULL, PRIMARY KEY(trip, at))")
        db.execSQL("CREATE TABLE trip_conditions(trip INTEGER NOT NULL REFERENCES trips(id), day INTEGER NOT NULL, data TEXT NOT NULL, PRIMARY KEY(trip,day))")
        db.execSQL("CREATE TABLE catches(id INTEGER PRIMARY KEY, trip INTEGER REFERENCES trips(id), photo TEXT NOT NULL, at INTEGER, lat REAL, lon REAL, species TEXT NOT NULL, length REAL, weight REAL, water REAL, gear TEXT NOT NULL, memo TEXT NOT NULL, conditions TEXT)")
        db.execSQL("CREATE INDEX catches_by_trip ON catches(trip, at)")
        db.execSQL("CREATE TABLE parking(trip INTEGER NOT NULL REFERENCES trips(id), at INTEGER NOT NULL, lat REAL NOT NULL, lon REAL NOT NULL, confirmed INTEGER NOT NULL, rejected INTEGER NOT NULL, PRIMARY KEY(trip, at))")
        db.execSQL("CREATE TABLE notes(id INTEGER PRIMARY KEY, trip INTEGER NOT NULL REFERENCES trips(id), at INTEGER NOT NULL, lat REAL NOT NULL, lon REAL NOT NULL, text TEXT NOT NULL)")
        createSavedPlaces(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) db.execSQL("ALTER TABLE trips ADD COLUMN route_deleted INTEGER NOT NULL DEFAULT 0")
        if (oldVersion < 3) createSavedPlaces(db)
    }

    private fun createSavedPlaces(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE saved_places(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, location_name TEXT NOT NULL, lat REAL NOT NULL, lon REAL NOT NULL, is_home INTEGER NOT NULL DEFAULT 0 CHECK(is_home IN (0, 1)))")
        db.execSQL("CREATE UNIQUE INDEX one_home_place ON saved_places(is_home) WHERE is_home=1")
    }

    private fun changed() { synchronized(mutableChanges) { mutableChanges.value++ } }

    fun activeTrip(): Trip? = query("SELECT * FROM trips WHERE ended IS NULL", read = Cursor::toTrip).singleOrNull()
    internal fun savedPlaces(): List<SavedPlace> = query("SELECT * FROM saved_places ORDER BY is_home DESC, id") {
        SavedPlace(it.long("id"), it.string("name"), PlaceSearchResult(it.string("location_name"), requireNotNull(it.coordinate())), it.long("is_home") == 1L)
    }

    @Synchronized
    internal fun savePlace(id: Long?, name: String, location: PlaceSearchResult): Boolean {
        val label = name.trim()
        if (label.isEmpty()) return false
        val values = ContentValues().apply {
            put("name", label)
            put("location_name", location.name)
            coordinate(location.coordinate)
        }
        val database = writableDatabase
        val saved = if (id == null) database.insertOrThrow("saved_places", null, values) > 0
        else database.update("saved_places", values, "id=?", arrayOf(id.toString())) == 1
        if (saved) mutablePlaces.value = savedPlaces()
        return saved
    }

    @Synchronized
    internal fun setHomePlace(id: Long): Boolean {
        val database = writableDatabase
        database.beginTransaction()
        try {
            database.execSQL("UPDATE saved_places SET is_home=0 WHERE is_home=1 AND id<>?", arrayOf(id))
            val values = ContentValues().apply { put("is_home", 1) }
            if (database.update("saved_places", values, "id=?", arrayOf(id.toString())) != 1) return false
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
        mutablePlaces.value = savedPlaces()
        return true
    }

    @Synchronized
    internal fun deletePlace(id: Long): Boolean {
        val deleted = writableDatabase.delete("saved_places", "id=?", arrayOf(id.toString())) == 1
        if (deleted) mutablePlaces.value = savedPlaces()
        return deleted
    }

    fun trips(): List<Trip> = query("SELECT * FROM trips ORDER BY started DESC, id DESC", read = Cursor::toTrip)
    fun points(id: Long): List<TrackPoint> = query("SELECT * FROM points WHERE trip=? ORDER BY at", id, read = Cursor::toPoint)
    fun lastPoint(id: Long): TrackPoint? =
        query("SELECT * FROM points WHERE trip=? ORDER BY at DESC LIMIT 1", id, read = Cursor::toPoint).singleOrNull()

    @Synchronized
    fun beginTrip(at: Long): Trip {
        activeTrip()?.let { return it }
        val id = writableDatabase.insertOrThrow("trips", null, ContentValues().apply { put("started", at); put("vehicle", carAddress()) })
        val trip = Trip(id, at, null)
        mutableCurrentTrip.value = trip
        changed()
        return trip
    }

    @Synchronized
    fun finishTrip(id: Long, at: Long): Boolean {
        val result = writableDatabase.update("trips", ContentValues().apply { put("ended", at) },
            "id=? AND ended IS NULL AND started<=?", arrayOf(id.toString(), at.toString())) == 1
        if (result) {
            mutableCurrentTrip.value = null
            changed()
        }
        return result
    }

    fun updateTrip(id: Long, place: String, memo: String): Boolean {
        val saved = writableDatabase.update("trips", ContentValues().apply {
            put("place", place.trim()); put("memo", memo.trim())
        }, "id=?", arrayOf(id.toString())) == 1
        if (saved) changed()
        return saved
    }

    @Synchronized
    fun appendPoint(id: Long, point: TrackPoint): Boolean {
        val active = activeTrip()
        if (active?.id != id || point.at < active.startedAt) return false
        val inserted = writableDatabase.insertWithOnConflict("points", null, ContentValues().apply {
            put("trip", id); put("at", point.at); coordinate(point.coordinate)
            put("accuracy", point.accuracyM); put("speed", point.speedMps)
            put("car", point.car.name); put("gap", point.breakBefore)
        }, SQLiteDatabase.CONFLICT_IGNORE) != -1L
        if (inserted) changed()
        return inserted
    }

    fun catches(): List<Catch> = query("SELECT * FROM catches ORDER BY at DESC, id DESC", read = Cursor::toCatch)

    @Synchronized
    fun saveCatch(item: Catch): Long {
        val db = writableDatabase
        val id: Long
        db.beginTransaction()
        try {
            val previous = if (item.id == 0L) null else query("SELECT * FROM catches WHERE id=?", item.id, read = Cursor::toCatch).single()
            val values = ContentValues().apply {
                put("trip", item.tripId); put("photo", item.photo); put("at", item.at); coordinate(item.coordinate)
                put("species", item.species.trim()); put("length", item.lengthCm); put("weight", item.weightG); put("water", item.waterTemperatureC)
                put("gear", JSONObject(item.gear.mapKeys { it.key.name }).toString()); put("memo", item.memo.trim())
                if (previous != null && (previous.at != item.at || previous.coordinate != item.coordinate)) putNull("conditions")
            }
            id = if (previous == null) db.insertOrThrow("catches", null, values) else {
                check(db.update("catches", values, "id=?", arrayOf(item.id.toString())) == 1)
                val previousTrip = previous.tripId
                if (previousTrip != null && previousTrip != item.tripId) pruneTripWithoutRecords(db, previousTrip)
                item.id
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        changed()
        return id
    }

    @Synchronized
    fun deleteCatch(id: Long): Boolean {
        val db = writableDatabase
        val item: Catch
        val shared: Boolean
        db.beginTransaction()
        try {
            item = query("SELECT * FROM catches WHERE id=?", id, read = Cursor::toCatch).singleOrNull()
                ?: return false
            shared = db.rawQuery("SELECT 1 FROM catches WHERE photo=? AND id<>? LIMIT 1",
                arrayOf(item.photo, id.toString())).use { it.moveToFirst() }
            if (db.delete("catches", "id=?", arrayOf(id.toString())) != 1) return false
            item.tripId?.let { pruneTripWithoutRecords(db, it) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        if (!shared) runCatching { context.catchPhoto(item.photo)?.delete() }
        changed()
        return true
    }

    private fun pruneTripWithoutRecords(db: SQLiteDatabase, id: Long) {
        db.delete("trips", "id=? AND ended IS NOT NULL AND route_deleted=1 AND NOT EXISTS (SELECT 1 FROM catches WHERE catches.trip=trips.id)",
            arrayOf(id.toString()))
    }

    @Synchronized
    fun deleteTrip(id: Long): Boolean {
        val db = writableDatabase
        val args = arrayOf(id.toString())
        val deleted: Boolean
        db.beginTransaction()
        try {
            val ended = db.rawQuery("SELECT 1 FROM trips WHERE id=? AND ended IS NOT NULL", args)
                .use { it.moveToFirst() }
            if (!ended) return false

            db.execSQL("UPDATE catches SET trip=NULL WHERE trip=?", args)
            deleteRouteData(db, args)
            deleted = db.delete("trips", "id=? AND ended IS NOT NULL", args) == 1
            if (deleted) db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        if (deleted) changed()
        return deleted
    }

    @Synchronized
    internal fun deleteRoute(id: Long): RouteDeletion? {
        val db = writableDatabase
        val args = arrayOf(id.toString())
        val deletion: RouteDeletion
        db.beginTransaction()
        try {
            val trip = query("SELECT * FROM trips WHERE id=?", id, read = Cursor::toTrip).singleOrNull()
                ?: return null
            val hasCatches = db.rawQuery("SELECT 1 FROM catches WHERE trip=? LIMIT 1", args)
                .use { it.moveToFirst() }
            deletion = trip.routeDeletion(hasCatches) ?: return null
            deleteRouteData(db, args)
            val affected = when (deletion) {
                RouteDeletion.KEEP_TRIP -> db.update("trips", ContentValues().apply { put("route_deleted", 1) }, "id=?", args)
                RouteDeletion.REMOVE_TRIP -> db.delete("trips", "id=?", args)
            }
            if (affected != 1) return null
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        changed()
        return deletion
    }

    private fun deleteRouteData(db: SQLiteDatabase, args: Array<String>) {
        db.execSQL("DELETE FROM points WHERE trip=?", args)
        db.execSQL("DELETE FROM trip_conditions WHERE trip=?", args)
        db.execSQL("DELETE FROM parking WHERE trip=?", args)
        db.execSQL("DELETE FROM notes WHERE trip=?", args)
    }

    fun deleteNote(tripId: Long, noteId: Long): Boolean {
        val deleted = writableDatabase.delete("notes", "trip=? AND id=?",
            arrayOf(tripId.toString(), noteId.toString())) == 1
        if (deleted) changed()
        return deleted
    }

    fun conditions(id: Long): CatchConditions? =
        query("SELECT conditions FROM catches WHERE id=?", id) { row -> row.stringOrNull("conditions")?.let(::decodeConditions) }.firstOrNull()

    @Synchronized
    fun saveConditions(item: Catch, conditions: CatchConditions): Boolean {
        val current = query("SELECT * FROM catches WHERE id=?", item.id, read = Cursor::toCatch).singleOrNull()
        if (current == null || current.photo != item.photo || current.at != item.at || current.coordinate != item.coordinate) return false
        writableDatabase.update("catches", ContentValues().apply { put("conditions", encodeConditions(conditions)) },
            "id=?", arrayOf(item.id.toString()))
        changed()
        return true
    }

    fun tripConditions(id: Long): CatchConditions? {
        val days = query("SELECT data FROM trip_conditions WHERE trip=? ORDER BY day", id) { decodeConditions(it.string("data")) }
        val first = days.firstOrNull { it.tide.isNotEmpty() } ?: days.firstOrNull() ?: return null
        return first.copy(tide = days.filter { it.tideSource == first.tideSource }.flatMap { it.tide }.distinctBy { it.at })
    }

    fun tripDayConditions(id: Long, day: Long): CatchConditions? =
        query("SELECT data FROM trip_conditions WHERE trip=? AND day=?", id, day) { decodeConditions(it.string("data")) }.singleOrNull()

    @Synchronized
    fun saveTripConditions(trip: Trip, day: Long, conditions: CatchConditions) {
        val expected = query("SELECT * FROM trips WHERE id=?", trip.id, read = Cursor::toTrip).singleOrNull()
        if (expected?.startedAt != trip.startedAt || expected.endedAt != trip.endedAt || expected.routeDeleted) return
        writableDatabase.insertWithOnConflict("trip_conditions", null, ContentValues().apply {
            put("trip", trip.id); put("day", day); put("data", encodeConditions(conditions))
        }, SQLiteDatabase.CONFLICT_REPLACE)
        changed()
    }

    fun tripConditionTargets(): List<Pair<Trip, Coordinate>> = query(
        """SELECT t.*,p.lat,p.lon FROM trips t JOIN points p ON p.trip=t.id
           WHERE t.ended IS NOT NULL AND p.at=(SELECT MIN(first.at) FROM points first WHERE first.trip=t.id AND first.accuracy<=50)
           ORDER BY t.started DESC"""
    ) { it.toTrip() to requireNotNull(it.coordinate()) }

    fun parking(id: Long, points: List<TrackPoint>): List<ParkingCandidate> {
        val overrides = query("SELECT * FROM parking WHERE trip=?", id) {
            ParkingCandidate(it.long("at"), requireNotNull(it.coordinate()), it.long("confirmed") == 1L, it.long("rejected") == 1L)
        }
        return (detectParking(points).associateBy { it.at } + overrides.associateBy { it.at })
            .values.filterNot { it.rejected }.sortedBy { it.at }
    }

    @Synchronized
    fun saveParking(id: Long, item: ParkingCandidate) {
        if (!hasRoute(id)) return
        writableDatabase.insertWithOnConflict("parking", null, ContentValues().apply {
            put("trip", id); put("at", item.at); coordinate(item.coordinate)
            put("confirmed", item.confirmed); put("rejected", item.rejected)
        }, SQLiteDatabase.CONFLICT_REPLACE)
        changed()
    }

    fun notes(id: Long): List<PointNote> = query("SELECT * FROM notes WHERE trip=? ORDER BY at", id) {
        PointNote(it.long("id"), it.long("at"), requireNotNull(it.coordinate()), it.string("text"))
    }

    @Synchronized
    fun saveNote(id: Long, item: PointNote): Boolean {
        val text = item.text.trim()
        if (text.isEmpty() || !hasRoute(id)) return false
        val values = ContentValues().apply { put("text", text) }
        val saved = if (item.id == 0L) {
            values.put("trip", id)
            values.put("at", item.at)
            values.coordinate(item.coordinate)
            writableDatabase.insertOrThrow("notes", null, values) != -1L
        } else {
            writableDatabase.update("notes", values, "trip=? AND id=?", arrayOf(id.toString(), item.id.toString())) == 1
        }
        if (saved) changed()
        return saved
    }

    private fun hasRoute(id: Long): Boolean =
        query("SELECT 1 FROM trips WHERE id=? AND route_deleted=0", id) { true }.isNotEmpty()

    fun tripVehicle(id: Long): String? =
        query("SELECT vehicle FROM trips WHERE id=?", id) { it.stringOrNull("vehicle") }.firstOrNull()

    fun carAddress(): String? = preferences.getString("car", null)
    fun setCarAddress(value: String?) { preferences.edit().putString("car", value).apply(); changed() }
    fun showConditions(): Boolean = preferences.getBoolean("conditions", true)
    fun setShowConditions(value: Boolean) { preferences.edit().putBoolean("conditions", value).apply(); changed() }
    fun catalog(): Map<GearKind, List<String>> = GearKind.entries.associateWith { kind ->
        val entries = JSONArray(preferences.getString(kind.name, "[]"))
        List(entries.length()) { entries.getString(it) }
    }
    fun updateGear(kind: GearKind, name: String, remove: Boolean = false) {
        val label = name.trim()
        if (label.isEmpty()) return
        val previous = catalog().getValue(kind)
        val values = if (remove) previous - label else (previous + label).distinct()
        preferences.edit().putString(kind.name, JSONArray(values).toString()).apply()
        changed()
    }

    fun resolveTrip(at: Long?, coordinate: Coordinate?, now: Long = System.currentTimeMillis()): Pair<Long?, Coordinate?> {
        val matching = at?.let { time -> trips().singleOrNull { time in it.startedAt..(it.endedAt ?: now) } }
        val point = if (at != null && coordinate == null && matching != null) nearestPoint(matching.id, at) else null
        if (at != null && coordinate != null && matching != null) {
            val nearby = nearestPoint(matching.id, at)
            if (nearby != null && !plausibleCatchLocation(coordinate, nearby)) return null to coordinate
        }
        return matching?.id to (coordinate ?: point)
    }

    fun nearestPoint(id: Long, at: Long): Coordinate? {
        val previous = query("SELECT * FROM points WHERE trip=? AND at<=? ORDER BY at DESC LIMIT 1", id, at,
            read = Cursor::toPoint).singleOrNull()
        val next = query("SELECT * FROM points WHERE trip=? AND at>? ORDER BY at LIMIT 1", id, at,
            read = Cursor::toPoint).singleOrNull()
        return photoRoutePosition(at, previous, next)
    }

    private inline fun <T> query(sql: String, vararg args: Long, read: (Cursor) -> T): List<T> =
        readableDatabase.rawQuery(sql, args.map(Long::toString).toTypedArray()).use { rows ->
            buildList { while (rows.moveToNext()) add(read(rows)) }
        }

    companion object {
        @Volatile private var shared: JournalStore? = null
        fun get(context: Context): JournalStore = shared ?: synchronized(this) {
            shared ?: JournalStore(context.applicationContext).also { shared = it }
        }
    }
}

private fun ContentValues.coordinate(value: Coordinate?) {
    put("lat", value?.latitude)
    put("lon", value?.longitude)
}
private fun Cursor.string(name: String) = getString(getColumnIndexOrThrow(name))
private fun Cursor.stringOrNull(name: String) = getColumnIndexOrThrow(name).let { if (isNull(it)) null else getString(it) }
private fun Cursor.long(name: String) = getLong(getColumnIndexOrThrow(name))
private fun Cursor.longOrNull(name: String) = getColumnIndexOrThrow(name).let { if (isNull(it)) null else getLong(it) }
private fun Cursor.doubleOrNull(name: String) = getColumnIndexOrThrow(name).let { if (isNull(it)) null else getDouble(it) }
private fun Cursor.coordinate(): Coordinate? = doubleOrNull("lat")?.let { lat -> doubleOrNull("lon")?.let { Coordinate(lat, it) } }
private fun Cursor.toTrip() = Trip(long("id"), long("started"), longOrNull("ended"), string("place"), string("memo"), long("route_deleted") == 1L)
private fun Cursor.toPoint() = TrackPoint(long("at"), requireNotNull(coordinate()),
    requireNotNull(doubleOrNull("accuracy")).toFloat(), doubleOrNull("speed")?.toFloat(), CarState.valueOf(string("car")), long("gap") == 1L)
private fun Cursor.toCatch(): Catch {
    val snapshot = JSONObject(string("gear"))
    val gear = GearKind.entries.mapNotNull { key -> if (snapshot.has(key.name)) key to snapshot.getString(key.name) else null }.toMap()
    return Catch(long("id"), longOrNull("trip"), string("photo"), longOrNull("at"), coordinate(), string("species"),
        doubleOrNull("length"), doubleOrNull("weight"), gear, string("memo"), doubleOrNull("water"))
}

private fun encodeConditions(item: CatchConditions): String = JSONObject().apply {
    fun add(key: String, value: ConditionValue?) {
        if (value == null) return
        put(key, JSONObject().put("value", value.value ?: JSONObject.NULL).put("kind", value.kind.name).put("source", value.source))
    }
    add("weather", item.weather); add("wind", item.wind); add("water", item.waterTemperature)
    add("moon", item.moonAge); add("tideName", item.tideName)
    put("tide", JSONArray().apply { item.tide.forEach { put(JSONArray(listOf(it.at, it.heightCm))) } })
    put("tideKind", item.tideKind.name); put("tideSource", item.tideSource)
}.toString()

private fun decodeConditions(encoded: String): CatchConditions {
    val json = JSONObject(encoded)
    fun value(key: String): ConditionValue? = json.optJSONObject(key)?.let {
        ConditionValue(if (it.isNull("value")) null else it.getString("value"), DataKind.valueOf(it.getString("kind")), it.getString("source"))
    }
    val series = json.getJSONArray("tide")
    val tide = List(series.length()) { index -> series.getJSONArray(index).let { TidePoint(it.getLong(0), it.getDouble(1)) } }
    return CatchConditions(value("weather"), value("wind"), value("water"), value("moon"), value("tideName"),
        tide, DataKind.valueOf(json.getString("tideKind")), json.getString("tideSource"))
}
