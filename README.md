<p align="center"><img src="docs/helm.png" width="64" height="64" alt=""></p>
<h1 align="center">Helm</h1>
<p align="center"><strong>Offline reminders for Android</strong><br>0.5.2 alpha · Android 8.0+</p>

Set a daily walk reminder. Tap **Done** or **Skip** in the notification. Either way, Helm reminds you tomorrow.

[Build the app](#build-and-test) · [Move from 0.5.1](#moving-from-an-earlier-alpha) · [Guide](docs/guide.md)

<a href="docs/overview.png"><picture>
  <source media="(max-width: 540px)" srcset="docs/today.png">
  <img src="docs/overview.png" alt="Evening walk is due in Today. Open the full preview to see Tasks and four weeks of sample history in Insights.">
</picture></a>

## How reminders work

In **Tasks → Add task**, choose a category, title and time. Repeat daily, on selected weekdays or every few days. Helm follows your phone’s clock.

- **Busy?** Leave the notification alone. By default, Helm sends up to three alerts, five minutes apart. You can change the interval or choose one alert.
- **Skipping today?** Swipe away a standalone reminder to stop repeats and record a skip. Dismissing a group, an alert within a group or a meal prep alert leaves the outcome unchanged.
- **Change of plans?** Move one walk in **Today** without changing your schedule. Correct mistakes in **Insights → History**.

Helm marks a reminder unanswered 30 minutes after the last alert. Insights tracks skips and delivery failures separately.

For a quieter week, enable **Settings → Flexible mode**. You’ll get one alert per ordinary reminder. Financial reminders keep their usual alerts. Those days stay in your history but don’t affect your completion rate.

## What you can schedule

- **Meals** can have separate prep and eating times. Check ingredients and allergens before using a suggested recipe.
- **Workouts** can include exercises, repetitions and rest times. One tap records the session.
- **Sleep** pairs bedtime and wake-up reminders. Insights measures the time between confirmations, which can differ from time asleep.
- **Bills and loans** open in Helm for review. Recording a payment in Moroccan dirhams (MAD) requires Android 11 or later and a screen lock. Helm never accesses your bank or moves money.

[Task templates](docs/templates.png) · [Category reports](docs/insights.png) · [Payments and backups](docs/records.png)

## Privacy and reliability

Helm stores your data locally, needs no account and requests no internet permission. Optional sleep estimates use Google Play services and physical activity access. If you share an encrypted backup or email a recovery key, your chosen provider handles it.

For late or missing alerts, check **Settings → Reminder access**. Android battery restrictions can still delay notifications. Keep an independent alarm for critical commitments.

## Moving from an earlier alpha

**Keep 0.5.1 installed until you’ve checked your data in 0.5.2.** The new app ID, `org.helm.alpha`, lets both versions run side by side.

1. **Back up 0.5.1.** Open **Settings → Backup and restore**. Save the encrypted file outside the app and wait for verification. Store the password or recovery key separately.
2. **Install 0.5.2.** Choose **Restore from backup** during setup. Restoring replaces tasks and history in the new app. Only future reminders resume.
3. **Check your tasks, history and payments.** Re-enter your monthly plan and preferences, especially allergies, before using meal suggestions.
4. **Prevent duplicate alerts.** Check reminder access in 0.5.2, then disable alerts in 0.5.1. If you use weekly backups, stop the old schedule and choose a dedicated folder in the new app.

New backups use `.helm`. [What transfers and how to recover your data](docs/guide.md#backup-and-restore)

## Build and test

This alpha is distributed as source code. Install JDK 17, Android SDK Platform 37.1 and Build Tools 37.0.0. Set `ANDROID_HOME` or specify `sdk.dir` in `local.properties`.

Run these commands from the repository root.

```sh
./gradlew assembleDebug
./gradlew testDebugUnitTest lintDebug
```

The first command builds `app/build/outputs/apk/debug/app-debug.apk`. In-place updates require the same app ID and signing key. Debug keys usually differ between computers.

The second runs tests and Android lint. The first test run downloads the Android 15 runtime for Robolectric. Check notification delivery, vibration, battery restrictions, authentication and backup providers on a physical device.

[First setup](docs/setup.png) · [Time picker](docs/controls.png) · [App screens and settings](docs/screens.png)

## Contributing

Use sample data in issues and screenshots. Never share real backups, passwords, recovery keys, schedules or financial records.

Helm’s source code is licensed under [Apache 2.0](LICENSE). See the [licensing notes](LICENSING.md) for brand assets, fonts and third-party components.
