package id.digitalsekuriti.doboosgps

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import android.os.PersistableBundle
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Website
import android.provider.ContactsContract.Intents.Insert
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResultSheet(items: List<ScanItem>, onDismiss: () -> Unit) {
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
            if (several) Text("${items.size} codes found", style = MaterialTheme.typography.titleMedium)
            items.forEachIndexed { i, item ->
                if (i > 0) HorizontalDivider()
                ResultItem(item, number = if (several) i + 1 else null)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ResultItem(item: ScanItem, number: Int?) {
    val context = LocalContext.current
    val content = remember(item) { parseContent(item.value) }
    val link = remember(item) { webLinkOrNull(item.value) }
    var showRaw by remember(item) { mutableStateOf(false) }
    val kind = when (content) {
        is Wifi -> "Wi-Fi"
        is Contact -> "Contact"
        is Payment -> if (content.isQris) "QRIS payment" else "Payment"
        is PlainText -> null
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            listOfNotNull(number?.let { "$it." }, kind, if (kind != null) "· ${item.format}" else item.format)
                .joinToString(" "),
            style = MaterialTheme.typography.labelLarge,
        )
        when (content) {
            is PlainText -> SelectionContainer(
                Modifier.heightIn(max = if (number != null) 120.dp else 240.dp).verticalScroll(rememberScrollState()),
            ) { Text(item.value, style = MaterialTheme.typography.bodyLarge) }
            is Wifi -> {
                Detail("Network", content.ssid)
                Detail("Password", content.password, sensitive = true)
                Detail("Security", content.security + if (content.hidden) " (hidden network)" else "", copyable = false)
            }
            is Contact -> {
                Detail("Name", content.name)
                content.phones.forEach { Detail("Phone", it) }
                content.emails.forEach { Detail("Email", it) }
                Detail("Company", content.company)
                Detail("Job title", content.title)
                Detail("Address", content.address)
                Detail("Website", content.website)
                Detail("Note", content.note)
            }
            is Payment -> {
                Detail("Merchant", content.merchant)
                Detail("City", content.city)
                Detail("Amount", content.amount ?: "Entered by payer", copyable = content.amount != null)
                Detail("Merchant ID", content.merchantId.orEmpty())
                if (!content.checksumOk) {
                    Text("Invalid checksum. This code may be damaged or altered.", color = MaterialTheme.colorScheme.error)
                }
                Text(
                    "Pay with your banking or e-wallet app, and check the merchant name first.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        if (link != null) Text("This link goes to: ${link.host}", color = MaterialTheme.colorScheme.primary)
        if (showRaw) Detail("Raw content", item.value, sensitive = content is Wifi)

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when (content) {
                is Wifi -> ConnectButton(content)
                is Contact -> Button(onClick = { saveContact(context, content) }) { Text("Save contact") }
                is PlainText -> Button(onClick = { copy(context, item.value) }) { Text("Copy") }
                is Payment -> {}
            }
            OutlinedButton(onClick = { share(context, item.value) }) { Text("Share") }
            if (link != null) OutlinedButton(onClick = { open(context, link.url) }) { Text("Open") }
            if (content !is PlainText) {
                TextButton(onClick = { showRaw = !showRaw }) { Text(if (showRaw) "Hide raw" else "Show raw") }
            }
        }
    }
}

/** Satu baris label dan isi; tidak tampil kalau isinya kosong. */
@Composable
private fun Detail(label: String, value: String, copyable: Boolean = true, sensitive: Boolean = false) {
    if (value.isBlank()) return
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            SelectionContainer { Text(value, style = MaterialTheme.typography.bodyLarge) }
        }
        if (copyable) {
            IconButton(onClick = { copy(context, value, sensitive) }) {
                Icon(painterResource(R.drawable.ic_copy), contentDescription = "Copy ${label.lowercase()}")
            }
        }
    }
}

@Composable
private fun ConnectButton(wifi: Wifi) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && result.resultCode == Activity.RESULT_OK) {
            val code = result.data?.getIntegerArrayListExtra(Settings.EXTRA_WIFI_NETWORK_RESULT_LIST)?.firstOrNull()
            val message = when (code) {
                Settings.ADD_WIFI_RESULT_SUCCESS -> "Network saved"
                Settings.ADD_WIFI_RESULT_ALREADY_EXISTS -> "This network is already saved"
                else -> "Could not save this network"
            }
            toast(context, message)
        }
    }
    Button(onClick = {
        val opened = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && runCatching {
            launcher.launch(addNetworkIntent(wifi))
        }.isSuccess
        if (!opened) openWifiSettings(context, wifi)
    }) { Text("Connect") }
}

