package id.digitalsekuriti.tenere

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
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
        FindingKind.BANK -> R.drawable.ic_bank
        FindingKind.EMAIL -> R.drawable.ic_mail
        FindingKind.WEBSITE -> R.drawable.ic_open
        FindingKind.TEXT -> R.drawable.ic_raw
    }

private val Social.logo: Int
    get() = when (this) {
        Social.INSTAGRAM -> R.drawable.logo_instagram
        Social.TIKTOK -> R.drawable.logo_tiktok
        Social.FACEBOOK -> R.drawable.logo_facebook
        Social.THREADS -> R.drawable.logo_threads
        Social.X -> R.drawable.logo_x
        Social.YOUTUBE -> R.drawable.logo_youtube
        Social.TELEGRAM -> R.drawable.logo_telegram
    }

/** Text found by the camera; tap it to see the options. */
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

/** The text can be corrected first, because l, I and 1 are easily mixed up by the camera. */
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
                    FindingKind.BANK -> "Bank account"
                    FindingKind.EMAIL -> "Email"
                    FindingKind.WEBSITE -> "Website"
                    FindingKind.TEXT -> "Text"
                },
                if (finding.kind == FindingKind.BANK) "Check every digit and the recipient's name before you transfer"
                else "Check the text before you open it",
                onDismiss,
            )
            OutlinedTextField(
                value, { value = it },
                Modifier.fillMaxWidth(),
                singleLine = finding.kind != FindingKind.TEXT,
                shape = RoundedCornerShape(14.dp),
                prefix = if (finding.kind == FindingKind.ACCOUNT && ' ' !in value) ({ Text("@") }) else null,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType = when (finding.kind) {
                        FindingKind.ACCOUNT -> KeyboardType.Ascii
                        FindingKind.PHONE -> KeyboardType.Phone
                        FindingKind.BANK -> KeyboardType.Number
                        FindingKind.EMAIL -> KeyboardType.Email
                        FindingKind.WEBSITE -> KeyboardType.Uri
                        FindingKind.TEXT -> KeyboardType.Text
                    },
                ),
            )
            when (finding.kind) {
                FindingKind.ACCOUNT -> {
                    // Networks matching the hint come first, in color; the others can still be chosen.
                    val others = Social.entries - finding.socials.toSet()
                    if (finding.socials.isNotEmpty()) SocialRows(finding.socials, true) { if (ready) open(context, it.url(value)) }
                    SocialRows(others, false) { if (ready) open(context, it.url(value)) }
                    ActionBar { ActionIcon(R.drawable.ic_copy, "Copy") { copy(context, value.trim()) } }
                }
                FindingKind.PHONE -> ActionBar {
                    ActionIcon(R.drawable.ic_contact, "Save contact") { if (ready) saveContact(context, Contact("", listOf(value.trim()))) }
                    val call = @Composable {
                        ActionIcon(R.drawable.ic_phone, "Call", primary = !finding.whatsapp) {
                            if (ready) start(context, Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", value.trim(), null)), "No phone app found")
                        }
                    }
                    if (finding.whatsapp) call()
                    ActionIcon(R.drawable.logo_whatsapp, "WhatsApp", logo = true) {
                        if (ready) open(context, whatsAppUrl(value))
                    }
                    if (!finding.whatsapp) call()
                    ActionIcon(R.drawable.ic_copy, "Copy") { copy(context, value.trim()) }
                }
                FindingKind.BANK -> {
                    val digits = value.filter { it.isDigit() }
                    // Groups of four are easier to compare with the printed number.
                    Detail("Check the number", digits.chunked(4).joinToString(" "), copyable = false)
                    Detail("Bank", finding.bank.orEmpty(), copyable = false)
                    Detail("Name", finding.owner.orEmpty(), copyable = false)
                    ActionBar {
                        ActionIcon(R.drawable.ic_copy, "Copy", primary = true) { if (digits.isNotEmpty()) copy(context, digits) }
                    }
                }
                FindingKind.TEXT -> ActionBar {
                    ActionIcon(R.drawable.ic_search, "Search") {
                        if (ready) open(context, "https://www.google.com/search?q=" + Uri.encode(value.trim()))
                    }
                    ActionIcon(R.drawable.ic_copy, "Copy", primary = true) { copy(context, value.trim()) }
                }
                FindingKind.EMAIL -> ActionBar {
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
                    ActionBar {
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
        if (i > 0) HorizontalDivider(Modifier.padding(start = 58.dp))
        val color = if (suggested) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button) { onPick(social) }.padding(16.dp, 11.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(painterResource(social.logo), null, Modifier.size(28.dp))
            Text(
                if (suggested) "Open in ${social.label}" else social.label,
                Modifier.weight(1f),
                color = color,
                fontSize = 17.sp,
            )
            Icon(painterResource(R.drawable.ic_open), null, Modifier.size(22.dp), color)
        }
    }
}
