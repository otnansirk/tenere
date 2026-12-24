package id.digitalsekuriti.tenere

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

/** The places the app can open on. */
enum class Place { TEXT, CODE, DOCUMENTS, GPS }

private const val KEEP = 0.8f
private const val LEAD = 1f

/**
 * Which places the user opens the app for. Every use fades the older ones, so [start] follows a change
 * in habits after a few uses, while a single visit elsewhere does not move it.
 */
data class Habits(
    val scores: Map<Place, Float> = mapOf(Place.TEXT to 1.5f),
    val start: Place = Place.TEXT,
) {
    fun used(place: Place): Habits {
        val next = Place.entries.associateWith { score(it) * KEEP + if (it == place) 1f else 0f }
        val best = next.maxByOrNull { it.value }!!
        return Habits(next, if (best.value >= next.getValue(start) + LEAD) best.key else start)
    }

    /** The mode for the Scan tab, also when the app opens on another tab. */
    val textFirst: Boolean
        get() = when (start) {
            Place.TEXT -> true
            Place.CODE -> false
            else -> score(Place.TEXT) >= score(Place.CODE)
        }

    private fun score(place: Place) = scores[place] ?: 0f
}

/** Stored only on this phone. */
class HabitStore(context: Context) {
    private val prefs = context.getSharedPreferences("habits", Context.MODE_PRIVATE)

    fun load(): Habits {
        val start = Place.entries.find { it.name == prefs.getString("start", null) } ?: return Habits()
        return Habits(Place.entries.associateWith { prefs.getFloat(it.name, 0f) }, start)
    }

    fun save(habits: Habits) = prefs.edit().apply {
        putString("start", habits.start.name)
        habits.scores.forEach { (place, score) -> putFloat(place.name, score) }
    }.apply()
}

private const val STAY_MS = 5000L
private const val QUICK_USE_MS = 2000L

/**
 * Calls [onUsed] when the user stays on [place], or leaves the app from it, for example after opening a
 * result. Merely passing through on the way to another tab does not count.
 */
@Composable
fun TrackUse(place: Place, onUsed: (Place) -> Unit) {
    val owner = LocalLifecycleOwner.current
    val callback by rememberUpdatedState(onUsed)
    LaunchedEffect(place, owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val since = SystemClock.elapsedRealtime()
            var stayed = false
            try {
                delay(STAY_MS)
                stayed = true
                callback(place)
            } finally {
                val left = !owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
                if (!stayed && left && SystemClock.elapsedRealtime() - since >= QUICK_USE_MS) callback(place)
            }
        }
    }
}
