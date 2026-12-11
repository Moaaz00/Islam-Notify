# Privacy Policy for Islam Notify

**Effective date:** 15 July 2026
**Last updated:** 11 December 2026

This Privacy Policy explains how the **Islam Notify** mobile application handles information when you use it. Islam Notify is a free Android application that provides Islamic prayer time notifications, the athan (call to prayer) sound, prayer alarms, events, a Hijri calendar, and athkar lists.

We have designed Islam Notify to keep your personal information on your device wherever possible. We do **not** operate any server that stores your data, we do **not** require an account, and we do **not** sell your information or use it for advertising.

If you have any questions about this policy, contact us at **noor.3la.noorcontact@gmail.com**.

---

## Summary (the short version)

- **Location:** Used to calculate your prayer times and show your city name. Prayer times are calculated **on your device**. Android’s geocoding service may receive coordinates or city search text to look up places. Android may back up eligible app data as described in Section 5.
- **Crash & diagnostic data:** We use Google Firebase (Crashlytics and Analytics) to receive pseudonymous crash reports and basic diagnostics so we can fix bugs and keep the App stable.
- **No accounts, no ads, no sale of data, no user tracking profiles.**

The sections below explain this in full.

---

## 1. Who we are

Islam Notify is published by an independent developer. For any privacy question, data request, or complaint, you can reach us at:

- **Email:** noor.3la.noorcontact@gmail.com

For the purposes of the EU/UK General Data Protection Regulation (GDPR), the developer is the "data controller" for the limited data described in this policy.

---

## 2. Information we collect and how we use it

### 2.1 Location information

With your permission, the App uses your approximate location (`ACCESS_COARSE_LOCATION`) to calculate prayer times and identify your city. You can instead choose a city without granting device location access. Prayer times are calculated on your device in either mode.

The App saves the selected or detected place, its coordinates, and recent places in app storage so you can reuse them offline. When looking up a city name, Android’s geocoding service may send coordinates to the device’s geocoding provider. When searching by name, it may send the text you type to that provider. The provider varies by device and may be Google. The App does not operate its own location server.

You can change or revoke location access in Android **Settings → Apps → Islam Notify → Permissions**.

### 2.2 Crash and diagnostic data (Google Firebase)

The App uses **Google Firebase Crashlytics** and **Google Firebase Analytics** to help us detect and fix crashes and to understand the App's overall stability.

**What may be collected by these Google services:**
- crash reports and stack traces,
- the state of the App at the time of a crash,
- device information such as device model, operating-system version, and language,
- a randomly generated installation identifier used by Crashlytics/Analytics,
- basic usage and diagnostic events, and
- an approximate, coarse region derived from your **IP address** (this is a standard function of analytics services and is unrelated to the device location described in Section 2.1).

**Why:** solely to diagnose crashes, improve reliability, and understand aggregate app health. We do **not** use this data to identify you personally or to build an advertising profile.

