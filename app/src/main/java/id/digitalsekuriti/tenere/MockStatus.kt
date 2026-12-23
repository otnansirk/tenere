package id.digitalsekuriti.tenere

/** State of the Google Play services path. */
enum class PlayState { WAITING, CONFIRMED, NO_PERMISSION, NOT_INSTALLED }

/** The status shown, based on the location read back, not just on the button that was tapped. */
enum class MockStatus(val title: String, val detail: String? = null) {
    OFF("Fake GPS is off"),
    STARTING("Starting..."),
    ON("Fake GPS is on"),
    NEEDS_PERMISSION(
        "Fake GPS is partly on",
        "Tenere needs location permission. Without it, some apps may still see your real location.",
    ),
    UNCONFIRMED(
        "Fake GPS is partly on",
        "Not every location source could be confirmed. Some apps may still see your real location.",
    ),
}

private const val STARTING_MS = 10_000L

fun mockStatus(androidOk: Boolean, play: PlayState, sinceStartMs: Long): MockStatus = when {
    play == PlayState.NO_PERMISSION -> MockStatus.NEEDS_PERMISSION
    androidOk && play != PlayState.WAITING -> MockStatus.ON
    sinceStartMs < STARTING_MS -> MockStatus.STARTING
    else -> MockStatus.UNCONFIRMED
}

/** The location read back may lag a few seconds behind while a route is running. */
fun matches(read: GeoPoint, isMock: Boolean, target: GeoPoint, speedKmh: Int): Boolean =
    isMock && read.distanceTo(target) <= 20 + speedKmh / 3.6 * 5
