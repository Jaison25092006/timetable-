# ClassBell

Offline Android app that fires a heads-up notification before every class period, from
timetables you edit in the app. No server, no accounts, no internet permission, zero
running cost.

- Kotlin + Jetpack Compose (Material 3, Material You), Room, Glance widget
- `AlarmManager.setExactAndAllowWhileIdle` so alarms survive Doze / app standby
- Rolling **7-day** window of exact alarms, rebuilt on launch, on boot, when an alarm
  fires, and by a **00:05 daily refresh**
- **Block start only**: a lab spanning H4+H5 produces exactly one alert, before H4
- Multiple timetables, each with its own period times, lead time and alarm switch

---

## Build & run

Configured for the toolchain on this machine: AGP 9.3.0 / Kotlin 2.2.10 / Gradle 9.5.0 /
KSP 2.2.10-2.0.2, compileSdk 37, minSdk 26.

```powershell
.\gradlew.bat assembleDebug      # app\build\outputs\apk\debug\app-debug.apk
.\gradlew.bat testDebugUnitTest  # 36 unit tests
.\gradlew.bat installDebug
```

Or open the folder in Android Studio and press Run.

### Note on `gradle.properties`

AGP 9 ships its own built-in Kotlin support and a new DSL, both of which conflict with the
Kotlin 2.2.x Android plugin. Two compatibility flags are set:

```properties
android.builtInKotlin=false
android.newDsl=false
```

They are deprecated and go away in AGP 10; at that point drop the
`org.jetbrains.kotlin.android` plugin and use AGP's built-in Kotlin instead.

---

## Permissions

| Permission | Why |
| --- | --- |
| `POST_NOTIFICATIONS` | Show the alert at all (Android 13+) |
| `SCHEDULE_EXACT_ALARM` | User-grantable exact alarms (Android 12+) |
| `USE_EXACT_ALARM` | Auto-granted exact alarms (Android 13+). **Play-restricted** — see below |
| `RECEIVE_BOOT_COMPLETED` | Re-arm alarms after a reboot or app update |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Ask for Doze exemption |
| `VIBRATE` | Vibration profiles |

**No new permissions were needed for the widget** — Glance app widgets and the inexact
refresh alarm both work with what was already declared. There is deliberately no
`INTERNET` permission.

**Xiaomi / Realme / Oppo / Vivo owners:** also turn on **Autostart** in the phone's own app
settings and set battery usage to *No restrictions*. These ROMs kill background apps
regardless of the standard Android battery setting. The app shows this note on screen.

---

## The five features

### 1. Home-screen widget — "Now / Next class"

Built with **Jetpack Glance**. Shows the class happening now, or the next one up: course,
hour, room, batch and a countdown ("in 12 min" / "now"), with the subject's accent colour
as a left strip. Free day or day over → "No more classes today", plus the next class later
in the week. Tapping opens the app.

The widget reads the same [`ActiveSchedule`](app/src/main/java/com/classbell/data/ActiveSchedule.kt)
the notifications use, so it can never disagree with them — including about mutes.

Refresh, deliberately minute-level rather than exact:
- an **inexact** repeating alarm every 5 minutes ([`WidgetRefresh`](app/src/main/java/com/classbell/widget/WidgetRefresh.kt)),
  armed only while a widget is actually placed;
- an **immediate** redraw on every reschedule, mute toggle and lead-time change;
- `updatePeriodMillis` of 30 min as a backstop.

Exact alarms stay reserved for the actual class notifications.

### 2. Mute today / cancel one class

Two levels, neither of which deletes anything:

- **Mute today** — a prominent toggle on Home, plus a hard-to-miss banner with one-tap
  un-mute. Silences every alarm for that date.
- **Cancel this class today** — the bell icon on any class in the Today list. Silences one
  block on one date; the class shows struck through with a "Cancelled today" chip.

Stored in Room (`muted_days`, `muted_classes`), keyed by epoch day. The scheduler skips
them, and **every toggle triggers a cancel + reschedule**, so today's remaining alarms
actually stop (or come back) immediately. Past mutes are pruned on app start.

Settings lists the muted dates with an un-mute button for each.

### 3. Custom lead time

The fixed `NOTIFY_LEAD_MINUTES = 2` is gone. There is now a **global default** (Settings →
Alerts, quick picks of 2/5/10/15 plus a custom 0–120) and an optional **per-timetable
override** (editor → Lead time → Change), which shows whether it is following the global
default. Notification time = period start − that timetable's effective lead. Any change
reschedules.

### 4. Free-period indicator

A free period is any hour with no class **between the first and last class of the day** —
mornings and evenings are not "free periods", they are just not school. A muted or
cancelled class turns its hour into free time, which is the point of cancelling one.

- Home shows "You're free until {next class} at HH:mm" with a live countdown when you are
  in a gap, or "Next free period at HH:mm" when one is coming.
- The Today timeline renders gaps as distinct quieter cards with a coffee icon, inline
  between the class cards.

See [`freeGaps()`](app/src/main/java/com/classbell/ui/ScheduleMath.kt).

### 5. Per-type / per-subject sound & vibration

Lectures and labs can sound different, and any individual subject can override both.
Labs are detected by "Lab" in the course name, or set explicitly per class in the editor
(Auto / Lecture / Lab).

