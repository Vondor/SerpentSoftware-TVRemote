# Google Play

**Internal test only.** The app stays in Play's internal test, for the maintainer's own devices, and is not
published in the store: its Input button and app grid need the launcher fork (`Vondor/cleanyourtv`, branch
`vetro-look-my-tokyo`), which other people's TVs don't have.

**Status (30 December 2026):** the setup below is done, and the first automatic upload (0.261230.1) reached the
internal test.

Builds of `main` go to Google Play's **internal testing** track by themselves
(`.github/workflows/build.yml`, step "Upload to Google Play"). Testers install the app once from Play
and then get every update like any other Play app. A merge that changes only
documents or GitHub files is not uploaded; to upload anyway, start the *build* workflow by hand on `main`.

The signing key and the Google key are secrets of the GitHub environment `play`, which only `main` may use, so a
workflow on another branch can't read them. If one is missing, the `play` job stops with an error.

## One-time setup (maintainer)

1. **Upload key.** On your own computer, never in the repository:
   `keytool -genkeypair -v -keystore upload.jks -alias upload -keyalg RSA -keysize 4096 -validity 10000`.
   Keep `upload.jks` and its passwords in a password manager. Add these
   secrets to the environment `play`, not to the repository:
   `SIGNING_KEYSTORE_B64` (`base64 -w0 upload.jks`), `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`
   (`upload`) and `SIGNING_KEY_PASSWORD`. Play refuses builds signed with a debug key.
2. **App entry.** Play Console > Create app: name "SerpentSoftware TV Remote", package name
   `de.serpentsoftware.tvremote` (permanent, and registered by creating the app), default language
   English (United Kingdom), en-GB, app, free. Accept Play App Signing (Google holds the
   app signing key; your key is only the upload key).
3. **First upload by hand.** Google's API cannot register a new app. Download the `.aab` from the
   [latest release](https://github.com/Vondor/SerpentSoftware-TVRemote/releases/latest) (or `tv-remote-aab`
   from the latest green run of `main` on the Actions tab), then Testing > Internal testing > Create new release,
   upload the `.aab`, and roll it out.
4. **App content.** Privacy policy URL
   `https://github.com/Vondor/SerpentSoftware-TVRemote/blob/main/docs/privacy.md`; Data safety: no data
   collected, no data shared; Ads: no; content rating questionnaire; target audience 18+ (or all ages);
   store listing with icon 512x512, feature graphic 1024x500 and at least two phone screenshots.
   Other developers report that Play's API refuses finished releases while the app is a draft ("Only releases
   with status draft may be created on draft app"). Here, with this step done, the upload worked although Play
   Console still showed the app as a draft.
5. **Service account.** In Google Cloud Console: create a project, enable the *Google Play Android
   Developer API*, create a service account without any project role, and under Keys > Add key > Create new
   key a JSON key for it. In Play Console > Users and permissions > Invite new users: the service account's
   e-mail, with access to this app only and the permissions to view app information and to release to testing
   tracks, never to production. Add the JSON file's content to the environment `play` as `PLAY_SERVICE_ACCOUNT_JSON`, then
   delete the downloaded file.
6. **Testers.** Testing > Internal testing > Testers: create an e-mail list with the Google accounts
   of up to 100 testers, save, and send them the opt-in link. Each tester opens it on the phone,
   accepts, and installs from Play.

## If the app ever goes public

This needs a new decision by the maintainer, and the app would first have to hide what a TV doesn't support.
A personal developer account created after 13 November 2023 also needs a closed test with at least 12 testers who stay opted in for 14
days in a row before Production can be requested
([Play Console Help](https://support.google.com/googleplay/android-developer/answer/14151465)).
Internal testing has no such wait.

## Updating from a sideloaded APK

Google signs the Play version with its own key, so it cannot update an APK from GitHub Releases, and the
two cannot be installed side by side: since 0.261215.0 both use the package name
`de.serpentsoftware.tvremote`. Uninstall the APK first, then install from Play and pair each TV once more.
(0.261213.5 and older had another package name; uninstall those too.)

The upload key was replaced at the end of December 2026, because the first one was lost. An APK signed with
the new key can't update 0.261215.0 or older from GitHub either; uninstall that one first. The Play version is not affected.
