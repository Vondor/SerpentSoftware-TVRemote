# TV Remote

A small Android phone remote for Android TV and Google TV sets on the home Wi-Fi.
It speaks Google's **Android TV Remote protocol v2**, the same one the Google TV app uses,
so the TVs need **no ADB / developer options**: you pair once with a code shown on the TV.

<img src="docs/remote.jpg" alt="The remote: TV chips, Power, Settings, Home, Inputs, D-pad, volume, Back and the TV's apps as tiles" width="300">

Made for two TVs cleaned up with [cleanyourtv](https://github.com/Gathin23/cleanyourtv): a JVC LT-39VAH3055
(Android TV 11) and a WiMiUS G2 projector (Google TV 14), on a Redmi 15C phone (Android 16).
Unofficial, not affiliated with Google.

## Install

**Made for TVs with the author's launcher build.** The Input button and the app grid work only with the
[launcher fork, branch `vetro-look-my-tokyo`](https://github.com/Vondor/cleanyourtv/tree/vetro-look-my-tokyo);
the Settings button may need it too, depending on the TV. The original launcher's main branch does not have
these parts. That is why the app is not offered publicly on Google Play: it is meant for Play's internal test
only, for the maintainer's own devices ([docs/google-play.md](docs/google-play.md)).

To try it anyway, download `tv-remote-<version>.apk` from [Releases](../../releases/latest) and open it on the phone
(allow installing from that app once), or build it yourself (below). Releases are signed with the
author's own key; check it with `apksigner verify --print-certs` before installing an update.

On first start tap **+**: TVs on the Wi-Fi are listed, or enter the TV's IP address. The TV shows a
6-character code; type it in and you're paired.

**Permissions:** `INTERNET` and `ACCESS_NETWORK_STATE`, for the home network only. The app talks to
your TVs and nothing else: no accounts, no analytics, no servers ([privacy policy](docs/privacy.md)).

- Several TVs, switch with one tap (long-press a TV for pair again / rename / remove)
- Finds TVs on the Wi-Fi by itself (`_androidtvremote2._tcp`), or enter an IP
- D-pad with hold-to-repeat, OK, Back, Home, Play/Pause, Power, Input, Settings
- Volume +/− and Mute, and the phone's own volume buttons control the TV while the app is open
- Type text into the TV's search fields from the phone keyboard
- Under the controls, a grid of the TV's apps as its Home screen shows them; a tap opens the app on the TV
  (needs the [launcher fork](https://github.com/Vondor/cleanyourtv/tree/vetro-look-my-tokyo) with the theme
  key `share_apps`; Input needs the fork too, and Settings on some TVs)
- Power wakes a TV from standby with Wake-on-LAN (see below)
- No accounts, no cloud, no dependencies; English and German

## How it works

| Port | What |
|---|---|
| 6467 | Pairing. TLS with this phone's self-signed certificate; the TV shows a 6-character hex code, the app sends SHA-256(client modulus, client exponent, TV modulus, TV exponent, last 4 code digits). |
| 6466 | Commands. Same certificate; the TV pins it. The app pins the TV's certificate after pairing, so a TV that was reset asks to pair again. |
| 6470 | App grid (optional). Plain HTTP, read-only: the launcher fork (`TileShare`, theme key `share_apps`) answers `GET /apps` and `GET /tile?pkg=`. The tap itself goes over 6466 as `market://launch?id=<package>`. |

The TV side is the system app *Android TV Remote Service* (`com.google.android.tv.remote.service`).
Don't disable it when debloating. If pairing stops working, clear that app's storage on the TV
(Settings > Apps > System apps > Android TV Remote Service > Clear data) and pair again.

Code: `Proto` (minimal protobuf), `Pairing`, `RemoteConnection`, `Identity` (client certificate)
are plain Java and unit-tested on the JVM; `MainActivity`, `Devices`, `Discovery` are the Android UI.

## Switching on from standby

Many TVs leave the network about 10 seconds after standby, so the remote key no longer reaches them.
Power then sends a Wake-on-LAN packet instead: hold the TV's name, choose *Wake-on-LAN (MAC address)*
and enter the TV's MAC address (the router's device list shows it). The TV must allow it: on Android TV
the setting for network standby or Wake-on-LAN must be on; on Google TV the energy mode that keeps the
network in standby (for example *Optimised*), and on Wi-Fi the device MAC rather than a random one.

If the router gives a TV a new address, the app looks for it on the network and takes the TV whose
certificate matches the pairing; *Change address* in the same menu sets it by hand.

## Build

CI (`.github/workflows/build.yml`) runs the tests, lint and a release build on every push and pull
request, and uploads the APK and the Play bundle as the `tv-remote-apk` and `tv-remote-aab` artifacts. They are signed
with the release key from the repository secrets; pull requests from forks get no secrets and use the CI's
debug key. The maintainer publishes the releases. Locally: JDK 17 and Android SDK 36,
then `./gradlew testReleaseUnitTest lintRelease assembleRelease` (signed with the debug key
unless `SIGNING_KEYSTORE` and friends are set).

The version is `0.YYMMDD.N`, worked out from git at build time by `tools/build-version.sh`
(UTC date of the commit, N = its place among that day's commits on main). A build from another
branch or with uncommitted changes ends in `-dev`. The APK is named `tv-remote-<version>.apk`.
Never edit a version by hand; `version.properties` is only the fallback for builds without git.

Protocol reference: [androidtvremote2](https://github.com/tronikos/androidtvremote2) (Apache-2.0),
whose message layout this app re-implements by hand.

## Licence

GPL-3.0-or-later, see [LICENSE](LICENSE). Copyright (C) 2026 Vondor (SerpentSoftware).
Changed versions that you share must stay under the same licence, with their source.
