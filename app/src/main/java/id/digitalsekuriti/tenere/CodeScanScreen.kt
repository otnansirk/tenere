package id.digitalsekuriti.tenere

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.util.Size
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.mlkit.vision.MlKitAnalyzer
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun CodeScanScreen() {
    val context = LocalContext.current
    val store = remember { HistoryStore(context) }
    var history by remember { mutableStateOf(store.load()) }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    var results by remember { mutableStateOf(emptyList<ScanItem>()) }

    if (showHistory) {
        BackHandler { showHistory = false }
        HistoryList(
            history,
            onBack = { showHistory = false },
            onClear = { history = emptyList(); store.save(history) },
            onPick = { results = listOf(it) },
        )
    } else {
        CameraPermission {
            Scanner(
                paused = results.isNotEmpty(),
                onHistory = { showHistory = true },
                onScan = { items ->
                    results = items
                    history = items.foldRight(history) { item, list -> list.withNew(item) }
                    store.save(history)
                },
            )
        }
    }
    if (results.isNotEmpty()) ResultSheet(results, onDismiss = { results = emptyList() })
}

@Composable
private fun CameraPermission(content: @Composable () -> Unit) {
    val context = LocalContext.current
    fun check() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED

    var granted by remember { mutableStateOf(check()) }
    var denied by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        denied = !it
    }
    // Izin bisa berubah lewat Pengaturan.
    LifecycleResumeEffect(Unit) {
        granted = check()
        onPauseOrDispose { }
    }
    if (granted) {
        content()
        return
    }
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Camera access is needed to scan QR codes and barcodes.")
        Button(onClick = { launcher.launch(Manifest.permission.CAMERA) }) { Text("Allow camera") }
        if (denied) {
            TextButton(onClick = {
                context.startActivity(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null),
                    ),
                )
            }) { Text("Open app settings") }
        }
    }
}

@Composable
private fun Scanner(paused: Boolean, onHistory: () -> Unit, onScan: (List<ScanItem>) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val isPaused by rememberUpdatedState(paused)
    val scanCallback by rememberUpdatedState(onScan)
    var torch by remember { mutableStateOf(false) }
    val controller = remember { LifecycleCameraController(context) }
    val sound = remember { ScanSound(context) }
    var muted by remember { mutableStateOf(sound.muted) }
    DisposableEffect(sound) { onDispose { sound.release() } }
    var tracks by remember { mutableStateOf(emptyList<BoxTrack>()) }
    var numbers by remember { mutableStateOf(emptyMap<String, Int>()) }

    DisposableEffect(owner) {
        val scanner = BarcodeScanning.getClient()
        val lock = ScanLock()
        val executor = ContextCompat.getMainExecutor(context)
        controller.setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
        // Default 640x480 terlalu kasar untuk barcode kecil atau agak jauh.
        controller.imageAnalysisResolutionSelector = ResolutionSelector.Builder()
            .setResolutionStrategy(
                ResolutionStrategy(Size(1280, 960), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER),
            )
            .build()
        controller.setImageAnalysisAnalyzer(
            executor,
            MlKitAnalyzer(listOf(scanner), ImageAnalysis.COORDINATE_SYSTEM_VIEW_REFERENCED, executor) { analysis ->
                val now = SystemClock.elapsedRealtime()
                val seen = analysis.getValue(scanner).orEmpty().mapNotNull { code ->
                    val value = code.rawValue?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                    val corners = code.cornerPoints?.map { Offset(it.x.toFloat(), it.y.toFloat()) }.orEmpty()
                    SeenCode(value, formatName(code.format), corners)
                }
                tracks = tracks.merge(seen, now)
                val codes = tracks.visibleCodes()
                val ready = lock.update(codes.mapTo(mutableSetOf()) { it.id }, now, enabled = !isPaused)
                val found = codes.filter { it.id in ready }
                // Saat hasil terbuka, nomor dibekukan supaya tetap cocok dengan daftarnya.
                if (found.isNotEmpty()) {
                    numbers = numbersFor(found.map { it.id })
                    sound.beep()
                    val time = System.currentTimeMillis()
                    scanCallback(found.map { ScanItem(it.value, it.format, time) })
                } else if (!isPaused) {
                    numbers = numbersFor(codes.map { it.id })
                }
            },
        )
        controller.bindToLifecycle(owner)
        onDispose {
            controller.clearImageAnalysisAnalyzer()
            controller.unbind()
            scanner.close()
        }
    }

    Box(Modifier.fillMaxSize().clipToBounds()) {
        AndroidView(
            factory = { PreviewView(it).apply { this.controller = controller } },
            modifier = Modifier.fillMaxSize(),
        )
        DetectionOverlay(tracks, numbers)
        AnimatedVisibility(
            visible = tracks.isEmpty(),
            modifier = Modifier.align(Alignment.TopCenter).padding(24.dp),
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.6f),
                contentColor = Color.White,
            ) { Text("Point the camera at a QR code or barcode", Modifier.padding(16.dp, 8.dp), fontSize = 14.sp) }
        }
        Row(
            Modifier.align(Alignment.BottomCenter).padding(24.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val glass = Color.Black.copy(alpha = 0.55f)
            CircleButton(
                R.drawable.ic_flash,
                if (torch) "Turn light off" else "Turn light on",
                onClick = {
                    torch = !torch
                    controller.enableTorch(torch)
                },
                size = 52.dp,
                container = if (torch) Color.White else glass,
                tint = if (torch) Color.Black else Color.White,
            )
            CircleButton(R.drawable.ic_history, "History", onHistory, size = 52.dp, container = glass, tint = Color.White)
            CircleButton(
                if (muted) R.drawable.ic_sound_off else R.drawable.ic_sound_on,
                if (muted) "Turn sound on" else "Turn sound off",
                onClick = {
                    muted = !muted
                    sound.muted = muted
                    sound.beep() // contoh bunyi saat dinyalakan; diam saat mute
                },
                size = 52.dp,
                container = glass,
                tint = Color.White,
            )
        }
    }
}

