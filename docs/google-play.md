# Google Play

**Status (30 December 2026):** the signing secrets (step 1) are set; steps 2 to 6 are open, so nothing has
been uploaded to Google Play yet.

Once the setup below is done, builds of `main` go to Google Play's **internal testing** track by themselves
(`.github/workflows/build.yml`, step "Upload to Google Play"). Testers install the app once from Play
and then get every update like any other Play app. Moving a build to closed testing or production
stays a step done by hand in Play Console.

The step runs only when the repository has both the signing secrets and `PLAY_SERVICE_ACCOUNT_JSON`.

## One-time setup (maintainer)

1. **Upload key.** On your own computer, never in the repository:
   `keytool -genkeypair -v -keystore upload.jks -alias upload -keyalg RSA -keysize 4096 -validity 10000`.
   Keep `upload.jks` and its passwords in a password manager. Add the repository secrets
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
5. **Service account.** In Google Cloud Console: create a project, enable the *Google Play Android
   Developer API*, create a service account and a JSON key for it. In Play Console > Users and
   permissions > Invite new users: the service account's e-mail, with access to this app and the right
   to release to testing tracks. Add the JSON file's content as the secret `PLAY_SERVICE_ACCOUNT_JSON`,
   then delete the downloaded file.
6. **Testers.** Testing > Internal testing > Testers: create an e-mail list with the Google accounts
   of up to 100 testers, save, and send them the opt-in link. Each tester opens it on the phone,
   accepts, and installs from Play.

## Going public

A personal developer account needs a closed test with at least 12 testers who stay opted in for 14
days in a row before Production can be requested
([Play Console Help](https://support.google.com/googleplay/android-developer/answer/14151465)).
Internal testing has no such wait.

## Updating from a sideloaded APK

Google signs the Play version with its own key, so it cannot update an APK from GitHub Releases, and the
two cannot be installed side by side: since 0.261215.0 both use the package name
`de.serpentsoftware.tvremote`. Uninstall the APK first, then install from Play and pair each TV once more.
(0.261213.5 and older had another package name; uninstall those too.)
