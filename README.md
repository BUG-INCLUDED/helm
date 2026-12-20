<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/brand/helm-white.svg">
    <img src="docs/brand/helm-black.svg" width="300" alt="Helm">
  </picture>
</p>

# Helm for Android

[![Version 0.5.2-alpha](docs/brand/version.svg)](https://github.com/BUG-INCLUDED/helm/tree/v0.5.2-alpha)
[![Apache License 2.0](docs/brand/licence.svg)](LICENSE)

Set a daily reminder for an evening walk, then tap **Done** or **Skip** in the notification. Either way, Helm reminds you tomorrow. It works offline without an account.

> **Early alpha.** Back up your data before updating. [Moving from 0.5.1](#moving-from-an-earlier-alpha) requires a separate install.

**[Source ZIP](https://github.com/BUG-INCLUDED/helm/archive/refs/tags/v0.5.2-alpha.zip)** · [Build the APK](#build-and-test) · [User guide](docs/guide.md)

<p align="center"><a href="docs/themes.png"><picture>
  <source media="(max-width: 600px)" srcset="docs/themes-mobile.png">
  <img src="docs/themes.png" width="900" alt="The same evening walk reminder in Carbon, Pitch Black (OLED), Graphite and Light.">
</picture></a></p>

## What it does

- **Reminders** repeat daily, on selected weekdays or every few days. By default, Helm sends up to three alerts, five minutes apart. Choose one alert or adjust the interval for each task.
- **Today** shows what’s due and what’s next. Move one reminder without changing the schedule. Flexible mode limits ordinary reminders to one alert and excludes those days from completion rates. Financial alerts keep their usual schedule.
- **Meals, workouts and sleep** have dedicated templates. Set a prep alert before dinner, follow a workout or pair bedtime and wake-up reminders. Check ingredients and allergens before cooking a suggested recipe.
- **Bills and loans** open in Helm for review. Recording payments in Moroccan dirhams (MAD) requires Android 11 or later and a screen lock. Helm never accesses your bank or moves money.
- **Insights** shows completion rates by routine and category. Review missed reminders, correct a skip or compare this month’s balance with what you still owe.
- **Backups** save tasks, history and payments in an encrypted `.helm` file. Choose a folder for weekly copies or export one whenever you like.

## Screenshots

**Today, Tasks and Insights**

<p align="center"><a href="docs/overview.png"><picture>
  <source media="(max-width: 600px)" srcset="docs/today.png">
  <img src="docs/overview.png" alt="An evening walk is due. Open the full view for scheduled tasks and four weeks of sample history.">
</picture></a></p>

**Setting up sleep, meals and workouts**

<p align="center"><a href="docs/tasks.png"><picture>
  <source media="(max-width: 600px)" srcset="docs/meal.png">
  <img src="docs/tasks.png" alt="Lunch at 12:30 with a separate prep reminder. Open the full view for bedtime and workout options.">
</picture></a></p>

**Sleep, fitness and finance reports**

<p align="center"><a href="docs/reports.png"><picture>
  <source media="(max-width: 600px)" srcset="docs/sleep.png">
  <img src="docs/reports.png" alt="Time between bedtime and wake-up confirmations. Open the full view for workout history and a monthly balance.">
</picture></a></p>

All screenshots use sample data. [First setup](docs/setup.png) · [Time picker](docs/controls.png) · [All templates](docs/templates.png) · [Category reports](docs/insights.png) · [Payments and backups](docs/records.png) · [Settings](docs/screens.png)

## Install

Helm requires Android 8.0 or later. The ZIP contains source code. [Build the debug APK](#build-and-test), transfer it to your phone and open it to install. Check **Settings → Reminder access** for notification and alarm permissions. Android battery restrictions can delay alerts.

In **Tasks → Add task**, choose a category, title and time. Helm follows your phone’s clock. Under **Settings → Appearance**, choose a theme or follow the system.

## How reminders work

Swiping away a standalone reminder counts as **Skip** and stops repeats. Dismissing a group, an alert within a group or a meal prep alert leaves the outcome unchanged. If you never respond, Helm marks the reminder unanswered 30 minutes after the final alert. Correct mistakes in **Insights → History**.

## Privacy and reliability

Helm requests no internet permission. Your tasks and history stay on your phone unless you export a backup. If you choose a cloud folder or email a recovery key, that provider handles the data you share.

Bedtime and wake-up confirmations measure the interval between taps, which may differ from time asleep. Optional sleep estimates use Google Play services and physical activity access. Keep an independent alarm for critical commitments.

## Moving from an earlier alpha

**Keep 0.5.1 installed until you’ve checked your data in 0.5.2.** The new app ID, `org.helm.alpha`, lets both versions run side by side.

1. **Back up 0.5.1.** Open **Settings → Backup and restore**. Save the encrypted file outside the app and wait for verification. Store the password or recovery key separately.
2. **Install 0.5.2.** Choose **Restore from backup** during setup. Restoring replaces tasks and history in the new app. Only future reminders resume.
3. **Check your tasks, history and payments.** Re-enter your monthly plan and preferences, especially allergies, before using meal suggestions.
4. **Prevent duplicate alerts.** Check reminder access in 0.5.2, then disable alerts in 0.5.1. If you use weekly backups, stop the old schedule and choose a dedicated folder in the new app.

New backups use `.helm`. [What transfers and how to recover your data](docs/guide.md#backup-and-restore)

## Build and test

Install JDK 17, Android SDK Platform 37.1 and Build Tools 37.0.0. Set `ANDROID_HOME` or specify `sdk.dir` in `local.properties`.

Extract the source ZIP or clone the repository. Run these commands from the folder containing `gradlew`.

```sh
./gradlew assembleDebug
./gradlew testDebugUnitTest lintDebug
```

The first command builds `app/build/outputs/apk/debug/app-debug.apk`. In-place updates require the same app ID and signing key. Debug keys usually differ between computers.

The second runs tests and Android lint. The first test run downloads the Android 15 runtime for Robolectric. Check notification delivery, vibration, battery restrictions, authentication and backup providers on a physical device.

## Project layout

| Path | Purpose |
| --- | --- |
| [app/src/main/java/org/helm](app/src/main/java/org/helm) | Kotlin and Compose screens, scheduling, notifications and local storage |
| [app/src/main/res](app/src/main/res) | Android icons, fonts and configuration |
| [app/schemas](app/schemas) | Room database schema history |
| [app/src/test/java/org/helm](app/src/test/java/org/helm) | Scheduling, backup, migration and UI tests |
| [docs](docs) | User guide and screenshots |

## Contributing and security

[Report a bug](https://github.com/BUG-INCLUDED/helm/issues) with the Helm version, Android version and steps to reproduce it. Use sample data. Keep security vulnerabilities, backups, passwords, recovery keys and personal records out of public issues.

## Licence

Helm’s source code is licensed under [Apache 2.0](LICENSE). See the [licensing notes](LICENSING.md) for brand assets, fonts and third-party components.
