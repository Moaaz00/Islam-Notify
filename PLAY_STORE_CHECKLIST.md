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

Settings → Preferences → Privacy policy contains English and Arabic policy text that works offline. The public policy was previously hosted on Google Sites. Publish the updated `PRIVACY_POLICY_paste-ready.txt` there and verify that the URL registered in Play Console opens while signed out.

The app requests approximate location or lets the user pick a city without location permission. Android may send coordinates or typed city queries to its geocoding provider. The app saves locations, settings, alarms and athkar data locally. Android may back up eligible files. Release builds include Firebase Crashlytics and Analytics.

## 3. Alarm and playback declarations

Use [the Play Console answers and recording guide](PLAY_DECLARATIONS.md) for version 3.0.0.

Both `SoundsMediaService` (athan and prayer audio) and `AlarmRingingService` (user-configured alarms) use the media playback service type. In Play Console, review the declared uses and demonstration video against this build. For `USE_FULL_SCREEN_INTENT`, complete the declaration and explain when a user-configured alarm presents its ringing screen. See [Google Play’s declaration requirements](https://support.google.com/googleplay/android-developer/answer/13392821).

## 4. Build the signed release .aab ✅ built — smoke-test pending
- Keystore VERIFIED: `google_play_upload_keystore` (upload key, 2632 B) resolves from local.properties; all 4 RELEASE_* keys set. (Path shows `C\:/…` = escaped colon in .properties, normal.)
- `bundleRelease` SUCCESS → `app/build/outputs/bundle/release/app-release.aab` (17.3 MB). `signReleaseBundle` ran = signed; `minifyReleaseWithR8` passed; Crashlytics mapping auto-uploaded.
- versionCode=1, versionName=1.0, applicationId=com.islamnotify (PERMANENT once published; bump versionCode every future upload).
- ⚠️ TODO (important): BACK UP the keystore file + its passwords (password manager / safe cloud).
- ✅ DONE: smoke-tested the minified build on device — runs (no R8 runtime breakage).
- ⚠️ STILL TODO (user action): BACK UP the keystore file + passwords.

## 5. Console declarations 🔨 (App content + Data safety, in Play Console)
**5a. Data Safety** — MUST match PRIVACY_POLICY.md. Key definitions: "Collected"=transmitted off device; "Shared"=to a 3rd party (transfer to a service provider/processor like Firebase does NOT count as sharing).
- Location and city search: review the geocoder and Analytics data flows against the current Data safety definitions and active release tracks. Automatic location uses coarse permission only. City search sends typed text to the Android geocoder. Analytics may derive a region from IP.
- Crash logs (Crashlytics): Collected = Yes; Shared = No (Google = service provider).
- Diagnostics / device-or-other-IDs (Analytics): Collected = Yes; Shared = No (default). Check Firebase data-sharing settings.
- Security: encrypted in transit = Yes; deletion path = uninstall clears on-device + email contact.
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
