package id.digitalsekuriti.tenere

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    private var gpsRequests by mutableIntStateOf(0)
    private val habitStore by lazy { HabitStore(this) }
    private var counted = false // one use per visit
    private var stoppedAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) follow(intent) else counted = savedInstanceState.getBoolean(COUNTED)
        val habits = habitStore.load()
        MockLocationService.restore(this)
        volumeControlStream = AudioManager.STREAM_MUSIC // volume buttons control the scan sound
        setContent {
            TenereTheme { App(habits, gpsRequests, ::countUse) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        follow(intent)
    }

    private fun follow(intent: Intent) {
        if (intent.action != ACTION_OPEN_GPS) return
        gpsRequests++
        counted = true // the notification chose this screen, not the user's habit
    }

    private fun countUse(place: Place) {
        if (counted) return
        counted = true
        habitStore.save(habitStore.load().used(place))
    }

    override fun onStart() {
        super.onStart()
        // Coming back after a while is a new visit; returning from a link or the document scanner is not.
        if (stoppedAt > 0 && SystemClock.elapsedRealtime() - stoppedAt > NEW_VISIT_MS) counted = false
    }

    override fun onStop() {
        stoppedAt = SystemClock.elapsedRealtime()
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(COUNTED, counted)
    }

    override fun onResume() {
        super.onResume()
        MockLocationService.refresh(this)
    }

    companion object {
        private const val COUNTED = "counted"
        private const val NEW_VISIT_MS = 5 * 60_000L
        private const val ACTION_OPEN_GPS = "id.digitalsekuriti.tenere.OPEN_GPS"

        /** Used by the Fake GPS notifications, because the app may start on another tab. */
        fun openGps(context: Context): Intent = Intent(context, MainActivity::class.java)
            .setAction(ACTION_OPEN_GPS).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}

private enum class Tab(val label: String, val icon: Int) {
    CODE("Scan", R.drawable.ic_code),
    DOC("Documents", R.drawable.ic_doc),
    GPS("Fake GPS", R.drawable.ic_gps),
}

@Composable
private fun App(habits: Habits, gpsRequests: Int, onUsed: (Place) -> Unit) {
    var tab by rememberSaveable {
        mutableStateOf(
            when (habits.start) {
                Place.TEXT, Place.CODE -> Tab.CODE
                Place.DOCUMENTS -> Tab.DOC
                Place.GPS -> Tab.GPS
            },
        )
    }
    var textMode by rememberSaveable { mutableStateOf(habits.textFirst) }
    val place = when (tab) {
        Tab.CODE -> if (textMode) Place.TEXT else Place.CODE
        Tab.DOC -> Place.DOCUMENTS
        Tab.GPS -> Place.GPS
    }
    TrackUse(place, onUsed)
    LaunchedEffect(gpsRequests) { if (gpsRequests > 0) tab = Tab.GPS }
    Scaffold(
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                Tab.entries.forEach {
                    NavigationBarItem(
                        selected = tab == it,
                        onClick = { tab = it },
                        icon = { Icon(painterResource(it.icon), contentDescription = null) },
                        label = { Text(it.label, fontSize = 11.sp) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.primary,
                            selectedTextColor = MaterialTheme.colorScheme.primary,
                            indicatorColor = Color.Transparent,
                        ),
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                Tab.GPS -> GpsScreen()
                Tab.DOC -> DocumentScreen()
                Tab.CODE -> CodeScanScreen(textMode) { textMode = it }
            }
        }
    }
}
