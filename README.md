# Join Alarm, TDLib version

Android app that logs in as your Telegram account with TDLib, polls exact pending
join requests for one channel/group, and rings a looping full-screen alarm at target.
No bot.

## Build, recommended way

1. Android Studio > New Project > Empty Views Activity
2. Name: JoinAlarm, Package name: com.safad.joinalarm, Language: Kotlin
3. From this zip, copy `app/src/main/java/com/safad/joinalarm/*.kt`
   into the same folder in your project, replace MainActivity.kt
4. Replace `app/src/main/AndroidManifest.xml` with the one from this zip
5. In `settings.gradle.kts`, inside dependencyResolutionManagement repositories, add:
   `maven { url = uri("https://jitpack.io") }`
6. In `app/build.gradle.kts` dependencies, add:
   `implementation("com.github.tdlibx:td:1.8.56")`
   `implementation("androidx.core:core-ktx:1.13.1")`
7. Sync, connect phone with USB debugging, Run.
   Or Build > Build App Bundle(s) / APK(s) > Build APK(s), install APK on phone.

The included Gradle files also work as a full project in Android Studio versions
compatible with AGP 8.7.3, but the template method above avoids Gradle version fights.

## Telegram API ID

1. Go to my.telegram.org, log in, API development tools
2. Create app, any name, platform Android
3. Copy api_id and api_hash into the app. Do not share them.

## First run

The app is a 4-step wizard (top tabs, Back/Continue at the bottom):

1. **Login** — Enter API ID, API hash, phone with country code, tap
   "Save & send login code". The code box appears when Telegram sends a code;
   enter it and tap Verify code. If 2FA is on, the password box appears too.
2. **Channel** — Public: enter @username. Private: tap
   "Choose from my private channels…" and pick yours from the list.
   Tap "Save channel & check pending now" and confirm the pending number
   matches Telegram. Set your target and check interval here too.
3. **Permissions** — Grant all 4: Notifications, Battery Unrestricted,
   Full Screen Notifications, Do Not Disturb Access. Each row shows
   ✓ Ready / ⚠ Needed.
4. **Monitor** — Tap "Test alarm" first (confirm it loops loud and Stop
   works), then "Start monitoring". The dashboard shows pending count,
   progress to target, and a setup checklist.

## Requirements and limits

- Your account must be admin in the channel with Invite Users / Add Subscribers
  permission. Owner account is safest.
- Monitoring notification must stay alive. Do not force stop the app.
  On Samsung, also set app battery to Unrestricted and lock it in Recents.
- If phone is off, offline, or app is force stopped, no alarm until it is back.
  On restart it checks exact pending count again, so target will still ring then.
- Alarm rings once per crossing. It resets automatically when pending drops
  below target. Reset Alarm Flag button forces it to ring again on next check.
- Polling is backup. TDLib also pushes pending count changes live when chat is loaded.
- Changing API ID/hash after login: clear app data first, then login again.

## Security warning

This app holds a full Telegram login session for your account.
Do not share the APK with your data, do not share app data, keep phone locked.

TDLib native library here comes from the community tdlibx JitPack build
`com.github.tdlibx:td:1.8.56`, not an official Telegram Maven release.
That native code handles your login session, so you are trusting that build.
Safer but much harder: build TDLib yourself from tdlib/td official source
and replace that dependency with your own AAR.
