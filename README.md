<p align="center"><img src="docs/helm.png" width="80" height="80" alt=""></p>
<h1 align="center">Helm</h1>
<p align="center">Offline reminders for Android · 0.5.2 alpha · Apache 2.0</p>

Set a schedule once. When a reminder appears, tap **Done** or **Skip** without opening Helm. See what’s due next in Today, or look back at the week in Insights.

[Using Helm](docs/guide.md) · [Moving from an earlier alpha](#moving-from-an-earlier-alpha) · [Build and test](#build-and-test) · [Licensing](LICENSING.md)

![Helm showing an evening walk due now, tasks grouped by category and a four-week summary. All figures are examples.](docs/overview.png)

## What Helm does

- **Reminders** can repeat daily, on selected days or every few days. Choose how many alerts to send and how far apart. The default is three alerts in total, five minutes apart.
- **Today** lets you move one reminder without changing the recurring task. Flexible mode reduces repeat alerts and leaves those days out of completion rates.
- **Personal tasks** can include a meal prep alert, a workout suggestion, or paired bedtime and wake-up reminders. The time between two confirmations may differ from actual sleep.
- **Finance** records payments and monthly check-ins in Moroccan dirhams. Helm never transfers money or connects to a bank. Financial features require Android 11 or later and a screen lock for confirmation.
- **Insights** separates skipped reminders, unanswered alerts and delivery failures. Review individual entries and correct the time or outcome.

[Setup](docs/setup.png) · [Task templates](docs/templates.png) · [Time picker](docs/controls.png) · [Insights](docs/insights.png) · [Payments and backups](docs/records.png) · [Settings](docs/screens.png)

## Privacy and reliability

Helm requests no internet permission. Reminders, task history and meal suggestions work locally without an account. Optional sleep estimates rely on Google Play services and physical activity access. If you choose an online storage provider or email app, that provider handles your export.

Android permissions, battery restrictions and device settings can delay alerts. Keep an independent alarm for critical commitments. Check ingredient labels and allergies before preparing suggested meals.

## Moving from an earlier alpha

**Keep your current app installed until you have verified the transfer.** Version 0.5.2 has a new Android application ID, `org.helm.alpha`. It installs alongside 0.5.1. Both apps can send reminders.

1. In the old app, open **Settings → Backup and restore**. Save a verified backup outside the app and keep its password or recovery key separately.
2. Install the new app and choose **Restore from backup** during setup. Select the original file. Keep its original filename. Restoring replaces tasks and history in the destination app.
3. Check your tasks, history and any financial records. Only future reminders resume. Re-enter your settings, monthly plan and meal preferences, including allergies, before using suggestions.
4. Review Android notification and alarm access. Turn off alerts in the old app to avoid duplicates. If you used weekly backups, stop the old schedule and choose a dedicated folder in the new app.

New exports use `.helm`. Keep your original backup until the new installation has been checked. See [backup and recovery](docs/guide.md#backup-and-restore) for what is included.

## Build and test

Use JDK 17, Android SDK Platform 37.1 and Build Tools 37.0.0. Set `ANDROID_HOME` or put `sdk.dir` in `local.properties`. Android 8.0 or later is required to run the app.

```sh
./gradlew assembleDebug testDebugUnitTest lintDebug
```

The first build downloads dependencies and the Android 15 runtime used by Robolectric. Find the debug APK in `app/build/outputs/apk/debug/`. Local debug keys differ between machines. In-place updates need the same application ID and signing key.

Automated tests cover scheduling, corrections, Room migrations, encrypted backup imports, financial calculations and simulated screens. Screenshots use sample data. Check notification delivery, vibration, Android power management, biometric prompts and storage providers on a physical phone before relying on them.

## Contributing

Please use synthetic examples in issues and screenshots. Never attach a real backup, password, recovery key, personal schedule or financial record.

The original application source uses the [Apache License 2.0](LICENSE). See [licensing notes](LICENSING.md) for the font and third-party components.
