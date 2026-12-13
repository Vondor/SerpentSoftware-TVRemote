## What changed

<!-- One or two sentences: what changed and why. Link the issue: Fixes #N. -->

**Made by:** <!-- the maintainer, or the AI by its tool name and model -->

**Tested on:** <!-- phone and Android version, TV model and Android version; or "unit tests only" -->

## Checks

- [ ] `./gradlew --no-daemon testReleaseUnitTest lintRelease assembleRelease` passes, lint has zero errors
- [ ] A layout change was checked on a 360 dp wide phone (screenshot or render below)
- [ ] Strings in English and German
- [ ] No IP addresses, MAC addresses, serials, Wi-Fi names or emails in code, tests or screenshots
- [ ] No hand-edited `versionCode` / `versionName` (`version.properties` only in a "Prepare … for users" change)

## Human gates

Tick each that applies, or the last line.

- [ ] Release, tag or signing key
- [ ] Major version
- [ ] Licence or third-party code
- [ ] New dependency
- [ ] New permission, or network use beyond the TVs on the home network
- [ ] No human gate applies
