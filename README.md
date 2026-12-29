# Join Alarm, TDLib version

Android app that logs in as your Telegram account with TDLib, polls exact pending
join requests for one or more channels/groups, and rings a looping full-screen alarm
when any channel reaches its own target. No bot.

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

The app shows one screen at a time, gated by state:

1. **Login** (only screen until login succeeds) — Enter API ID, API hash,
   phone with country code, tap "Send login code". The code box appears
   when Telegram sends a code; enter it and tap Verify code. If 2FA is
   on, the password box appears too.
2. **Add a channel** (only screen after login, until a channel is added) —
   Public: enter @username. Private: tap "Choose from my chats…" and pick
   yours. Set target + check interval, tap "Add channel & continue".
   The monitor screen appears once the channel is saved; it resolves in the
   background and shows "Not resolved" on its card until Telegram confirms it.
3. **Monitor** — Pending count, progress to target, Start/Stop monitoring.
   The hero shows the selected channel; below it, **Monitored channels** lists
   every channel with its own count/target/progress/last-checked and
   Alarm-hit/Watching status — tap a card (or **View**) to show it in the hero.
   **Add another channel** on the same screen adds more channels, each ringing
   independently at its own target; **Remove** on a card deletes one (removing
   the last one returns to the add-channel screen). The selected channel,
   its target and the (global) check interval are read-only; tap **Edit**,
   confirm the dialog, then **Save changes…** shows a summary of the exact
   changes and asks again before applying. Small links at the bottom open
   Permissions, Activity log, Test alarm (for the selected channel) and Log out.
   A permissions warning row only appears when a permission is missing.

## Requirements and limits

- Your account must be admin in the channel with Invite Users / Add Subscribers
  permission. Owner account is safest.
- Monitoring resumes on its own after phone restart (once you've unlocked
  the phone once), app update, and ordinary process/OEM kills: leaving
  monitoring ON is remembered, a boot receiver restarts the service, and a
  5-minute watchdog restarts it (or checks directly) if it died. Still set
  app battery to Unrestricted on Samsung (and allow autostart where your
  OEM asks) — aggressive OEM killers can delay the watchdog.
- Nothing can run while the phone is off, the app is force stopped, or
  there is no network — no alarm until it is back. Force stop also blocks
  auto-restart until you open the app once (monitoring then resumes
  automatically). On any return it checks the exact pending count again,
  so a target crossed while away will still ring then (unless that channel
  had already alarmed and stayed above target).
- Alarm rings once per crossing, per channel. It resets automatically when that
  channel's pending drops below its target. Changing a channel's target also
  resets its alarm flag, so it can ring again on the next check.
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
