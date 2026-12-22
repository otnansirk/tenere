package id.digitalsekuriti.tenere

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.LocationManager
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import kotlin.math.roundToInt

private val DEFAULT_POINT = GeoPoint(-6.175392, 106.827153) // Monas, Jakarta

@Composable
fun GpsScreen() {
    val context = LocalContext.current
    val active by MockLocationService.active.collectAsStateWithLifecycle()
    val error by MockLocationService.error.collectAsStateWithLifecycle()
    var center by remember {
        mutableStateOf(MockLocationService.active.value ?: PointStore(context).last ?: DEFAULT_POINT)
    }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var allowed by remember { mutableStateOf(MockLocationService.isAllowed(context)) }
    var locationOn by remember { mutableStateOf(isLocationOn(context)) }
    var showSetup by rememberSaveable { mutableStateOf(false) }
    val favoriteStore = remember { FavoriteStore(context) }
    var favorites by remember { mutableStateOf(favoriteStore.load()) }
    var showFavorites by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf<GeoPoint?>(null) }
    fun updateFavorites(items: List<Favorite>) {
        favorites = items
        favoriteStore.save(items)
    }

    // Pengaturan bisa berubah saat pengguna kembali dari Developer Options.
    LifecycleResumeEffect(Unit) {
        allowed = MockLocationService.isAllowed(context)
        locationOn = isLocationOn(context)
        onPauseOrDispose { }
    }
    LaunchedEffect(error) {
        error?.let {
            toast(context, it)
            MockLocationService.error.value = null
            allowed = MockLocationService.isAllowed(context)
        }
    }

    // Tanpa izin notifikasi, lokasi palsu tetap berjalan.
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        MockLocationService.start(context, center)
    }
    fun start() {
        when {
            !allowed -> showSetup = true
            Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED -> notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            else -> MockLocationService.start(context, center)
        }
    }

    val scope = rememberCoroutineScope()
    var locating by remember { mutableStateOf(false) }
    fun goTo(point: GeoPoint, zoom: Double) {
        map?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(point.lat, point.lng), zoom))
    }
    fun findMe() {
        locationOn = isLocationOn(context)
        if (!locationOn) return toast(context, "Turn on Location on this phone first")
        locating = true
        scope.launch {
            val found = currentLocation(context)
            locating = false
            if (found != null) goTo(found, 16.0) else toast(context, "Could not find your location")
        }
    }
    val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (it.values.any { granted -> granted }) findMe()
        else toast(context, "Allow location for Tenere in Settings to use this button")
    }
    /** Saat Fake GPS menyala, lokasi HP saat ini adalah titik palsunya. */
    fun locate() {
        val fake = active
        when {
            fake != null -> goTo(fake, 16.0)
            hasLocationPermission(context) -> findMe()
            else -> locationPermission.launch(LOCATION_PERMISSIONS)
        }
    }

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
            PointMap(center, active, onReady = { map = it }, onCenter = { center = it })
            Icon(
                painterResource(R.drawable.ic_pin),
                contentDescription = null,
                // Ujung pin (22/24 dari tinggi ikon) tepat di tengah peta.
                modifier = Modifier.align(Alignment.Center).offset(y = (-18).dp).size(44.dp),
                tint = MaterialTheme.colorScheme.error,
            )
            SearchBar(Modifier.align(Alignment.TopCenter).padding(16.dp)) { point ->
                goTo(point, 15.0)
            }
            Box(Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 78.dp)) {
                CircleButton(
                    R.drawable.ic_bookmarks, "Favorites", { showFavorites = true },
                    size = 50.dp,
                    container = MaterialTheme.colorScheme.surfaceContainerLow,
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Box(Modifier.align(Alignment.BottomEnd).padding(16.dp), contentAlignment = Alignment.Center) {
                CircleButton(
                    R.drawable.ic_locate, "Go to current location", ::locate,
                    size = 50.dp,
                    container = MaterialTheme.colorScheme.surfaceContainerLow,
                    tint = if (locating) Color.Transparent else MaterialTheme.colorScheme.primary,
                    enabled = !locating,
                )
                if (locating) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            }
        }
        Column(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow).padding(20.dp, 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(10.dp).clip(CircleShape)
                        .background(if (active != null) Color(0xFF30D158) else MaterialTheme.colorScheme.outline),
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (active != null) "Fake GPS is on" else "Fake GPS is off",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        active?.let { "Active at ${favorites.at(it)?.name ?: it}" }
                            ?: "Selected: ${favorites.at(center)?.name ?: center}",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val saved = favorites.at(center) != null
                CircleButton(
                    if (saved) R.drawable.ic_star_filled else R.drawable.ic_star,
                    if (saved) "Saved, open favorites" else "Save to favorites",
                    onClick = { if (saved) showFavorites = true else saving = center },
                    tint = if (saved) Color(0xFFFFCC00) else MaterialTheme.colorScheme.onSurface,
                )
            }
            if (!locationOn) {
                Text(
                    "Location is turned off on this phone. Turn it on so other apps can receive the location.",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val shape = CircleShape
                if (active == null) {
                    Button(::start, Modifier.weight(1f).height(50.dp), shape = shape) { Text("Start", fontSize = 16.sp) }
                } else {
                    Button(
                        onClick = { MockLocationService.stop(context) },
                        modifier = Modifier.weight(1f).height(50.dp),
                        shape = shape,
                        colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.error, Color.White),
                    ) { Text("Stop", fontSize = 16.sp) }
                    if (center != active) {
                        Button(::start, Modifier.weight(1f).height(50.dp), shape = shape) { Text("Move here", fontSize = 16.sp) }
                    }
                }
            }
        }
    }
    if (showSetup) SetupSheet(onDismiss = { showSetup = false })
    saving?.let { point ->
        NameDialog("Save this location", "", onDismiss = { saving = null }) { name ->
            updateFavorites(favorites.added(name, point, System.currentTimeMillis()))
            saving = null
        }
    }
    if (showFavorites) {
        FavoritesSheet(
            favorites,
            onDismiss = { showFavorites = false },
            onPick = {
                showFavorites = false
                goTo(it.point, 16.0)
            },
            onChange = ::updateFavorites,
        )
    }
}

