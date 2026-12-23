package id.digitalsekuriti.tenere

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val FindingKind.icon: Int
    get() = when (this) {
        FindingKind.ACCOUNT -> R.drawable.ic_contact
        FindingKind.PHONE -> R.drawable.ic_phone
        FindingKind.EMAIL -> R.drawable.ic_mail
        FindingKind.WEBSITE -> R.drawable.ic_open
    }

/** Teks yang ditemukan kamera; ketuk untuk melihat pilihannya. */
@Composable
fun FindingChips(chips: List<Chip>, onPick: (Finding) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        chips.forEach { chip ->
            key(chip.finding.id) {
                Row(
                    Modifier.widthIn(max = 320.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.72f))
                        .clickable(role = Role.Button) { onPick(chip.finding) }
                        .padding(start = 16.dp, end = 20.dp, top = 8.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(painterResource(chip.finding.kind.icon), null, Modifier.size(22.dp), Color.White)
                    Column(Modifier.weight(1f, fill = false)) {
                        Text(
                            chip.finding.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Text(chip.finding.subtitle, color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp, lineHeight = 14.sp)
                    }
                }
            }
        }
    }
}

/** Isi bisa diperbaiki dulu, karena huruf seperti l, I, dan 1 mudah tertukar saat dibaca kamera. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FindingSheet(finding: Finding, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var value by remember(finding) { mutableStateOf(finding.value) }
    val ready = value.isNotBlank()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SheetHeader(
                when (finding.kind) {
                    FindingKind.ACCOUNT -> "Find this account"
                    FindingKind.PHONE -> "Phone number"
                    FindingKind.EMAIL -> "Email"
                    FindingKind.WEBSITE -> "Website"
                },
                "Check the text before you open it",
                onDismiss,
            )
            OutlinedTextField(
                value, { value = it },
                Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                prefix = if (finding.kind == FindingKind.ACCOUNT && ' ' !in value) ({ Text("@") }) else null,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType = when (finding.kind) {
                        FindingKind.ACCOUNT -> KeyboardType.Ascii
                        FindingKind.PHONE -> KeyboardType.Phone
                        FindingKind.EMAIL -> KeyboardType.Email
                        FindingKind.WEBSITE -> KeyboardType.Uri
                    },
                ),
            )
            when (finding.kind) {
                FindingKind.ACCOUNT -> {
                    // Yang sesuai petunjuk di atas dan berwarna; sisanya tetap bisa dipilih.
                    val others = Social.entries - finding.socials.toSet()
                    if (finding.socials.isNotEmpty()) SocialRows(finding.socials, true) { if (ready) open(context, it.url(value)) }
                    SocialRows(others, false) { if (ready) open(context, it.url(value)) }
                    Row { ActionIcon(R.drawable.ic_copy, "Copy") { copy(context, value.trim()) } }
                }
                FindingKind.PHONE -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val call = @Composable {
                        ActionIcon(R.drawable.ic_phone, "Call", primary = !finding.whatsapp) {
                            if (ready) start(context, Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", value.trim(), null)), "No phone app found")
                        }
                    }
                    if (!finding.whatsapp) call()
                    ActionIcon(R.drawable.ic_chat, "WhatsApp", primary = finding.whatsapp) {
                        if (ready) open(context, whatsAppUrl(value))
                    }
                    if (finding.whatsapp) call()
                    ActionIcon(R.drawable.ic_contact, "Save contact") { if (ready) saveContact(context, Contact("", listOf(value.trim()))) }
                    ActionIcon(R.drawable.ic_copy, "Copy") { copy(context, value.trim()) }
                }
                FindingKind.EMAIL -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ActionIcon(R.drawable.ic_mail, "Write", primary = true) {
                        if (ready) start(context, Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", value.trim(), null)), "No email app found")
                    }
                    ActionIcon(R.drawable.ic_copy, "Copy") { copy(context, value.trim()) }
                }
                FindingKind.WEBSITE -> {
                    val link = webLinkOrNull(websiteUrl(value.trim()))
                    Text(
                        if (link != null) "This link goes to: ${link.host}" else "This is not a valid website address",
                        color = if (link != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (link != null) ActionIcon(R.drawable.ic_open, "Open", primary = true) { open(context, link.url) }
                        ActionIcon(R.drawable.ic_copy, "Copy") { copy(context, value.trim()) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SocialRows(socials: List<Social>, suggested: Boolean, onPick: (Social) -> Unit) = RowGroup {
    socials.forEachIndexed { i, social ->
        if (i > 0) HorizontalDivider(Modifier.padding(start = 16.dp))
        ActionRow(
            R.drawable.ic_open,
            if (suggested) "Open in ${social.label}" else social.label,
            if (suggested) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        ) { onPick(social) }
    }
}
