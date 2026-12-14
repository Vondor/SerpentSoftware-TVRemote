# AGENTS.md

Instructions for coding agents working in this repository. People start with [README.md](README.md).
This product is run by the maintainer's agent team: the team-wide rules (roles, Sprints, pull requests,
work log, versioning, repository settings) live in the team's Agent-Teams repository and its
`projects/serpentsoftware-tvremote/README.md`. Where they differ, this file wins on this product's code.

## What this is

A plain-Java Android phone remote (package `de.serpentsoftware.tvremote`, `minSdk` 26, no dependencies) for
Android TV and Google TV over Google's Android TV Remote protocol v2: pairing on port 6467, commands on
6466. Optional extras: the app grid over plain HTTP on port 6470 from the launcher fork
(`Vondor/cleanyourtv`, branch `vetro-look-my-tokyo`, theme key `share_apps`), and Wake-on-LAN.

| Path | What |
|---|---|
| `app/src/main/java/de/serpentsoftware/tvremote/` | `Proto`, `Pairing`, `RemoteConnection`, `Identity` (protocol, unit-tested on the JVM); `Wol`; `Devices`, `Discovery`, `TvApps`, `Highlight`, `MainActivity` (UI) |
| `app/src/test/` | JUnit tests, run with `testReleaseUnitTest` |
| `tools/build-version.sh` | the version, see below |
| `.github/workflows/build.yml` | CI: tests, lint, release build, APK artifact |

## Before a pull request

- JDK 17 (not newer: Gradle 8.14) and Android SDK 36:
  `./gradlew --no-daemon testReleaseUnitTest lintRelease assembleRelease`. Lint stays at zero errors.
- A layout change is checked on a 360 dp wide phone (a render or a screenshot) before it is handed over:
  no text glyphs as icons, `baselineAligned="false"` on button rows, no `layout_margin` in a style.
- Strings in English (`values/`) and German (`values-de/`).
- One topic per pull request; title `area: what changed`. Labels: one kind (`step`, `fix`, `ui-round`)
  and the `area:*` it touches.

## Versioning

`0.YYMMDD.N`, worked out from git at build time by `tools/build-version.sh` (Agent-Teams
`general/rules/versioning.md`): YYMMDD is the UTC date of the commit, N its place among that day's commits
on main's first-parent line. A change never edits `versionCode` or `versionName`. `version.properties`
(the fallback for builds without git) is edited only in the change that prepares a build for users.
A build from another branch or a dirty tree ends in `-dev`. Releases are tagged `v<number>` on the commit
the APK was built from.

## Human gates (the maintainer decides)

- Releases, their tags and the signing key. Releases are signed with the maintainer's key; a new key
  forces every user to uninstall once, so it never changes without him.
- The major version (0 until he declares a release), the licence, new dependencies.
- New permissions or any network use beyond the TVs on the home network. No analytics, no accounts.

Other product pull requests by the team may be merged by the team once CI is green.

## Privacy

No IP addresses, MAC addresses, serial numbers, Wi-Fi names or account emails in code, tests, commits,
issues or screenshots. Tests use `192.168.1.50` and `12:34:56:ab:cd:ef`.
