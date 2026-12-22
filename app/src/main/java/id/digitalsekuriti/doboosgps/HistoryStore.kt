package id.digitalsekuriti.doboosgps

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Riwayat scan, disimpan lokal di HP saja. */
class HistoryStore(context: Context) {
    private val prefs = context.getSharedPreferences("scan_history", Context.MODE_PRIVATE)

    fun load(): List<ScanItem> = runCatching {
        val array = JSONArray(prefs.getString("items", "[]"))
        List(array.length()) { i ->
            val o = array.getJSONObject(i)
            ScanItem(o.getString("value"), o.getString("format"), o.getLong("time"))
        }
    }.getOrDefault(emptyList())

    fun save(items: List<ScanItem>) {
        val array = JSONArray()
        items.forEach {
            array.put(JSONObject().put("value", it.value).put("format", it.format).put("time", it.time))
        }
        prefs.edit().putString("items", array.toString()).apply()
    }
}