@Composable
private fun PointMap(
    start: GeoPoint,
    active: GeoPoint?,
    onReady: (MapLibreMap) -> Unit,
    onCenter: (GeoPoint) -> Unit,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var moves by remember { mutableIntStateOf(0) }

    val view = remember {
        MapLibre.getInstance(context)
        val camera = CameraPosition.Builder().target(LatLng(start.lat, start.lng)).zoom(14.0).build()
        MapView(context, MapLibreMapOptions.createFromAttributes(context).textureMode(true).camera(camera)
            .compassEnabled(false).rotateGesturesEnabled(false).tiltGesturesEnabled(false)).apply {
            onCreate(null)
            getMapAsync { ready ->
                ready.addOnCameraMoveListener { moves++ }
                ready.addOnCameraIdleListener {
                    ready.cameraPosition.target?.let { t ->
                        // Dibulatkan 6 desimal supaya sama dengan yang disimpan dan ditampilkan.
                        t.wrap().let { p -> parsePoint(GeoPoint(p.latitude, p.longitude).toString()) }?.let(onCenter)
                    }
                }
                map = ready
                onReady(ready)
            }
        }
    }
    LaunchedEffect(map) { map?.setStyle(mapStyle(context)) }

    DisposableEffect(lifecycle) {
        var started = false
        var resumed = false
        fun pause() { if (resumed) { view.onPause(); resumed = false } }
        fun stop() { pause(); if (started) { view.onStop(); started = false } }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> { view.onStart(); started = true }
                Lifecycle.Event.ON_RESUME -> { view.onResume(); resumed = true }
                Lifecycle.Event.ON_PAUSE -> pause()
                Lifecycle.Event.ON_STOP -> stop()
                else -> {}
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            stop()
            view.onDestroy()
        }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView({ view }, Modifier.fillMaxSize())
        // Titik biru: lokasi palsu yang sedang aktif.
        val ready = map
        if (active != null && ready != null) {
            Box(
                Modifier.offset {
                    moves // baca state supaya posisi dihitung ulang saat peta bergerak
                    val p = ready.projection.toScreenLocation(LatLng(active.lat, active.lng))
                    val half = 9.dp.toPx()
                    IntOffset((p.x - half).roundToInt(), (p.y - half).roundToInt())
                }.size(18.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary)
                    .border(3.dp, Color.White, CircleShape),
            )
        }
    }
}

