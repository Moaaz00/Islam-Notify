# Islam Notify 3.0.0 · Google Play declarations

Use the quoted paragraphs in the matching Play Console fields. The notes and recording instructions are for the developer.

## Check the previous release

Open App content and review both completed declarations and items requiring attention after uploading the bundle. Check the previous closed-test bundle in App bundle explorer. The local v2.2.0 tag already requested exact alarms and media playback. It lacked full-screen intent, the Android 12 scheduling permission and the separate ringing service. The tag alone cannot identify what was submitted.

Keep accurate declarations. Update a prayer-audio-only submission to include ringing alarms and supply current video evidence. Complete the full-screen declaration if missing. Use the exact alarm explanation if requested. Check production access separately on the dashboard.

## Exact alarms · USE_EXACT_ALARM

> Islam Notify is a prayer alarm clock. Users can set repeating alarms for a fixed time or relative to a daily prayer, such as 20 minutes before Fajr. The app calculates prayer times on the device and schedules the next ring with Android’s alarm clock. It also schedules Azan at prayer time and optional Iqama alerts after a configured interval. Delaying an alarm while the phone is idle could wake the user after the selected prayer time or play the Iqama alert after the congregation has started.

If asked for all uses, include this detail.

> The app also schedules timed Athkar and calendar event reminders, updates prayer notifications at time boundaries and uses midnight triggers to refresh the next day’s prayer audio, notifications and events. These refreshes also have backup jobs.

## Full-screen intent · USE_FULL_SCREEN_INTENT

Select the alarm use case.

> Users set an alarm for a clock time or relative to a prayer. When that alarm rings, Islam Notify requests a lock-screen ringing screen so the user can stop the alarm or snooze it when available without unlocking the phone. The ringing notification also provides controls. Ordinary Azan, Iqama, Athkar and calendar alerts do not request this screen.

## Foreground service · FOREGROUND_SERVICE_MEDIA_PLAYBACK

Select Media playback. Both services use this type. Include both examples even if the form has a single field.

### What plays and how the user controls it

> A saved alarm starts the selected alarm sound at the scheduled time, even with the screen off. The ringing notification lets the user stop or snooze the alarm when available. A separate service plays scheduled Azan, optional Iqama and short prayer alerts according to the user’s sound settings. Azan is enabled by default and can be muted. Iqama is off until enabled. The user can stop prayer audio from its notification. Each service ends when its ringing or playback session ends.

### Impact of interruption or delay

> A delayed wake-up alarm can cause the user to miss a prayer. Interrupting playback can silence the alarm before the user hears it or cut off the call to prayer. A late Iqama reminder can arrive after the scheduled gathering. The foreground service keeps playback audible while the phone is locked or another app is open.

### Recording for review

1. Show the app name. Create and save a fixed alarm a minute ahead. Show the time, lock the phone, capture the actual ring with sound, then use Stop. Show a prayer-relative example in the editor too.
2. Show the actual Azan settings and select a sound for an upcoming prayer. Show the scheduled time, leave the app, capture playback and stop it from the notification. Show enabling Iqama, choosing its interval and the resulting alert. Record the scheduled playback itself. A sound preview alone does not demonstrate the service.
3. Keep times and user actions visible across any cuts. Hide private notifications. Submit an accessible video link and check it while signed out. Avoid claiming that every sound requires opt-in.

## Android review notes

- Android 12 and 12L use SCHEDULE_EXACT_ALARM capped at API 32. With access disabled the fallback may be late and may lack permission to start playback in the background. Android 13+ uses USE_EXACT_ALARM. Allow notifications for the demonstration.
- Android 14+ controls full-screen access. Test locked with access allowed and denied, and unlocked. Expect notification controls when the system suppresses the screen, subject to notification settings.
- Android 15+ prohibits starting media playback services directly from boot. The boot receivers restore schedules. Alarm receivers start playback when due.
- Android 17 requires special attention to background audio. Normal alarm and prayer playback use a foreground service and USAGE_ALARM with exact alarm access. Test the separate in-call beep on a device because it uses the voice-call stream.
- Review risks remain for automatic prayer playback and exact midnight refresh jobs. Document actual behavior. Google evaluates the real implementation and the store listing.

## Suggested listing text

> Set a wake-up alarm for a fixed time or a few minutes before Fajr. Prayer alarms follow the changing daily timetable. Choose your Azan sound, enable an Iqama reminder and stop or snooze ringing alarms from the lock screen when Android allows it.

## Official references

- [Declaration history](https://support.google.com/googleplay/android-developer/answer/9214102) and [production access](https://support.google.com/googleplay/android-developer/answer/14151465)
- [Exact alarms and full-screen access](https://support.google.com/googleplay/android-developer/answer/16558241)
- [Foreground service and full-screen forms and video](https://support.google.com/googleplay/android-developer/answer/13392821)
- [Android scheduling](https://developer.android.com/develop/background-work/services/alarms) and [lock-screen behavior](https://source.android.com/docs/core/permissions/fsi-limits)
- [Service types](https://developer.android.com/develop/background-work/services/fgs/service-types) and [Android 17 audio](https://developer.android.com/about/versions/17/behavior-changes-17)
