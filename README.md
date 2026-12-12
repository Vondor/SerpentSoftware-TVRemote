# TV Remote

A small Android phone remote for Android TV and Google TV sets on the home Wi-Fi.
It speaks Google's **Android TV Remote protocol v2**, the same one the Google TV app uses,
so the TVs need **no ADB / developer options**: you pair once with a code shown on the TV.

- Several TVs, switch with one tap (long-press a TV for pair again / rename / remove)
- Finds TVs on the Wi-Fi by itself (`_androidtvremote2._tcp`), or enter an IP
- D-pad with hold-to-repeat, OK, Back, Home, Play/Pause, Power, Input, Settings
- Volume +/− and Mute, and the phone's own volume buttons control the TV while the app is open
- Type text into the TV's search fields from the phone keyboard
- Under the controls, a grid of the TV's apps as its Home screen shows them; a tap opens the app on the TV
  (needs the Vetro launcher fork with the theme key `share_apps`, see below)
- No accounts, no internet, no dependencies; English and German

## How it works

| Port | What |
|---|---|
| 6467 | Pairing. TLS with this phone's self-signed certificate; the TV shows a 6-character hex code, the app sends SHA-256(client modulus, client exponent, TV modulus, TV exponent, last 4 code digits). |
| 6466 | Commands. Same certificate; the TV pins it. The app pins the TV's certificate after pairing, so a TV that was reset asks to pair again. |

| 6470 | App grid (optional). Plain HTTP, read-only: the Vetro launcher fork (`TileShare`, theme key `share_apps`) answers `GET /apps` and `GET /tile?pkg=`. The tap itself goes over 6466 as `market://launch?id=<package>`. |

The TV side is the system app *Android TV Remote Service* (`com.google.android.tv.remote.service`).
Don't disable it when debloating. If pairing stops working, clear that app's storage on the TV
(Settings > Apps > System apps > Android TV Remote Service > Clear data) and pair again.

Code: `Proto` (minimal protobuf), `Pairing`, `RemoteConnection`, `Identity` (client certificate)
are plain Java and unit-tested on the JVM; `MainActivity`, `Devices`, `Discovery` are the Android UI.

## Build

CI (`.github/workflows/build.yml`) runs the tests, lint and a signed release build on every push,
and uploads the APK as the `tv-remote-apk` artifact. Locally: JDK 17 and Android SDK 34,
then `./gradlew testReleaseUnitTest lintRelease assembleRelease` (signed with the debug key
unless `SIGNING_KEYSTORE` and friends are set).

Protocol reference: [androidtvremote2](https://github.com/tronikos/androidtvremote2) (Apache-2.0),
whose message layout this app re-implements by hand.
