<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/brand/helm-white.svg">
    <img src="docs/brand/helm-black.svg" width="300" alt="Helm">
  </picture>
</p>

# Helm for Android

[![Release 0.7.0-alpha](docs/brand/version.svg)](https://github.com/BUG-INCLUDED/helm/releases/tag/v0.7.0-alpha)
[![Apache License 2.0](docs/brand/licence.svg)](LICENSE)

Helm is a minimalist reminder app for everyday routines. Schedule a walk, a meal or a monthly bill. For most reminders, you can tap **Done** or **Skip** right in the notification.

Free and open source. Helm works offline without an account and keeps your data on your phone.

> **Alpha software.** Features may change and you may encounter bugs. Back up your data before updating.

**[Download Helm for Android](https://github.com/BUG-INCLUDED/helm/releases/download/v0.7.0-alpha/Helm-0.7.0-alpha.apk)**<br>APK · Android 8.0+ · [All releases](https://github.com/BUG-INCLUDED/helm/releases)

<p align="center"><a href="docs/themes.png"><picture>
  <source media="(max-width: 600px)" srcset="docs/themes-mobile.png">
  <img src="docs/themes.png" width="900" alt="Wake up in Carbon, Lunch in Pitch Black (OLED), Gym in Graphite and Monthly check-in in Light.">
</picture></a></p>

## What it does

- **Reminders** repeat on your schedule. Move one occurrence or turn on Flexible mode for fewer alerts while you’re away.
- **Today** keeps unanswered reminders separate from skipped and undelivered ones. Open **Earlier** to mark a missed reminder **Done** or **Skip**.
- **Sleep** pairs bedtime and wake-up reminders and shows the time between your confirmations.
- **Nutrition** offers meal ideas based on your preferences, with separate alerts for preparation and eating.
- **Fitness** suggests exercises, sets and rest times for your workouts.
- **Finance** tracks bills, loans and monthly balances. Helm suggests a currency based on your phone’s region and keeps totals separate for each currency. Recording a payment requires Android 11 or later and a screen lock. Helm never moves money.
- **Insights** shows how often you complete each routine and lets you correct past entries.
- **Encrypted backups** save tasks, history, payments, monthly plans and personal preferences, including allergies. Save a copy manually or schedule weekly backups.

**Optional sleep estimates** use Google’s Sleep API. You’ll need up-to-date Google Play services and permission to access physical activity. No separate sleep app is required. Bedtime and wake-up reminders work without automatic estimates.

## Screenshots

**Daily overview** · Today, Tasks and Insights

<p align="center"><a href="docs/overview.png"><picture>
  <source media="(max-width: 600px)" srcset="docs/overview-mobile.png">
  <img src="docs/overview.png" width="900" alt="An evening walk due today, tasks grouped by category and four weeks of activity.">
</picture></a></p>

**Everyday routines** · Sleep, Nutrition and Fitness

<p align="center"><a href="docs/routines.png"><picture>
  <source media="(max-width: 600px)" srcset="docs/routines-mobile.png">
  <img src="docs/routines.png" width="900" alt="Full Sleep, Nutrition and Fitness screens showing paired nights, meal reminders and completed workouts.">
</picture></a></p>

**Finance and personal reminders** · Monthly bill, balance and Other

<p align="center"><a href="docs/personal.png"><picture>
  <source media="(max-width: 600px)" srcset="docs/personal-mobile.png">
  <img src="docs/personal.png" width="900" alt="An internet bill, a monthly balance with sample US dollar amounts and a reminder to water the plants.">
</picture></a></p>

Screenshots use sample data. Tap a group to enlarge it.

## Getting started

### Download and install

1. [Download the APK](https://github.com/BUG-INCLUDED/helm/releases/download/v0.7.0-alpha/Helm-0.7.0-alpha.apk) on a phone running Android 8.0 or later.
2. Open the file and choose **Install**. If Android asks, allow your browser or file manager to install apps. You can turn this permission off afterwards.
3. Open Helm and follow the guided setup or skip straight to **Tasks**. In **Settings → Reminder access**, check permissions and send a test notification. You can also check for recent delays here.

**Updating from a GitHub release?** Back up first, then install the new APK over Helm. Keep your previous backup. Files created with 0.7.0-alpha require that version or later to restore.

Using a debug build or an older app ID? [Check how to transfer your data](docs/guide.md#moving-from-an-earlier-alpha) before uninstalling anything.

<details>
<summary><strong>Build from source</strong></summary>

Install JDK 17, Android SDK Platform 37.1 and Build Tools 37.0.0. Set `ANDROID_HOME` or specify `sdk.dir` in `local.properties`.

```sh
git clone https://github.com/BUG-INCLUDED/helm.git
cd helm
./gradlew assembleDebug
./gradlew testDebugUnitTest lintDebug
```

The debug APK is in `app/build/outputs/apk/debug/`. It uses a different signing key from the public APK. Android requires matching signatures for in-place updates.

</details>

See the [user guide](docs/guide.md) for reminder behaviour, sleep estimates and backup instructions.

## Contributing

[Report a bug or suggest a feature](https://github.com/BUG-INCLUDED/helm/issues). Use sample data in screenshots. Keep personal records, backups, passwords and recovery keys private.

## Licence

Helm’s source code is licensed under [Apache 2.0](LICENSE). See [licensing notes](LICENSING.md) for brand assets, fonts and third-party components.
