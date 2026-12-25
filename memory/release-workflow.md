---
name: release-workflow
description: Versioning and publishing the Android APK
type: project
---

- App versionName and versionCode are defined in app/build.gradle.kts. A v* tag push triggers .github/workflows/release.yml to build the APK and publish a GitHub Release with generated notes. *(as of 2026-10-20)*
- The user authorized committing, pushing, bumping the version, and releasing the current Todo improvements. The next minor version is 1.2.0, versionCode 7. *(as of 2026-10-20)*
- v1.3.0, versionCode 8 released 2026-10-26 with the floating frosted Todo add bar, reading-mode text selection, and the day label in the top bar. *(as of 2026-10-26)*
- DailyObsi 1.3.1 uses versionCode 9. Local release signing files are absent. The local SDK under ~/Android/Sdk lacks platform 35, so this build uses a temporary SDK with platform 35 and the installed build tools. *(as of 2026-12-25)*
