# Data Safety Form — Fill-in Cheat-Sheet (Islam Notify)

Where: **Play Console → your app → Policy / App content → Data safety → Manage / Start.**
Rule: every answer here MUST match `PRIVACY_POLICY.md`. Under-declaring is what gets apps flagged (Google scans your SDKs), so when unsure, declare it.

Key definitions:
- **Collected** = the app (or an SDK it bundles) transmits the data OFF the device.
- **Shared** = transferred to a *third party*. Transfer to a **service provider/processor (Firebase = one)** does **NOT** count as shared. Review actual recipients (including OpenFreeMap and Android’s geocoder provider) and Firebase sharing settings before submitting.
- **Ephemeral** concerns processing off device. A local cache alone does not establish how long a provider retains its copy.

---

## Screen 1 — Overview
Click **Next / Get started.**

## Screen 2 — Data collection and security (preliminary questions)

1. **"Does your app collect or share any of the required user data types?"** → **Yes**
2. **"Is all of the user data collected by your app encrypted in transit?"** → **Yes**
   (Firebase and OpenFreeMap vector map tile/style requests use HTTPS/TLS; matches policy §6.)
3. **"Do you provide a way for users to request that their data is deleted?"** → **Yes**
   - Method: users can email the support address (noor.3la.noorcontact@gmail.com); uninstalling the app clears all on-device data (including pinned Qibla coordinates, which are excluded from cloud backup and device transfer).
   - ⚠️ Judgment call: the separate **account-deletion** requirement only applies to apps that let users *create accounts* — Islam Notify has none, so that doesn't apply. If the form insists on a deletion URL, use the privacy-policy URL.

## Screen 3 — Select data types collected

Review these data types against all active Play tracks (currently `3.1.0` / `versionCode = 30100`) and the Firebase project settings:

- **Location** →
  - ☑ **Approximate location** — optional `ACCESS_COARSE_LOCATION` permission (Android 12+ lets users choose Approximate instead of Precise), Firebase Analytics IP-derived city/region, Android geocoder reverse lookups, and approximate map tile area (`z/x/y`) / IP sent to **OpenFreeMap** (`https://tiles.openfreemap.org`) when opening the Qibla Map or Location Picker map.
  - ☑ **Precise location** — optional `ACCESS_FINE_LOCATION` permission (used by Qibla Map and near-Kaaba accuracy; prayer times work with Approximate or manual city). Opening the Qibla Map or Location Picker map at high zoom also fetches vector map tiles (`z/x/y` coordinates) plus device IP and a non-personal `User-Agent` (`IslamNotify/<version> ...`) from **OpenFreeMap** (OpenStreetMap data); Android’s geocoder may also receive coordinates to resolve place labels. No background location permission is requested, and Compass-only mode does not fetch map tiles.
- **In-app search history** → city search sends typed text to the Android geocoder. Review the applicable provider handling, including ephemeral processing.
- **App activity** → ☑ App interactions  *(Firebase Analytics logs screen/events)*
- **App info and performance** → ☑ Crash logs · ☑ Diagnostics  *(Firebase Crashlytics & Analytics)*
- **Device or other IDs** → ☑ Device or other IDs  *(Firebase installation identifiers; OpenFreeMap receives no account or persistent user ID)*

Leave UNCHECKED: Personal info (name/email/etc.), Financial info, Health & fitness, Messages, Photos/videos, Audio files, Files & docs, Calendar, Contacts, Web browsing history, Installed apps.

## Screen 4 — Answer per data type

For each checked type, the Console asks: Collected/Shared · Ephemeral? · Required or user-choice · Purpose.

| Data type | Collected | Shared | Ephemeral | Required / Optional | Purpose |
|---|---|---|---|---|---|
| Approximate location | Yes (geocoder, OpenFreeMap map tiles when map is opened, Firebase Analytics IP region) | Verify recipients (Firebase = No; review geocoder & OpenFreeMap) | No / verify provider retention | Device permission is optional; Analytics is enabled in release; Compass-only mode skips map tiles | App functionality / Analytics |
| Precise location | Yes (optional `ACCESS_FINE_LOCATION`; high-zoom OpenFreeMap tile coordinates & geocoder coordinates when used) | Verify recipients (review geocoder & OpenFreeMap) | Verify provider retention | Optional (users can pick a city, use Approximate on Android 12+, or use Compass-only mode) | App functionality |
| In-app search history | Review Android geocoder handling | Verify provider | Verify provider retention | Optional (only when user searches for a city/place) | App functionality |
| App interactions | Yes | No | No | Required (no in-app opt-out) | Analytics |
| Crash logs | Yes | No | No | Required | App functionality |
| Diagnostics | Yes | No | No | Required | App functionality / Analytics |
| Device or other IDs | Yes | No | No | Required | Analytics |

Notes:
- Users may select a city or pin a location manually without granting device location access, and **no background location permission** is ever requested.
- Opening the **Qibla Map** or **Location Picker** map downloads vector map tiles and styling over HTTPS from **OpenFreeMap** (`https://tiles.openfreemap.org`, OpenStreetMap data), transmitting the device IP address, requested `z/x/y` tile area, and a non-personal app `User-Agent` (`IslamNotify/<version> ...`). No account or persistent user ID is sent, and Compass-only mode does not fetch map tiles.
- Pinned Qibla coordinates (`datastore/qibla_location.preferences_pb`) are excluded from Android Auto Backup and device-to-device transfer.
- Confirm transfers to service providers, Analytics sharing settings, OpenFreeMap tile server handling, and any processing of city searches before finalizing the answers.

## Screen 5 — Review
Check the generated preview matches the table above, then **Save** and (later) submit with the release.

---

## Authoritative source for the Firebase rows
Google publishes exactly what Crashlytics + Analytics collect and how to declare them:
**https://firebase.google.com/docs/android/play-data-disclosure**
Use it to confirm the App-interactions / Diagnostics / Device-IDs rows if you want line-by-line certainty.

## Consistency check (do this before submitting)
The trio must agree:
1. This form ↔ 2. `PRIVACY_POLICY.md` (and `strings_privacy.xml` EN/AR) ↔ 3. what the app does.
- Fine + coarse location permissions (no background), OpenFreeMap map tiles, Android geocoder, and Analytics approximate region (policy §§2.1–2.3).
- Pinned Qibla coordinates excluded from cloud backup & device transfer (policy §§3 & 5; `backup_rules.xml`, `data_extraction_rules.xml`).
- Crash/diagnostics via Firebase: collected, not shared (service provider) ✔ (policy §2.3 / §3)
- No accounts, no ads, no data sale ✔ (intro & policy §2.4)
