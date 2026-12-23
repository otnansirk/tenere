package id.digitalsekuriti.tenere

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

const val MAX_STOPS = 8
private val SPEEDS = 1f..120f

/** Isian rute sebelum dijalankan. [route] kosong lagi setiap kali titik atau modanya berubah. */
data class RoutePlan(
    val stops: List<GeoPoint> = emptyList(),
    val mode: TravelMode = TravelMode.CAR,
    val speedKmh: Int = TravelMode.CAR.speedKmh,
    val backAndForth: Boolean = false,
    val route: Route? = null,
)

fun stopLetter(index: Int): String = ('A' + index).toString()

@Composable
fun Segments(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(3.dp),
    ) {
        options.forEachIndexed { i, label ->
            Text(
                label,
                Modifier.weight(1f).clip(CircleShape)
                    .background(if (i == selected) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent)
                    .clickable(role = Role.Tab) { onSelect(i) }.padding(vertical = 8.dp),
                textAlign = TextAlign.Center,
                fontSize = 14.sp,
                fontWeight = if (i == selected) FontWeight.SemiBold else FontWeight.Normal,
            )
        }
    }
}

fun tripStatus(trip: Trip): String = when {
    trip.arrived -> "Arrived"
    trip.paused -> "Paused"
    else -> "Moving at ${trip.speedKmh} km/h"
}

/** Pegangan panel: ketuk, atau geser ke bawah untuk melipat dan ke atas untuk membuka. */
@Composable
fun PanelHandle(collapsed: Boolean, onChange: (Boolean) -> Unit) {
    var dragged by remember { mutableFloatStateOf(0f) }
    val change by rememberUpdatedState(onChange)
    Box(
        Modifier.fillMaxWidth()
            .draggable(
                rememberDraggableState { dragged += it },
                Orientation.Vertical,
                onDragStarted = { dragged = 0f },
                onDragStopped = { if (dragged > 20) change(true) else if (dragged < -20) change(false) },
            )
            .clickable(
                interactionSource = null, indication = null, role = Role.Button,
                onClickLabel = if (collapsed) "Expand panel" else "Collapse panel",
            ) { change(!collapsed) }
            .height(32.dp),
        Alignment.Center,
    ) {
        Box(Modifier.size(40.dp, 5.dp).clip(CircleShape).background(MaterialTheme.colorScheme.outline))
    }
}

/** Menggantikan Stop selama lokasinya belum dipastikan, supaya ketukan ganda tidak menghentikannya. */
@Composable
fun StartingButton(modifier: Modifier) {
    Button({}, modifier.height(50.dp), enabled = false, shape = CircleShape) {
        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(10.dp))
        Text("Starting...", fontSize = 16.sp)
    }
}

@Composable
fun SmallButton(
    label: String,
    container: Color = MaterialTheme.colorScheme.primary,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val quiet = container == MaterialTheme.colorScheme.surfaceContainerHighest
    Button(
        onClick, Modifier.height(40.dp), enabled, CircleShape,
        ButtonDefaults.buttonColors(container, if (quiet) MaterialTheme.colorScheme.primary else Color.White),
        contentPadding = PaddingValues(horizontal = 16.dp),
    ) { Text(label, fontSize = 14.sp, maxLines = 1) }
}

@Composable
fun StopBadge(letter: String) {
    Box(Modifier.size(24.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), Alignment.Center) {
        Text(letter, color = Color.White, fontSize = 13.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun RoutePlanner(
    plan: RoutePlan,
    loading: Boolean,
    nameOf: (GeoPoint) -> String,
    onChange: (RoutePlan) -> Unit,
    onAddStop: () -> Unit,
    onFind: () -> Unit,
    onStart: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (plan.stops.isEmpty()) {
            Text(
                "Move the map so the pin is on your starting point, then add it.",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            RowGroup(Modifier.heightIn(max = 126.dp)) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    plan.stops.forEachIndexed { i, stop ->
                        Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            StopBadge(stopLetter(i))
                            Text(
                                nameOf(stop), Modifier.weight(1f).padding(horizontal = 12.dp),
                                fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            CircleButton(
                                R.drawable.ic_close, "Remove stop ${stopLetter(i)}",
                                { onChange(plan.copy(stops = plan.stops.filterIndexed { n, _ -> n != i }, route = null)) },
                                size = 26.dp, container = Color.Transparent, enabled = !loading,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
        Segments(TravelMode.entries.map { it.label }, plan.mode.ordinal) {
            val mode = TravelMode.entries[it]
            if (mode != plan.mode && !loading) onChange(plan.copy(mode = mode, speedKmh = mode.speedKmh, route = null))
        }
        SpeedSlider(plan.speedKmh) { onChange(plan.copy(speedKmh = it)) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Back and forth", Modifier.weight(1f), fontSize = 15.sp)
            Switch(plan.backAndForth, { onChange(plan.copy(backAndForth = it)) })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val button = Modifier.weight(1f).height(50.dp)
            if (plan.stops.size < MAX_STOPS && plan.route == null) {
                FilledTonalButton(
                    onAddStop, button, enabled = !loading, shape = CircleShape,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.primary,
                    ),
                ) { Text(if (plan.stops.isEmpty()) "Add start" else "Add stop", fontSize = 16.sp) }
            }
            if (plan.route != null) {
                Button(onStart, button, shape = CircleShape) { Text("Start", fontSize = 16.sp) }
            } else if (plan.stops.size >= 2) {
                Button(onFind, button, enabled = !loading, shape = CircleShape) {
                    if (loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    else Text("Find route", fontSize = 16.sp)
                }
            }
        }
        plan.route?.let {
            Text(
                "${formatDistance(it.length)} · about ${formatDuration(it.length, plan.speedKmh)}\n" +
                    "Route by FOSSGIS (routing.openstreetmap.de), © OpenStreetMap contributors",
                fontSize = 12.sp, lineHeight = 16.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun TripControls(trip: Trip, starting: Boolean, onSpeed: (Int) -> Unit, onPause: (Boolean) -> Unit, onStop: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(tripStatus(trip), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        LinearProgressIndicator({ (trip.traveled / trip.route.length).toFloat() }, Modifier.fillMaxWidth())
        Text(
            "${formatDistance(trip.traveled)} of ${formatDistance(trip.route.length)}",
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!trip.arrived) SpeedSlider(trip.speedKmh, onSpeed)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (starting) {
                StartingButton(Modifier.weight(1f))
                return@Row
            }
            val button = Modifier.weight(1f).height(50.dp)
            if (!trip.arrived) {
                Button({ onPause(!trip.paused) }, button, shape = CircleShape) {
                    Text(if (trip.paused) "Resume" else "Pause", fontSize = 16.sp)
                }
            }
            Button(
                onStop, button, shape = CircleShape,
                colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.error, Color.White),
            ) { Text("Stop", fontSize = 16.sp) }
        }
    }
}

@Composable
private fun SpeedSlider(speedKmh: Int, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Speed", fontSize = 15.sp)
        Slider(
            speedKmh.toFloat(), { onChange(it.roundToInt()) },
            Modifier.weight(1f).padding(horizontal = 12.dp).height(36.dp), valueRange = SPEEDS,
        )
        Text("$speedKmh km/h", Modifier.width(68.dp), fontSize = 15.sp, textAlign = TextAlign.End)
    }
}
