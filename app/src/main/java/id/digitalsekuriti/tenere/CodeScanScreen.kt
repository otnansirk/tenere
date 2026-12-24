package id.digitalsekuriti.tenere

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.util.Size
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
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
fun CodeScanScreen(textMode: Boolean, onTextMode: (Boolean) -> Unit) {
    val context = LocalContext.current
    val store = remember { HistoryStore(context) }
    var history by remember { mutableStateOf(store.load()) }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    var results by remember { mutableStateOf(emptyList<ScanItem>()) }
    var finding by remember { mutableStateOf<Finding?>(null) }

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
                textMode = textMode,
                onTextMode = onTextMode,
                paused = results.isNotEmpty() || finding != null,
                onFinding = { finding = it },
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
    finding?.let { FindingSheet(it, onDismiss = { finding = null }) }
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
    // The permission can change in Settings.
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
private fun Scanner(
    textMode: Boolean,
    onTextMode: (Boolean) -> Unit,
    paused: Boolean,
    onFinding: (Finding) -> Unit,
    onHistory: () -> Unit,
    onScan: (List<ScanItem>) -> Unit,
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val isPaused by rememberUpdatedState(paused)
    val isText by rememberUpdatedState(textMode) // for the camera callbacks, which outlive one composition
    val scanCallback by rememberUpdatedState(onScan)
    var torch by remember { mutableStateOf(false) }
    val controller = remember { LifecycleCameraController(context) }
    val sound = remember { ScanSound(context) }
    var muted by remember { mutableStateOf(sound.muted) }
    DisposableEffect(sound) { onDispose { sound.release() } }
    var tracks by remember { mutableStateOf(emptyList<BoxTrack>()) }
    var numbers by remember { mutableStateOf(emptyMap<String, Int>()) }
    var listed by remember { mutableStateOf(emptySet<String>()) } // boxes that are in the result list

    var chips by remember { mutableStateOf(emptyList<Chip>()) }
    var textTracks by remember { mutableStateOf(emptyList<TextTrack>()) }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }

    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    DisposableEffect(owner) {
        controller.setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
        // The 640x480 default is too coarse for small or distant barcodes.
        controller.imageAnalysisResolutionSelector = ResolutionSelector.Builder()
            .setResolutionStrategy(
                ResolutionStrategy(Size(1280, 960), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER),
            )
            .build()
        controller.bindToLifecycle(owner)
        onDispose { controller.unbind() }
    }

    var lock by remember { mutableStateOf(ScanLock()) }
    var textAim by remember { mutableStateOf<TextAim?>(null) }
    var codeAim by remember { mutableStateOf<CodeAim?>(null) }
    var tap by remember { mutableStateOf<Tap?>(null) }
    val findingCallback by rememberUpdatedState(onFinding)
    fun restart() {
        lock = ScanLock()
        textAim = null
        codeAim = null
        tracks = emptyList()
        textTracks = emptyList()
        chips = emptyList()
        numbers = emptyMap()
    }

    DisposableEffect(Unit) {
        val scanner = BarcodeScanning.getClient()
        val executor = ContextCompat.getMainExecutor(context)
        val codes = MlKitAnalyzer(listOf(scanner), ImageAnalysis.COORDINATE_SYSTEM_VIEW_REFERENCED, executor) { analysis ->
            if (isText) return@MlKitAnalyzer
            val now = SystemClock.elapsedRealtime()
            val seen = analysis.getValue(scanner).orEmpty().mapNotNull { code ->
                val value = code.rawValue?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val corners = code.cornerPoints?.map { Offset(it.x.toFloat(), it.y.toFloat()) }.orEmpty()
                SeenCode(value, formatName(code.format), corners)
            }
            tracks = tracks.merge(seen, now)
            val visible = tracks.inOrder()
            codeAim?.takeIf { !isPaused }?.let { aim ->
                val picked = aim.pick(visible)
                if (picked != null) {
                    codeAim = null
                    // The user chose this one, so the others do not open by themselves afterwards.
                    lock.silence(visible.mapTo(mutableSetOf()) { it.code.id }, now)
                    listed = setOf(picked.key)
                    numbers = emptyMap()
                    sound.beep()
                    scanCallback(listOf(ScanItem(picked.code.value, picked.code.format, System.currentTimeMillis())))
                    return@MlKitAnalyzer
                }
                if (aim.expired(now)) {
                    codeAim = null
                    Toast.makeText(context, "No code here, try moving closer", Toast.LENGTH_SHORT).show()
                }
            }
            val ready = lock.update(
                visible.mapTo(mutableSetOf()) { it.code.id }, now, enabled = !isPaused && codeAim == null,
                confirmed = visible.filter { it.lastSeen > it.firstSeen }.mapTo(mutableSetOf()) { it.code.id },
            )
            val found = visible.filter { it.code.id in ready }
            // While results are open, boxes and numbers are frozen so they keep matching the list.
            if (found.isNotEmpty()) {
                listed = found.mapTo(mutableSetOf()) { it.key }
                numbers = numbersFor(found.map { it.key })
                sound.beep()
                val time = System.currentTimeMillis()
                scanCallback(found.map { ScanItem(it.code.value, it.code.format, time) })
            } else if (!isPaused) {
                numbers = numbersFor(visible.map { it.key })
            }
        }
        fun area() = textCorners(viewSize.width.toFloat(), viewSize.height.toFloat())
        val dev = context.packageName.endsWith(".dev")
        val clock = ReadingClock()
        val texts = TextReader(
            executor,
            log = dev,
            area = { if (isPaused || viewSize == IntSize.Zero) null else textAim?.frame ?: area() },
        ) { reading ->
            if (!isText || isPaused) return@TextReader
            val aim = textAim
            // A reading that started before the tap covers another part of the image.
            if (aim != null && reading.frame != aim.frame) return@TextReader
            val now = clock.tick(SystemClock.elapsedRealtime())
            val middle = area().let { (it[0] + it[2]) / 2f }
            textTracks = textTracks.follow(reading.found, now)
            if (aim != null) {
                val result = aim.update(reading.lines, textTracks, SystemClock.elapsedRealtime())
                tracks = listOfNotNull(aim.box)
                if (result == AimResult.Waiting) return@TextReader
                if (dev) Log.i("TenereText", "tap: " + if (result is AimResult.Found) result.finding.kind.name else "nothing")
                restart()
                if (result is AimResult.Found) findingCallback(result.finding)
                else Toast.makeText(context, "No text here, try moving closer", Toast.LENGTH_SHORT).show()
                return@TextReader
            }
            val near = textTracks.filter { it.box.visible }
                .sortedBy { ((it.box.code.corners[0] + it.box.code.corners[2]) / 2f - middle).getDistance() }
            val labels = chips.associate { it.finding.id to it.finding.subtitle }
            chips = chips.updated(near.mapNotNull { it.sure }, now, textTracks)
            // The frame moves from the first reading; the button waits until the text is certain.
            val before = tracks.filter { it.visible }.mapTo(mutableSetOf()) { it.key }
            tracks = textTracks.boxesFor(chips)
            if (dev) {
                val relabeled = chips.count { chip -> labels[chip.finding.id].let { it != null && it != chip.finding.subtitle } }
                if (relabeled > 0) Log.i("TenereText", "label changed on $relabeled button(s)")
                val after = tracks.filter { it.visible }.mapTo(mutableSetOf()) { it.key }
                if (after != before) Log.i("TenereText", "boxes=${after.size} +${(after - before).size} -${(before - after).size} chips=${chips.size}")
            }
        }
        controller.setImageAnalysisAnalyzer(executor, ScanAnalyzer(codes, texts) { isText })
        onDispose {
            controller.clearImageAnalysisAnalyzer()
            scanner.close()
            texts.close()
        }
    }

    Box(Modifier.fillMaxSize().clipToBounds().onSizeChanged { viewSize = it }) {
        AndroidView(
            factory = {
                PreviewView(it).apply {
                    this.controller = controller
                    onTaps(
                        onDown = { point -> tap = Tap(point, (tap?.count ?: 0) + 1) },
                        onSingle = { point ->
                            if (isText) restart()
                            val now = SystemClock.elapsedRealtime()
                            if (isText) textAim = TextAim(point, tapCorners(point, width.toFloat(), height.toFloat()), now)
                            else codeAim = CodeAim(point, now)
                        },
                        onDouble = { restart() },
                    )
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        if (textMode) DetectionOverlay(tracks, emptyMap(), ::textCorners, TextMotion)
        else DetectionOverlay(if (paused) tracks.filter { it.key in listed } else tracks, numbers)
        TapRing(tap)
        Surface(
            Modifier.align(Alignment.TopCenter).padding(top = 16.dp).width(220.dp),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) { Segments(listOf("Text", "Code"), if (textMode) 0 else 1) {
            if (textMode != (it == 0)) {
                onTextMode(it == 0)
                restart()
            }
        } }
        AnimatedVisibility(
            visible = tracks.isEmpty() && chips.isEmpty(),
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 72.dp, start = 24.dp, end = 24.dp),
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.6f),
                contentColor = Color.White,
            ) {
                Text(
                    if (textMode) "Point at an account, phone, bank number, email or website" else "Point the camera at a QR code or barcode",
                    Modifier.padding(16.dp, 8.dp), fontSize = 14.sp, textAlign = TextAlign.Center,
                )
            }
        }
        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 100.dp, start = 24.dp, end = 24.dp)) {
            FindingChips(chips, onFinding)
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
                    sound.beep() // plays a sample when turned on; silent when muted
                },
                size = 52.dp,
                container = glass,
                tint = Color.White,
            )
        }
    }
}

/**
 * One tap picks what to scan, two taps start over. The preview still gets every touch, so its own
 * tap-to-focus and pinch-to-zoom keep working.
 */
@SuppressLint("ClickableViewAccessibility") // the listener only watches; the view still handles its own clicks
private fun PreviewView.onTaps(onDown: (Offset) -> Unit, onSingle: (Offset) -> Unit, onDouble: () -> Unit) {
    val detector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            onDown(Offset(e.x, e.y))
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            return true
        }

        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            onSingle(Offset(e.x, e.y))
            return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            onDown(Offset(e.x, e.y))
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            onDouble()
            return true
        }
    })
    setOnTouchListener { _, event ->
        detector.onTouchEvent(event)
        false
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