@Composable
private fun HistoryList(
    items: List<ScanItem>,
    onBack: () -> Unit,
    onClear: () -> Unit,
    onPick: (ScanItem) -> Unit,
) {
    val timeFormat = remember { SimpleDateFormat("d MMM yyyy, HH:mm", Locale.ENGLISH) }
    var confirm by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            CircleButton(R.drawable.ic_back, "Back to camera", onBack)
            Text(
                "History",
                Modifier.weight(1f),
                textAlign = TextAlign.Center,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
            )
            CircleButton(
                R.drawable.ic_trash, "Clear all", { confirm = true },
                tint = MaterialTheme.colorScheme.error, enabled = items.isNotEmpty(),
            )
        }
        if (items.isEmpty()) {
            Text("No scans yet", Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LazyColumn(contentPadding = PaddingValues(16.dp, 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(items) { item ->
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .clickable { onPick(item) }.padding(16.dp, 12.dp),
                ) {
                    Text(summary(item.value), maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 16.sp)
                    Text(
                        "${item.format} · ${timeFormat.format(Date(item.time))}",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Clear all history?") },
            confirmButton = { TextButton(onClick = { confirm = false; onClear() }) { Text("Clear") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        )
    }
}

private fun formatName(format: Int): String = when (format) {
    Barcode.FORMAT_QR_CODE -> "QR Code"
    Barcode.FORMAT_EAN_13 -> "EAN-13"
    Barcode.FORMAT_EAN_8 -> "EAN-8"
    Barcode.FORMAT_UPC_A -> "UPC-A"
    Barcode.FORMAT_UPC_E -> "UPC-E"
    Barcode.FORMAT_CODE_128 -> "Code 128"
    Barcode.FORMAT_CODE_39 -> "Code 39"
    Barcode.FORMAT_CODE_93 -> "Code 93"
    Barcode.FORMAT_CODABAR -> "Codabar"
    Barcode.FORMAT_ITF -> "ITF"
    Barcode.FORMAT_DATA_MATRIX -> "Data Matrix"
    Barcode.FORMAT_PDF417 -> "PDF417"
    Barcode.FORMAT_AZTEC -> "Aztec"
    else -> "Code"
}
