package id.digitalsekuriti.tenere

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

data class Favorite(val id: Long, val name: String, val point: GeoPoint)

private const val MAX_NAME = 40

fun cleanName(name: String): String = name.replace(Regex("\\s+"), " ").trim().take(MAX_NAME).trim()

/** Selisih sekitar 1 meter dianggap titik yang sama, karena peta membulatkan posisinya. */
fun List<Favorite>.at(point: GeoPoint): Favorite? =
    firstOrNull { abs(it.point.lat - point.lat) < 0.00001 && abs(it.point.lng - point.lng) < 0.00001 }

/** Terbaru di atas; id dibuat unik walau dua titik disimpan di waktu yang sama. */
fun List<Favorite>.added(name: String, point: GeoPoint, now: Long): List<Favorite> =
    listOf(Favorite(maxOf(now, (maxOfOrNull { it.id } ?: 0) + 1), cleanName(name), point)) + this

fun List<Favorite>.renamed(id: Long, name: String): List<Favorite> =
    map { if (it.id == id) it.copy(name = cleanName(name)) else it }

/** Lokasi favorit, disimpan lokal di HP saja. */
class FavoriteStore(context: Context) {
    private val prefs = context.getSharedPreferences("favorites", Context.MODE_PRIVATE)

    fun load(): List<Favorite> = runCatching {
        val array = JSONArray(prefs.getString("items", "[]"))
        (0 until array.length()).mapNotNull { i ->
            val o = array.getJSONObject(i)
            parsePoint(o.getString("point"))?.let { Favorite(o.getLong("id"), o.getString("name"), it) }
        }
    }.getOrDefault(emptyList())

    fun save(items: List<Favorite>) {
        val array = JSONArray()
        items.forEach {
            array.put(JSONObject().put("id", it.id).put("name", it.name).put("point", it.point.toString()))
        }
        prefs.edit().putString("items", array.toString()).apply()
    }
}

@Composable
fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    fun save() { if (cleanName(name).isNotEmpty()) onSave(name) }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                name, { name = it.take(MAX_NAME) }, Modifier.focusRequester(focus),
                singleLine = true,
                label = { Text("Name") },
                placeholder = { Text("Office, Home, ...") },
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { save() }),
            )
        },
        confirmButton = { TextButton(::save, enabled = cleanName(name).isNotEmpty()) { Text("Save") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoritesSheet(items: List<Favorite>, onDismiss: () -> Unit, onPick: (Favorite) -> Unit, onChange: (List<Favorite>) -> Unit) {
    var renaming by remember { mutableStateOf<Favorite?>(null) }
    var deleting by remember { mutableStateOf<Favorite?>(null) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SheetHeader("Favorites", null, onDismiss)
            if (items.isEmpty()) {
                Text(
                    "No favorites yet. Move the map to a place, then tap the star to save it.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                RowGroup {
                    LazyColumn {
                        items(items, key = { it.id }) { item ->
                            Row(
                                Modifier.fillMaxWidth().clickable { onPick(item) }.padding(start = 16.dp, end = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                                    Text(item.name, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        item.point.toString(),
                                        fontSize = 13.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                val container = MaterialTheme.colorScheme.surfaceContainerHighest
                                CircleButton(
                                    R.drawable.ic_edit, "Rename ${item.name}", { renaming = item },
                                    size = 34.dp, container = container,
                                )
                                CircleButton(
                                    R.drawable.ic_trash, "Delete ${item.name}", { deleting = item },
                                    size = 34.dp, container = container, tint = MaterialTheme.colorScheme.error,
                                )
                            }
                            if (item != items.last()) HorizontalDivider(Modifier.padding(start = 16.dp))
                        }
                    }
                }
            }
        }
    }
    renaming?.let { item ->
        NameDialog("Rename favorite", item.name, onDismiss = { renaming = null }) {
            onChange(items.renamed(item.id, it))
            renaming = null
        }
    }
    deleting?.let { item ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete \"${item.name}\"?") },
            confirmButton = {
                TextButton(onClick = { onChange(items.filter { it.id != item.id }); deleting = null }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}
