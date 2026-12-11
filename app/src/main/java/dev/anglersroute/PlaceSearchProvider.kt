package dev.anglersroute

import org.json.JSONArray
import java.net.URLEncoder

internal object PlaceSearchProvider {
    fun search(query: String): List<PlaceSearchResult> {
        val keyword = query.trim()
        val encoded = URLEncoder.encode(keyword, "UTF-8")
        val json = JSONArray(downloadConditionData("https://msearch.gsi.go.jp/address-search/AddressSearch?q=$encoded"))
        return (0 until json.length()).mapNotNull { index ->
            val item = json.optJSONObject(index) ?: return@mapNotNull null
            val name = item.optJSONObject("properties")?.optString("title")?.trim().orEmpty()
            val coordinates = item.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return@mapNotNull null
            val longitude = coordinates.optDouble(0)
            val latitude = coordinates.optDouble(1)
            runCatching { PlaceSearchResult(name, Coordinate(latitude, longitude)) }.getOrNull()
        }.distinct().sortedWith(compareBy<PlaceSearchResult> { result ->
            val index = result.name.indexOf(keyword)
            if (index < 0) Int.MAX_VALUE else index
        }.thenBy { it.name.length }).take(20)
    }
}
