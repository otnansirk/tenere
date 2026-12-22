package id.digitalsekuriti.doboosgps

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.text.format.DateUtils
import android.util.Size
import android.widget.Toast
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode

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
        Text("Izin kamera diperlukan untuk membaca QR dan barcode.")
        Button(onClick = { launcher.launch(Manifest.permission.CAMERA) }) { Text("Izinkan kamera") }
        if (denied) {
            TextButton(onClick = {
                context.startActivity(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null),
                    ),
                )
            }) { Text("Buka pengaturan aplikasi") }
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
                shape = MaterialTheme.shapes.small,
                color = Color.Black.copy(alpha = 0.6f),
                contentColor = Color.White,
            ) { Text("Arahkan kamera ke QR atau barcode", Modifier.padding(12.dp, 8.dp)) }
        }
        Row(
            Modifier.align(Alignment.BottomCenter).padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalButton(onClick = {
                torch = !torch
                controller.enableTorch(torch)
            }) { Text(if (torch) "Matikan senter" else "Senter") }
            FilledTonalButton(onClick = onHistory) { Text("Riwayat") }
            FilledTonalIconButton(onClick = {
                muted = !muted
                sound.muted = muted
                sound.beep() // contoh bunyi saat dinyalakan; diam saat mute
            }) {
                Icon(
                    painterResource(if (muted) R.drawable.ic_sound_off else R.drawable.ic_sound_on),
                    contentDescription = if (muted) "Nyalakan suara" else "Matikan suara",
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ResultSheet(items: List<ScanItem>, onDismiss: () -> Unit) {
    val several = items.size > 1
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        // Kotak bernomor di kamera tetap terlihat jelas saat daftar terbuka.
        scrimColor = if (several) Color.Transparent else BottomSheetDefaults.ScrimColor,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (several) Text("${items.size} kode ditemukan", style = MaterialTheme.typography.titleMedium)
            items.forEachIndexed { i, item ->
                if (i > 0) HorizontalDivider()
                ResultItem(item, number = if (several) i + 1 else null)
            }
        }
    }
}

@Composable
private fun ResultItem(item: ScanItem, number: Int?) {
    val context = LocalContext.current
    val link = remember(item) { webLinkOrNull(item.value) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            if (number != null) "$number. ${item.format}" else item.format,
            style = MaterialTheme.typography.labelLarge,
        )
        SelectionContainer(
            Modifier.heightIn(max = if (number != null) 120.dp else 240.dp).verticalScroll(rememberScrollState()),
        ) {
            Text(item.value, style = MaterialTheme.typography.bodyLarge)
        }
        if (link != null) {
            Text("Link ini menuju: ${link.host}", color = MaterialTheme.colorScheme.primary)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { copy(context, item.value) }) { Text("Salin") }
            OutlinedButton(onClick = { share(context, item.value) }) { Text("Bagikan") }
            if (link != null) {
                OutlinedButton(onClick = { open(context, link.url) }) { Text("Buka") }
            }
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
    var confirm by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TextButton(onClick = onBack) { Text("Kembali ke kamera") }
            TextButton(onClick = { confirm = true }, enabled = items.isNotEmpty()) { Text("Hapus semua") }
        }
        if (items.isEmpty()) Text("Belum ada riwayat.", Modifier.padding(24.dp))
        LazyColumn {
            items(items) { item ->
                ListItem(
                    modifier = Modifier.clickable { onPick(item) },
                    headlineContent = { Text(item.value, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    supportingContent = {
                        Text("${item.format} · ${DateUtils.getRelativeTimeSpanString(item.time)}")
                    },
                )
                HorizontalDivider()
            }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Hapus semua riwayat?") },
            confirmButton = { TextButton(onClick = { confirm = false; onClear() }) { Text("Hapus") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Batal") } },
        )
    }
}

private fun copy(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Hasil scan", text))
    Toast.makeText(context, "Disalin", Toast.LENGTH_SHORT).show()
}

private fun share(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, null))
}

private fun open(context: Context, url: String) {
    val view = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
    runCatching { context.startActivity(view) }
        .onFailure { Toast.makeText(context, "Tidak ada browser untuk membuka link", Toast.LENGTH_SHORT).show() }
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
    else -> "Kode"
}
