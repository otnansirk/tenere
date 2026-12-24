package id.digitalsekuriti.tenere

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) follow(intent)
        MockLocationService.restore(this)
        volumeControlStream = AudioManager.STREAM_MUSIC // volume buttons control the scan sound
        setContent {
            TenereTheme { App(gpsRequests) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        follow(intent)
    }

    private fun follow(intent: Intent) {
        if (intent.action == ACTION_OPEN_GPS) gpsRequests++
    }

    override fun onResume() {
        super.onResume()
        MockLocationService.refresh(this)
    }

    companion object {
        private const val ACTION_OPEN_GPS = "id.digitalsekuriti.tenere.OPEN_GPS"

        /** Used by the Fake GPS notifications, because the app starts on Scan. */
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
private fun App(gpsRequests: Int) {
    var tab by rememberSaveable { mutableStateOf(Tab.CODE) }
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
                Tab.CODE -> CodeScanScreen()
            }
        }
    }
}