@Composable
private fun SearchBar(modifier: Modifier, onFound: (GeoPoint) -> Unit) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf(emptyList<Pair<String, GeoPoint>>()) }
    var searching by remember { mutableStateOf(false) }

    fun pick(point: GeoPoint) {
        results = emptyList()
        onFound(point)
    }
    fun search() {
        if (query.isBlank() || searching) return
        focus.clearFocus()
        parsePoint(query)?.let { pick(it); return }
        searching = true
        scope.launch {
            val found = withContext(Dispatchers.IO) { runCatching { geocode(context, query) } }
            searching = false
            results = found.getOrDefault(emptyList())
            when {
                found.isFailure -> toast(context, "Search failed. Check your internet connection.")
                results.isEmpty() -> toast(context, "No places found")
            }
        }
    }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val field = MaterialTheme.colorScheme.surfaceContainerLow
        TextField(
            value = query,
            onValueChange = { query = it; results = emptyList() },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Search a place or coordinates") },
            leadingIcon = { Icon(painterResource(R.drawable.ic_search), null, Modifier.size(20.dp)) },
            trailingIcon = {
                if (searching) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                } else if (query.isNotEmpty()) {
                    CircleButton(R.drawable.ic_close, "Clear search", { query = ""; results = emptyList() }, size = 28.dp)
                }
            },
            singleLine = true,
            shape = CircleShape,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search() }),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = field,
                unfocusedContainerColor = field,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
        )
        if (results.isNotEmpty()) {
            RowGroup {
                results.forEachIndexed { i, (name, point) ->
                    if (i > 0) HorizontalDivider(Modifier.padding(start = 16.dp))
                    Text(name, Modifier.fillMaxWidth().clickable { pick(point) }.padding(16.dp, 12.dp), fontSize = 15.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SetupSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val developer = Settings.Global.getInt(
        context.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0,
    ) == 1
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SheetHeader("One-time setup", "Android needs your permission to use Fake GPS", onDismiss)
            val steps = if (developer) {
                listOf("Open Developer options", "Tap \"Select mock location app\"", "Choose Tenere, then come back here")
            } else {
                listOf("Open About phone", "Tap \"Build number\" 7 times", "Come back here and tap Start again")
            }
            RowGroup {
                steps.forEachIndexed { i, step -> Text("${i + 1}.  $step", Modifier.padding(16.dp, 10.dp), fontSize = 16.sp) }
            }
            Button(
                onClick = {
                    val action = if (developer) Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS
                    else Settings.ACTION_DEVICE_INFO_SETTINGS
                    runCatching { context.startActivity(Intent(action)) }
                        .onFailure { toast(context, "Open the Settings app manually") }
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = CircleShape,
            ) { Text(if (developer) "Open Developer options" else "Open About phone", fontSize = 16.sp) }
        }
    }
}

@Suppress("DEPRECATION") // versi baru (API 33) memakai callback; di sini sudah di thread latar
private fun geocode(context: Context, query: String): List<Pair<String, GeoPoint>> =
    Geocoder(context).getFromLocationName(query, 5).orEmpty().map {
        (it.getAddressLine(0) ?: it.featureName ?: query) to GeoPoint(it.latitude, it.longitude)
    }

private fun isLocationOn(context: Context): Boolean =
    LocationManagerCompat.isLocationEnabled(context.getSystemService(LocationManager::class.java))

private fun toast(context: Context, message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()
