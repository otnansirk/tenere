<img src="docs/icon.svg" width="88" alt="">

# Tenere

Text, code and document scanner plus mock GPS location in one Android app. Free, no account, no root.

**[Download the latest APK](https://github.com/otnansirk/tenere/releases/latest/download/Tenere.apk)** · [Website](https://tenere.kirimna.com) · [All versions](https://github.com/otnansirk/tenere/releases)

Needs Android 8.0 or newer on a 64-bit ARM phone.

## Features

**Scan**
- **Text:** point at a social media account, phone number, bank account, email or website, then tap it to open, call, save or copy
- **Code:** QR codes and common barcodes, several at once, each with its own number
- Tap one item to scan just that; double-tap to focus and scan again
- Wi-Fi, contact and QRIS codes shown as readable details
- Works offline, with a history of scanned codes

**Documents**
- Scan paper into clean pages and share them as PDF or JPG (needs Google Play services)

**Fake GPS**
- Pick a point on the map, or search for a place or coordinates
- Follow a route along real roads at the speed you choose
- Save favorite places
- Keeps running in the background, with a Stop button in the notification

**Start screen**
- Tenere opens on the screen you use most, and adjusts when your habits change

## Install

1. Download the APK on your phone and open it. Allow installs from your browser if Android asks.
2. For Fake GPS, turn on Developer options: in Settings, open **About phone** and tap **Build number** seven times.
3. In **Developer options**, tap **Select mock location app** and choose **Tenere**.
4. In Tenere, open the **Fake GPS** tab, pick a place and press **Start**. Press **Stop** to return to your real location.

To update, install the new APK over the old one. Your data stays.

## Good to know

- Tenere uses Android's official mock location feature and does not hide it. Other apps can tell that the location is mocked, and some may refuse to work.
- Maps, ride-hailing and find-my-phone services also receive the mock location until you press Stop.
- Text scanning reads Latin letters and looks for clues such as "IG", "WA" or a bank name near the text. It can misread a character, so check an account number and the recipient's name before you transfer money.
- Text and codes are read on your phone. Nothing is opened or searched until you tap it.
- Scan history, documents, favorites and the screens you use most are stored on your phone. Maps, place search and routes use online services. Google's scanning components may send usage diagnostics to Google.

## Build from source

You need JDK 17 or 21 and the Android SDK with platform 35. Set `ANDROID_HOME`, then run:

```bash
./gradlew assembleRelease
./gradlew testDebugUnitTest lintDebug
```

Without the release key, the build is signed with your debug key and installs as **Tenere Dev**, next to the released app.

`dev.sh` runs the same Gradle tasks with an SDK and caches kept in `.toolchain/`, for example `./dev.sh assembleRelease`.

| Path | Contents |
|---|---|
| `app/` | The Android app (Kotlin, Jetpack Compose) |
| `docs/` | The website, served by GitHub Pages |
| `tools/make_map_style.py` | Generates the map style in `app/src/main/assets/` |
| `.github/workflows/release.yml` | Builds and publishes releases |

## Release

Pushing a tag such as `v1.2.3` runs the tests, builds the signed APK and publishes it as the latest release. The app version comes from the tag.

The workflow needs two repository secrets: `TENERE_KEYSTORE_BASE64` (the keystore, with key alias `tenere`) and `TENERE_KEYSTORE_PASSWORD`.

## Credits

Map data © [OpenStreetMap](https://www.openstreetmap.org/copyright) contributors, tiles by [OpenFreeMap](https://openfreemap.org), rendering by [MapLibre](https://maplibre.org), routes by [FOSSGIS OSRM](https://routing.openstreetmap.de).

## License

[MIT](LICENSE) © otnansirk. Libraries and map data keep their own licenses.
