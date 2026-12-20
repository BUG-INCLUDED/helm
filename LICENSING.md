# Helm alpha licensing

The original Helm Android alpha source, tests and build scripts are licensed under the [Apache License, Version 2.0](LICENSE) (SPDX identifier `Apache-2.0`). This source licence does not automatically cover brand assets, mockups, datasets or third-party materials.

Published alpha code remains available under its granted terms. Future additions and services may be proprietary subject to contributor rights and dependency terms. Others may also distribute proprietary derivatives under the applicable conditions. Preserve applicable copyright, attribution, licence and NOTICE information and mark changes to covered files when redistributing modified versions.

## Optional sleep estimates

Helm uses Google Play services Location 21.3.0 for the Sleep API. The SDK is distributed separately under [Google’s Android SDK License Agreement](https://developer.android.com/studio/terms.html). Meal suggestions and core reminders do not require a Google account or Play services.

## Engineering and release checks

- Proprietary SDKs and APIs are allowed under their own terms. Keep external integrations behind adapters and core routines usable offline.
- Inventory dependencies, fonts and local content with versions, provenance, redistribution rights and required notices before shipping. Check each API's data use, costs and distribution terms separately.
- Document a clean build without private production credentials. Keep signing keys, sensitive credentials, personal records and backups out of source releases. Never embed server secrets in the app.
- Accept contributions under Apache-2.0 unless separately agreed. Check any additional terms before incorporating contributions.

## Bundled assets and tooling

- Inter is distributed under the [SIL Open Font License 1.1](app/src/main/assets/Inter-OFL.txt). The font and its notice are included in the source tree.
- Gradle Wrapper files are included for reproducible builds. The distribution URL and checksum are pinned in [gradle-wrapper.properties](gradle/wrapper/gradle-wrapper.properties).
- The screenshots in this repository are rendered from the Android interface with synthetic example records.