/** Dialog sistem untuk menyimpan jaringan. Melempar exception kalau jenis keamanannya tidak didukung. */
@RequiresApi(Build.VERSION_CODES.R)
private fun addNetworkIntent(wifi: Wifi): Intent {
    val network = WifiNetworkSuggestion.Builder().setSsid(wifi.ssid).setIsHiddenSsid(wifi.hidden)
    when (wifi.security) {
        "Open" -> {}
        "WPA/WPA2" -> network.setWpa2Passphrase(wifi.password)
        "WPA3" -> network.setWpa3Passphrase(wifi.password)
        else -> throw IllegalArgumentException("Unsupported security: ${wifi.security}")
    }
    return Intent(Settings.ACTION_WIFI_ADD_NETWORKS)
        .putParcelableArrayListExtra(Settings.EXTRA_WIFI_NETWORK_LIST, arrayListOf(network.build()))
}

/** Untuk Android 10 ke bawah atau jaringan yang tidak didukung dialog sistem. */
private fun openWifiSettings(context: Context, wifi: Wifi) {
    if (wifi.password.isNotEmpty()) copy(context, wifi.password, sensitive = true)
    start(context, Intent(Settings.ACTION_WIFI_SETTINGS), "Could not open Wi-Fi settings")
    toast(context, "Choose ${wifi.ssid}" + if (wifi.password.isNotEmpty()) " and paste the password" else "")
}

private fun saveContact(context: Context, c: Contact) {
    val intent = Intent(Intent.ACTION_INSERT).setType(ContactsContract.RawContacts.CONTENT_TYPE)
        .putExtra(Insert.NAME, c.name)
    fun put(key: String, value: String?) { if (!value.isNullOrBlank()) intent.putExtra(key, value) }
    listOf(Insert.PHONE, Insert.SECONDARY_PHONE, Insert.TERTIARY_PHONE)
        .forEachIndexed { i, key -> put(key, c.phones.getOrNull(i)) }
    listOf(Insert.EMAIL, Insert.SECONDARY_EMAIL, Insert.TERTIARY_EMAIL)
        .forEachIndexed { i, key -> put(key, c.emails.getOrNull(i)) }
    put(Insert.COMPANY, c.company)
    put(Insert.JOB_TITLE, c.title)
    put(Insert.POSTAL, c.address)
    put(Insert.NOTES, c.note)
    if (c.website.isNotBlank()) {
        val website = ContentValues().apply {
            put(ContactsContract.Data.MIMETYPE, Website.CONTENT_ITEM_TYPE)
            put(Website.URL, c.website)
        }
        intent.putParcelableArrayListExtra(Insert.DATA, arrayListOf(website))
    }
    start(context, intent, "No contacts app found")
}

private fun copy(context: Context, text: String, sensitive: Boolean = false) {
    val clip = ClipData.newPlainText("Scan result", text)
    if (sensitive) {
        // Android 13+ menyamarkan isi ini di pratinjau clipboard.
        clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    }
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
    toast(context, "Copied")
}

private fun share(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, null))
}

private fun open(context: Context, url: String) =
    start(context, Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE), "No browser found")

private fun start(context: Context, intent: Intent, error: String) {
    runCatching { context.startActivity(intent) }.onFailure { toast(context, error) }
}

private fun toast(context: Context, message: String) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