**Processor:** This data is collected and processed by **Google** as our service provider, in accordance with [Google's Privacy Policy](https://policies.google.com/privacy) and the [Firebase Privacy and Security documentation](https://firebase.google.com/support/privacy). Crash reporting is enabled in the published version of the App.

### 2.3 Alarms, athkar and sounds

Settings, alarms, athkar lists and reading progress are stored in app files and databases. If you choose an audio file for an alert, the App copies that file into its sound library. You can remove imported sounds in the sound picker. Android backup may include eligible app data as described in Section 5.

### 2.4 Information we do NOT collect

For clarity, Islam Notify does **not**:
- require you to create an account or provide your name, email, or phone number;
- access your contacts, photos, device calendar, camera, or microphone;
- contain third-party advertising or advertising identifiers;
- contain in-app purchases;
- sell or rent your personal information to anyone;
- track you across other apps or websites.

---

## 3. How your information is shared

We do not share your personal information with third parties, **except**:

- **Google Firebase (Crashlytics & Analytics)** — receives the crash and diagnostic data described in Section 2.2, acting as our service provider.
- **Android geocoding provider** — may receive coordinates or city search text for place lookups as described in Section 2.1.
- **Android backup** — may copy eligible app data to your Google Account backup or transfer it to another device, depending on your system settings.
- **Legal requirements** — we may disclose information if required to do so by law, regulation, or valid legal process. (In practice we hold almost no data that could be disclosed, as most data never leaves your device.)

We do **not** sell your personal information, and we do **not** share it for advertising or marketing.

---

## 4. Device permissions we use

The App uses the following permissions for these features.

| Permission | Why the App uses it |
|---|---|
| `ACCESS_COARSE_LOCATION` | Use your approximate position to calculate prayer times and show your city name. |
| `POST_NOTIFICATIONS` | Show prayer-time, alarm, event and athkar notifications. |
| `USE_EXACT_ALARM` / `SCHEDULE_EXACT_ALARM` | Schedule time-sensitive prayer alerts, alarms and reminders. |
| `USE_FULL_SCREEN_INTENT` | Show an alarm’s ringing screen when the phone is locked. |
| `RECEIVE_BOOT_COMPLETED` | Restore scheduled alerts after a restart. |
| `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | Play the athan and alarms while the app is in the background. |
| `WAKE_LOCK` | Allow the device to process and play a prayer alert even when idle. |
| `VIBRATE` | Provide vibration for prayer alerts. |
| `INTERNET` | Send crash/diagnostic data to Firebase and support city search and location lookup. |

---

## 5. Data retention

- **Local data and backups.** Clearing app storage or uninstalling removes the local copy of your data. When Android backup or device transfer is enabled, the operating system may include eligible app files and databases in your Google Account backup or restore them on another device. Backups have their own retention period. You can manage them in device settings.
- **Firebase.** Crashlytics keeps crash stack traces and associated identifiers for 90 days before beginning deletion. Analytics retention depends on the project settings. Clearing app storage does not delete records already sent to these services. See Google’s documentation in Section 10.

---

## 6. Data security

Data transmitted to Google Firebase is encrypted in transit using industry-standard encryption (HTTPS/TLS). Data stored on your device is protected by Android's application sandbox. No method of transmission or storage is 100% secure, but because the App keeps most data on your device and collects no accounts or contact details, the amount of personal data at risk is minimal.

---

## 7. Children's privacy

Islam Notify is intended for a general audience and is **not directed at children under the age of 13** (or the equivalent minimum age in your jurisdiction). We do not knowingly collect personal information from children. If you believe a child has provided us with personal information, please contact us and we will take appropriate steps.

---

## 8. Your privacy rights

Because the App keeps most data on your device and does not require an account, you can exercise the most important controls directly:

- **Access/revoke location:** Android **Settings → Apps → Islam Notify → Permissions**.
- **Delete on-device data:** clear the App's data or uninstall the App.

Depending on where you live, you **might** also have additional rights over the limited diagnostic data processed by Google on our behalf:

**EEA / UK (GDPR):** You have the right to access, correct, delete, restrict, or object to the processing of your personal data, and to data portability. Our legal bases for processing are your **consent** (for location access, which you grant through the Android permission prompt) and our **legitimate interests** (for crash diagnostics used to keep the App stable and secure). You may withdraw consent at any time by revoking the permission. You also have the right to lodge a complaint with your local data protection authority.

**California (CCPA/CPRA):** We do **not** sell or "share" (as defined under California law) your personal information, and we do not use it for cross-context behavioral advertising. California residents may request access to or deletion of personal information we hold.

To make any request, email us at **noor.3la.noorcontact@gmail.com**. We may need to verify your request. Note that much of the diagnostic data is pseudonymous (tied only to a random installation identifier), which can limit our ability to locate data associated with a specific person.

---

## 9. International data transfers

The App is available internationally. When crash/diagnostic data is processed by Google Firebase, it may be transferred to and processed on servers located in the United States or other countries where Google or its sub-processors operate. Google implements safeguards for such transfers as described in its privacy documentation (Section 10).

---

## 10. Third-party services

Further information about these services is available from Google.

- **Google Firebase (Crashlytics & Analytics)** —
  [Google Privacy Policy](https://policies.google.com/privacy) ·
  [Firebase Privacy & Security](https://firebase.google.com/support/privacy)
- [Android backup](https://support.google.com/android/answer/2819582)

---

## 11. Changes to this policy

We may update this Privacy Policy from time to time. When we do, we will revise the "Last updated" date at the top of this page and, where appropriate, provide notice within the App. Your continued use of the App after changes take effect constitutes acceptance of the updated policy.

---

## 12. Contact us

If you have any questions, concerns, or requests regarding this Privacy Policy or your data, please contact:

Email: **noor.3la.noorcontact@gmail.com**
