# Development

## Build locally

Use JDK 25 and the checksum-pinned Gradle 9.9.4 wrapper. The Android modules compile against SDK 37.2, target API 37 in the app and keep minSdk 29. Install platform 37.2, Build Tools 37.0.0, NDK 28.2.13676358 and CMake 3.22.1. Set ANDROID_HOME or sdk.dir in ignored local.properties. Java and Kotlin target JVM 17 bytecode.

The [version catalog](../gradle/libs.versions.toml) pins AGP 9.5.3, Kotlin 2.4.21, KSP 2.3.15, Compose BOM 2026.12.00, Lifecycle 2.11.1, Room 2.8.5, DataStore 1.3.0 and LiteRT-LM 0.20.1. The first build downloads dependencies and the pinned, checksum-verified whisper.cpp source. Core checks need no credentials or model files.

```sh
mkdir -p build
python3 tools/release/check_repository.py
python3 tools/content/validate_bank.py --report build/content-validation.json
./gradlew :app:testReleaseUnitTest :app:lintRelease :storage:lintRelease :app:assembleRelease
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
```

Gradle exposes both JVM test variants independently of the instrumentation target. The app test task depends on the corresponding storage tests and the standalone learning tests. Use `./gradlew :learning:test` for a fast domain iteration. KSP runs only in storage. Incremental KSP processing is disabled because changes in learning triggered inconsistent classpath snapshots with this toolchain. Ordinary Gradle up-to-date checks remain enabled.

The repository checker examines tracked files, including staged additions. Keep ignored authoring inputs, test artifacts, keys and models private. Release assembly produces an unsigned APK under app/build/outputs/apk/release. Use `python3 tools/release/check_apk.py app/build/outputs/apk/release/app-release-unsigned.apk` to verify the packaged curriculum, native libraries and media. Keep debug and official signing identities separate.

## How the code fits together

| Module | Responsibility | Dependencies |
| --- | --- | --- |
| [learning](../learning) | Strict content contracts, exact answer checking, study plans, paper scoring, Free Roam, exam practice and the evidence journal | Kotlin/JVM and serialization |
| [storage](../storage) | Room database and migrations, DataStore, validated package imports, resource loading, encrypted archive format and merge policy | learning and Android storage APIs |
| [app](../app) | Compose, lifecycle, study sessions and platform services including speech and the optional tutor | learning and storage |

`LearningMode` keeps the serialized SAT and IELTS names and adds FREE_ROAM. The source alias `Exam` preserves existing contracts. The selected mode chooses a content pack and filters the evidence used to build its journal. Free Roam is an independent, versioned book. Exam imports never modify it. No Room schema change is required for 0.6.0. Preserve historical JSON and database schemas in [storage/schemas](../storage/schemas).

- `StudyViewModel` coordinates session commands. `StudySession` stores the exact items, position, live work identity and editor revision. `StudyRecords` decodes and merges saved state.
- `StudyWriter` orders persistence on the ViewModel lifecycle. Only adjacent pending snapshots of the same editor can be combined. Attempts, completion and backup operations impose ordering boundaries. A failed write stays ahead of later writes.
- `StudyPlans`, `PaperSessions`, `StudyBackups` and `CalculatorController` own their respective operations. Only deterministic domain logic changes results and review spacing. `LearningJournal` observes that replay and does not create a second source of scores.
- `StudyReview` saves notebook entries and writing revisions. The root of the Compose UI is `StudyApp`. Look in ui/screens for navigation, individual study steps, feedback, exam sections, saved work, and Free Roam's Today, Explore and Phrases pages.
- The [content guide](CONTENT.md) describes the immutable exam bank and the independently versioned supplementary material. Use the same checked-in files in app and host tests.

## Android checks

Use a dedicated authorised device or emulator. Verify the exact target, APK variant and signing identity. On a shared Mac, follow the local SimLock instructions before using any device tools. Keep the same lease, ADB port and serial throughout. Install matching APKs, then run the data and UI packages separately. These examples assume PORT and SERIAL were set from the grant.

```sh
adb -P "$PORT" -s "$SERIAL" install -r app/build/outputs/apk/debug/app-debug.apk
adb -P "$PORT" -s "$SERIAL" install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -P "$PORT" -s "$SERIAL" shell am instrument -w -e package com.tomilov.stylishsat.data com.tomilov.stylishsat.test/androidx.test.runner.AndroidJUnitRunner
adb -P "$PORT" -s "$SERIAL" shell am instrument -w -e package com.tomilov.stylishsat.ui com.tomilov.stylishsat.test/androidx.test.runner.AndroidJUnitRunner
```

Check the runner's final test count and failures. A zero shell exit alone is insufficient. The data suite uses isolated databases, real encrypted archives, clock-controlled sessions and complete audio decoding. The Compose tests use the real screen tree and an isolated store for learner flows. For release instrumentation build `:app:assembleReleaseAndroidTest -PtestBuildType=release` and sign both APKs with the same authorized identity.

For an upgrade rehearsal, use a previous build on a dedicated test target and create synthetic attempts, an open session and a draft. Install the newer build over it with the same signer and compare progress, selected mode, text and work after restart. Never clear a user's device to prepare a test.

The runtime package has separate, explicit opt-in tests. Inspect the capability check and provision the immutable models and fixtures on a compatible device before running it. Keep model checks separate from the deterministic suites. A passing build cannot establish expert content quality, language acquisition or learner motivation.
