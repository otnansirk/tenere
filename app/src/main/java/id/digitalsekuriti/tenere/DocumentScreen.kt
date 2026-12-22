package id.digitalsekuriti.tenere

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DocumentScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { DocumentStore(File(context.filesDir, "documents")) }
    var documents by remember { mutableStateOf<List<ScanDocument>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<ScanDocument?>(null) }

    suspend fun reload() { documents = withContext(Dispatchers.IO) { store.list() } }

    /** Kerjakan operasi file di latar belakang, lalu muat ulang daftar. */
    fun work(error: String, action: () -> Boolean) {
        busy = true
        scope.launch {
            val ok = withContext(NonCancellable + Dispatchers.IO) { runCatching(action).getOrDefault(false) }
            if (!ok) toast(context, error)
            reload()
            busy = false
        }
    }

    LaunchedEffect(Unit) { reload() }

    val scanLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        busy = false
        val result = GmsDocumentScanningResult.fromActivityResultIntent(r.data)
        val pdf = result?.pdf?.uri
        if (r.resultCode == Activity.RESULT_OK && pdf != null) {
            work("Could not save the document") {
                val now = System.currentTimeMillis()
                fun copyOf(uri: Uri): (java.io.OutputStream) -> Unit = { out ->
                    checkNotNull(context.contentResolver.openInputStream(uri)).copyAndClose(out)
                }
                val name = "Scan " + SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.ENGLISH).format(Date(now))
                store.save(name, now, copyOf(pdf), result.pages.orEmpty().map { copyOf(it.imageUri) })
                true
            }
        }
    }

    fun startScan() {
        busy = true
        val options = GmsDocumentScannerOptions.Builder()
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .setGalleryImportAllowed(true)
            .setResultFormats(
                GmsDocumentScannerOptions.RESULT_FORMAT_PDF,
                GmsDocumentScannerOptions.RESULT_FORMAT_JPEG,
            )
            .build()
        GmsDocumentScanning.getClient(options).getStartScanIntent(context as Activity)
            .addOnSuccessListener { scanLauncher.launch(IntentSenderRequest.Builder(it).build()) }
            .addOnFailureListener {
                busy = false
                toast(context, "Scanner unavailable. Check Google Play services and your internet connection.")
            }
    }

    Box(Modifier.fillMaxSize()) {
        val docs = documents
        if (docs != null && docs.isEmpty()) {
            Column(
                Modifier.align(Alignment.Center).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("No documents yet", style = MaterialTheme.typography.titleMedium)
                Text("Scan paper with the camera and save it as PDF.")
            }
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item { LargeTitle("Documents", Modifier.padding(bottom = 8.dp)) }
            items(docs.orEmpty(), key = { it.dir.name }) { doc ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .clickable { selected = doc }.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Thumbnail(doc.pages.firstOrNull())
                    Column(Modifier.weight(1f)) {
                        Text(doc.name, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 16.sp)
                        Text(describe(doc), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
        Button(
            onClick = ::startScan,
            enabled = !busy,
            modifier = Modifier.align(Alignment.BottomCenter).padding(20.dp).height(50.dp),
            shape = CircleShape,
        ) {
            Icon(painterResource(R.drawable.ic_scan), null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Scan document", fontSize = 16.sp)
        }
    }

    selected?.let { doc ->
        DocumentSheet(
            doc,
            onDismiss = { selected = null },
            onRename = { name ->
                selected = null
                work("Could not rename the document") { store.rename(doc, name) }
            },
            onDelete = {
                selected = null
                work("Could not delete the document") { store.delete(doc) }
            },
            onExport = { uri ->
                selected = null
                work("Could not save the PDF") {
                    checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { out ->
                        doc.pdf.inputStream().copyAndClose(out)
                    }
                    true
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DocumentSheet(
    doc: ScanDocument,
    onDismiss: () -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
    onExport: (Uri) -> Unit,
) {
    val context = LocalContext.current
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) {
        if (it != null) onExport(it)
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            SheetHeader(doc.name, describe(doc), onDismiss)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ActionIcon(R.drawable.ic_view, "Open", primary = true) { openPdf(context, doc) }
                ActionIcon(R.drawable.ic_doc, "Share PDF") { shareFiles(context, listOf(doc.pdf), "application/pdf") }
                if (doc.pages.isNotEmpty()) {
                    ActionIcon(R.drawable.ic_image, "Share JPG") { shareFiles(context, doc.pages, "image/jpeg") }
                }
                ActionIcon(R.drawable.ic_save, "Save") {
                    runCatching { export.launch(doc.pdf.name) }.onFailure { toast(context, "No file picker found") }
                }
            }
            RowGroup {
                ActionRow(R.drawable.ic_edit, "Rename") { renaming = true }
                HorizontalDivider(Modifier.padding(start = 16.dp))
                ActionRow(R.drawable.ic_trash, "Delete", MaterialTheme.colorScheme.error) { deleting = true }
            }
        }
    }

    if (renaming) {
        var name by rememberSaveable { mutableStateOf(doc.name) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Rename document") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name") }) },
            confirmButton = {
                TextButton(onClick = { onRename(name) }, enabled = name.isNotBlank()) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } },
        )
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Delete this document?") },
            text = { Text("\"${doc.name}\" will be removed from this app. This cannot be undone.") },
            confirmButton = { TextButton(onClick = onDelete) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Thumbnail(file: File?) {
    var bitmap by remember(file) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(file) { bitmap = withContext(Dispatchers.IO) { file?.let(::decodeSmall) } }
    Box(Modifier.size(44.dp, 58.dp).clip(RoundedCornerShape(6.dp))) {
        bitmap?.let {
            Image(it.asImageBitmap(), contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

private fun decodeSmall(file: File): Bitmap? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, options)
    var sample = 1
    while (options.outWidth / (sample * 2) >= 200) sample *= 2
    return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
}

private fun describe(doc: ScanDocument): String {
    val pages = if (doc.pages.size == 1) "1 page" else "${doc.pages.size} pages"
    return "$pages · " + SimpleDateFormat("d MMM yyyy, HH:mm", Locale.ENGLISH).format(Date(doc.time))
}

private fun uriOf(context: Context, file: File): Uri =
    FileProvider.getUriForFile(context, "${context.packageName}.files", file)

private fun openPdf(context: Context, doc: ScanDocument) {
    val view = Intent(Intent.ACTION_VIEW).setDataAndType(uriOf(context, doc.pdf), "application/pdf")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { context.startActivity(view) }.onFailure { toast(context, "No PDF viewer found") }
}

private fun shareFiles(context: Context, files: List<File>, type: String) {
    val uris = ArrayList(files.map { uriOf(context, it) })
    val send = if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
    }
    send.setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    // ClipData membuat izin baca berlaku untuk semua file, termasuk pratinjau di menu share.
    send.clipData = ClipData.newRawUri(null, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
    context.startActivity(Intent.createChooser(send, null))
}

private fun toast(context: Context, message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()
