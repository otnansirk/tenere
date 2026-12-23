package id.digitalsekuriti.tenere

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Dark = darkColorScheme(
    primary = Color(0xFF0A84FF), onPrimary = Color.White, error = Color(0xFFFF453A),
    background = Color.Black, onBackground = Color.White, surface = Color.Black, onSurface = Color.White,
    onSurfaceVariant = Color(0xFF98989F), outline = Color(0xFF636366), outlineVariant = Color(0xFF38383A),
    surfaceContainerLow = Color(0xFF1C1C1E), surfaceContainer = Color(0xFF161618),
    surfaceContainerHigh = Color(0xFF2C2C2E), surfaceContainerHighest = Color(0xFF3A3A3C),
)
private val Light = lightColorScheme(
    primary = Color(0xFF007AFF), onPrimary = Color.White, error = Color(0xFFFF3B30),
    background = Color(0xFFF2F2F7), onBackground = Color.Black, surface = Color(0xFFF2F2F7), onSurface = Color.Black,
    onSurfaceVariant = Color(0xFF6C6C70), outline = Color(0xFFAEAEB2), outlineVariant = Color(0xFFD8D8DC),
    surfaceContainerLow = Color.White, surfaceContainer = Color(0xFFF9F9F9),
    surfaceContainerHigh = Color(0xFFEFEFF4), surfaceContainerHighest = Color(0xFFE5E5EA),
)

@Composable
fun TenereTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)

/** A fully round button. The touch area stays at least 48dp even when the button is small. */
@Composable
fun CircleButton(
    @DrawableRes icon: Int,
    description: String,
    onClick: () -> Unit,
    size: Dp = 40.dp,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    enabled: Boolean = true,
) {
    Box(
        Modifier.minimumInteractiveComponentSize().size(size).clip(CircleShape).background(container)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), description, Modifier.size(size * 0.5f), if (enabled) tint else tint.copy(alpha = tint.alpha * 0.35f))
    }
}

/** A round icon with a small label below it. */
@Composable
fun ActionIcon(@DrawableRes icon: Int, label: String, primary: Boolean = false, logo: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.width(68.dp).clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier.size(52.dp).clip(CircleShape).background(if (primary) colors.primary else colors.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            if (logo) Image(painterResource(icon), null, Modifier.fillMaxSize())
            else Icon(painterResource(icon), null, Modifier.size(24.dp), if (primary) colors.onPrimary else colors.primary)
        }
        Text(label, fontSize = 11.sp, lineHeight = 13.sp, textAlign = TextAlign.Center, color = colors.onSurfaceVariant)
    }
}

/** A button row on the right side, within reach of the right thumb. The most used button goes last. */
@Composable
fun ActionBar(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp, Alignment.End), content = content)

@Composable
fun SheetHeader(title: String, subtitle: String?, onClose: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        CircleButton(
            R.drawable.ic_close, "Close", onClose, size = 32.dp, tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** A group of rows with rounded corners. */
@Composable
fun RowGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Column(
    modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
    content = content,
)

@Composable
fun ActionRow(@DrawableRes icon: Int, label: String, color: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(16.dp, 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), color = color, fontSize = 17.sp)
        Icon(painterResource(icon), null, Modifier.size(22.dp), color)
    }
}

@Composable
fun LargeTitle(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold)
