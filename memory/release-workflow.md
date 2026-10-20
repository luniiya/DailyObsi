---
name: release-workflow
description: Versioning and publishing the Android APK
type: project
---

- App versionName and versionCode are defined in app/build.gradle.kts. A v* tag push triggers .github/workflows/release.yml to build the APK and publish a GitHub Release with generated notes. *(as of 2026-10-20)*
- The user authorized committing, pushing, bumping the version, and releasing the current Todo improvements. The next minor version is 1.2.0, versionCode 7. *(as of 2026-10-20)*