**The Android channel constraint is handled head-on.** A channel's sound, vibration and
importance are frozen when the channel is created and later edits are silently ignored. So:

- each profile gets its **own channel**, and the channel id embeds a fingerprint of the
  profile — `cb_class_lecture_40b008`;
- changing a sound produces a **new** channel rather than a stale one that keeps the old
  sound;
- `syncChannels()` then **deletes** the orphaned channels so the system settings list does
  not grow forever;
- channels are created on app start, on profile edits, and defensively in the alarm
  receiver (in case the process was cold-started by the alarm).

Each alarm carries its target channel id in its intent extras, so the receiver posts on the
right one. Settings → Sound & vibration configures each profile with a **Test** button that
fires a sample on that exact channel.

---

## Editing timetables

Everything is in the app now. [`SeedTimetable.kt`](app/src/main/java/com/classbell/data/SeedTimetable.kt)
only exists to seed the original hardcoded timetable into Room on first launch, guarded by a
SharedPreferences flag.

For a multi-hour lab, put the **same course string** in each consecutive hour — that is how
blocks are detected (`collapseToBlocks()`, case- and whitespace-insensitive). The editor's
"copy to next hour" does it in one tap and refuses to overwrite an occupied hour.

---

## How scheduling works

| Trigger | Component | Effect |
| --- | --- | --- |
| App launch | `ClassBellApp` / `MainActivity` | cancel all → schedule next 7 days |
| Device boot, app update, clock/timezone change | `BootReceiver` | same |
| 00:05 every night | `DailyRefreshReceiver` | same (and re-arms tomorrow's 00:05) |
| Lead minutes before a class | `ClassAlarmReceiver` | post notification, then top the window up |
| Mute toggle, lead-time change, slot edit, alarm switch | UI | same |

Every class gets a request code of `timetableId * 128 + dayIndex * 16 + hour`, unique per
(timetable, day-of-week, hour) — the day-of-week component is unambiguous because the
horizon is exactly 7 days. Armed codes are persisted to SharedPreferences so `cancelAll()`
cancels precisely what exists.

Room reads never happen on the main thread: `rescheduleInBackground` funnels everything
through one worker thread, which also serialises concurrent requests.

---

## Database

Version **2**. [`MIGRATION_1_2`](app/src/main/java/com/classbell/data/db/Migrations.kt) adds:

- `timetables.leadMinutes` (nullable — NULL follows the global default)
- `class_slots.type` (`AUTO` / `LECTURE` / `LAB`, defaults to `AUTO`)
- `muted_days`, `muted_classes`

Existing rows keep working unchanged: NULL lead follows the global default, which starts at
the old hardcoded 2 minutes, and `AUTO` reproduces the previous lab-detection behaviour.
Verified by installing v2 over a live v1 database on the emulator.

---

## File tree

```
timetable/
├─ build.gradle.kts · settings.gradle.kts · gradle.properties · local.properties
├─ gradlew · gradlew.bat · gradle/wrapper/
└─ app/
   ├─ build.gradle.kts · proguard-rules.pro
   └─ src/
      ├─ main/
      │  ├─ AndroidManifest.xml
      │  ├─ java/com/classbell/
      │  │  ├─ ClassBellApp.kt · MainActivity.kt
      │  │  ├─ data/
      │  │  │  ├─ ActiveSchedule.kt · TimetableRepository.kt · SeedTimetable.kt
      │  │  │  ├─ db/{AppDatabase, Entities, TimetableDao, MuteDao, Migrations}.kt
      │  │  │  ├─ model/Models.kt
      │  │  │  └─ settings/AppSettings.kt
      │  │  ├─ alarm/{AlarmScheduler, ClassAlarmReceiver, BootReceiver, DailyRefreshReceiver}.kt
      │  │  ├─ notify/Notifications.kt
      │  │  ├─ share/TimetableShare.kt
      │  │  ├─ widget/{NowNextWidget, NowNextWidgetReceiver, WidgetRefresh, WidgetActions}.kt
      │  │  ├─ util/PermissionUtils.kt
      │  │  └─ ui/
      │  │     ├─ ScheduleMath.kt · Ticker.kt
      │  │     ├─ components/Common.kt
      │  │     ├─ nav/ClassBellNav.kt
      │  │     ├─ home/HomeScreen.kt
      │  │     ├─ list/TimetableListScreen.kt
      │  │     ├─ editor/{EditorScreen, PeriodTimesScreen}.kt
      │  │     ├─ week/WeekScreen.kt
      │  │     ├─ settings/{SettingsScreen, AlertProfilesScreen}.kt
      │  │     └─ theme/{Theme, Color, Type, SubjectColors}.kt
      │  └─ res/
      │     ├─ drawable/ · mipmap-anydpi-v26/ · values/ · values-night/
      │     └─ xml/{file_paths, backup_rules, data_extraction_rules, now_next_widget_info}.xml
      └─ test/java/com/classbell/{TimetableTest, MuteAndGapTest}.kt
```

## Publishing caveat

`USE_EXACT_ALARM` is declared for convenience (auto-granted on Android 13+), but Google Play
restricts it to alarm/clock/calendar apps. Fine for a sideloaded personal build — remove that
one line from the manifest if you ever upload to Play, and rely on the `SCHEDULE_EXACT_ALARM`
grant flow the app already implements.
