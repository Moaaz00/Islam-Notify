# Google Play Store Deployment Checklist — IslamNotify2

Tracking the 7 steps to publish. Status legend: ✅ decided/done · 🔲 pending · 🔨 in progress

---

## 1. Register + verify identity 🔨
**Decision: Individual (personal) account + Non-trader status.**
- Register as an **individual** developer ($25 one-time, no D-U-N-S, no company).
- Verify identity privately with government ID (name + home address stay private with Google, never published).
- Declare **Non-trader** under the DSA → address is NOT published publicly; only a support email shows.
- ⚠️ Constraint: to keep non-trader status the app must stay **free — no ads, no in-app purchases, no monetization**. If that ever changes, must switch to trader and publish a physical address (use a private mailbox/CMRA address, not home).
- TODO: create a dedicated public **support email** (not personal).

## 2. Update the privacy policy

Settings → Preferences → Privacy policy contains English and Arabic policy text (`strings_privacy.xml`, updated 26 December 2026) that works offline. The public policy was previously hosted on Google Sites. Publish the updated `PRIVACY_POLICY_paste-ready.txt` there and verify that the URL registered in Play Console opens while signed out.

The app requests optional `ACCESS_FINE_LOCATION` and `ACCESS_COARSE_LOCATION` (Android 12+ lets the user choose Precise or Approximate; Qibla Map and near-Kaaba accuracy benefit from Precise, while prayer times work with Approximate or a manually chosen city; no background location permission is requested). Users can also choose a city or pin a location on the map without granting device location access. When the Qibla Map or Location Picker map is opened, the app downloads vector map tiles and styling over HTTPS from OpenFreeMap (`https://tiles.openfreemap.org`, OpenStreetMap data), transmitting the device IP address, requested `z/x/y` tile area and a non-personal `User-Agent` (`IslamNotify/<version> ...`); no account or persistent user ID is sent, and Compass-only mode does not fetch map tiles. Android may send coordinates or typed city queries to its geocoding provider. The app saves locations, settings, alarms and athkar data locally; Android may back up eligible files, while pinned Qibla coordinates (`datastore/qibla_location.preferences_pb`) are excluded from cloud backup and device transfer. Release builds include Firebase Crashlytics and Analytics.

## 3. Alarm and playback declarations

Use [the Play Console answers and recording guide](PLAY_DECLARATIONS.md) (update references to version `3.1.0` where needed).

Both `SoundsMediaService` (athan and prayer audio) and `AlarmRingingService` (user-configured alarms) use the media playback service type. In Play Console, review the declared uses and demonstration video against this build. For `USE_FULL_SCREEN_INTENT`, complete the declaration and explain when a user-configured alarm presents its ringing screen. See [Google Play’s declaration requirements](https://support.google.com/googleplay/android-developer/answer/13392821).

## 4. Build the signed release .aab 🔨 current `3.1.0` build & MapLibre R8 check pending
- Keystore VERIFIED: `google_play_upload_keystore` (upload key, 2632 B) resolves from local.properties; all 4 RELEASE_* keys set. (Path shows `C\:/…` = escaped colon in .properties, normal.)
- Current `app/build.gradle.kts` version: `versionName = "3.1.0"`, `versionCode = 30100`, `applicationId = "com.islamnotify"` (PERMANENT once published; bump version every future upload).
- Previous baseline note: the earlier `1.0` (`versionCode = 1`, 17.3 MB) release bundle built and was smoke-tested before MapLibre/Qibla Map was added.
- ⚠️ TODO (before uploading `3.1.0`): build a fresh signed `bundleRelease` `.aab` and smoke-test the R8-minified release build on device — specifically verify MapLibre native libraries/JNI, OpenFreeMap vector tiles/attribution rendering, Qibla Map/Location Picker, and saved-state restoration under R8.
- ⚠️ STILL TODO (user action): BACK UP the keystore file + passwords (password manager / safe cloud).

## 5. Console declarations 🔨 (App content + Data safety, in Play Console)
**5a. Data Safety** — MUST match `PRIVACY_POLICY.md` and `DATA_SAFETY_CHEATSHEET.md`. Key definitions: "Collected"=transmitted off device; "Shared"=to a 3rd party (transfer to a service provider/processor like Firebase does NOT count as sharing).
- **Location (Approximate + Precise):** declare both **Approximate location** and **Precise location** as optional device permissions (`ACCESS_COARSE_LOCATION` + `ACCESS_FINE_LOCATION`; **no background location**). Note that Qibla Map and near-Kaaba accuracy benefit from Precise location while prayer times work with Approximate or a manually chosen city.
- **OpenFreeMap map tiles:** when Qibla Map or Location Picker map is opened, MapLibre downloads vector map tiles and styling over HTTPS from `https://tiles.openfreemap.org` (OpenStreetMap data), transmitting device IP, `z/x/y` tile area, and non-personal `User-Agent` (`IslamNotify/<version> ...`); no account or persistent user ID is sent, and Compass-only mode does not fetch tiles. Review third-party handling before submitting.
- **City search / geocoder:** typed search text and coordinates for place labels may be sent to Android’s geocoder provider.
- **Crash logs (Crashlytics):** Collected = Yes; Shared = No (Google = service provider).
- **Diagnostics / App interactions / Device-or-other-IDs (Analytics):** Collected = Yes; Shared = No (default; IP-derived region may occur even with location permission off). Check Firebase data-sharing settings.
- **Security & backup:** encrypted in transit = Yes (HTTPS/TLS); deletion path = uninstall clears on-device data + email contact; pinned Qibla coordinates (`datastore/qibla_location.preferences_pb`) excluded from cloud backup and device transfer.
- AUTHORITATIVE SOURCE for exact Firebase data types: firebase.google.com/docs/android/play-data-disclosure
**5b. Content rating** — IARC questionnaire → "Everyone" (no violence/UGC/etc.).
**5c. Target audience** — 13+/adults, NOT children (avoids Families policy).
**5d. Ads** — No.
**5e. Foreground service and full-screen intent** — cover both prayer audio and ringing alarms as described in step 3.
**5f. App access** — all features work without login (no special access).
**5g. Exact alarms** — document the user-configured alarm feature for the restricted `USE_EXACT_ALARM` permission and check the Console for current requirements.
**5h. Not applicable:** government/financial/health/news = No.

## 6. Closed test — 12 testers / 14 continuous days 🔲 (LONG POLE — start early)
- Applies because we chose **individual** account (new, post-Nov-2023). Org accounts skip this (but need D-U-N-S).
- Requirement: ≥12 testers **actually opted in** (click opt-in link + install from Play track; adding email ≠ enough), kept opted in **14 continuous days** (rolling window; dipping below 12 breaks it). Then "Apply for production" unlocks.
- Mechanics: Console → Closed testing → upload .aab → tester list (Gmail addresses or Google Group) → share opt-in URL.
- Plan: (1) line up 12 Gmail testers now (friends/family/mosque community); (2) shake out bugs on **Internal testing** (100 testers, no 14-day rule) FIRST, then promote a stable build to Closed testing to start the clock; (3) start ASAP — do listing/Data-Safety/rating in parallel during the 14 days.
- Timeline: 14 days MIN + production review (days→weeks) = realistically 3–4+ weeks to live.

## 7. Apply for production + submit for review 🔲
