# Development

## Build locally

Clone with `git clone --recurse-submodules`, or run `git submodule update --init` in an existing clone. The submodule is the pinned whisper.cpp source. GitHub's source archives leave submodules out, so they cannot be built.

You need JDK 25, the Android SDK and Python 3.12 or later. The Gradle wrapper is pinned and checksum-verified. Install the exact SDK parts that the build and CI use:

```sh
sdkmanager 'platforms;android-37.2' 'build-tools;37.0.0' 'ndk;28.2.13676358' 'cmake;3.22.1'
```

Set ANDROID_HOME, or sdk.dir in the ignored local.properties. Library and plugin versions live only in the [version catalog](../gradle/libs.versions.toml). SDK levels are in each module's build file, and Java and Kotlin target JVM 17 bytecode. The first build downloads dependencies. No credentials or model files are needed.

```sh
./gradlew :app:assembleDebug
```

### Two editions

`-Pedition=fdroid` builds the edition for F-Droid. Without the property, Gradle builds the one for GitHub. They share the application ID, version, signature and learner data, so one installs over the other.

| Edition | Difference | Source |
| --- | --- | --- |
| `github` | Includes LiteRT-LM and so the local Gemma tutor | [app/src/github](../app/src/github), [app/src/androidTestGithub](../app/src/androidTestGithub) |
| `fdroid` | No local tutor. LiteRT-LM is a binary from Google, and the source of a part of it is not public | [app/src/fdroid](../app/src/fdroid) |

`BuildConfig.EDITION` names the edition. The updater looks only for the APK of its own edition. A build for a store that forbids self-updates, such as Google Play, needs a third edition without the updater and the REQUEST_INSTALL_PACKAGES permission.

F-Droid publishes our APK only if its own build is identical. So nothing that depends on the machine, the time or the folder may enter the F-Droid edition. The CI job `F-Droid edition` builds it on Linux and shows its checksum.

## Checks

```sh
mkdir -p build
python3 tools/release/check_repository.py
python3 -m unittest discover -s tools/release/tests
python3 tools/content/validate_bank.py --report build/content-validation.json
./gradlew :app:testReleaseUnitTest :app:lintRelease :storage:lintRelease :app:assembleRelease
./gradlew :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease -Pedition=fdroid
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
```

Use `./gradlew :learning:test` for a fast domain iteration. The app test task also runs the learning and storage tests of the same variant. CI runs all of these, scans the history with Gitleaks, lints the workflows and runs the data and screen tests on an emulator.

The repository checker examines tracked files, including staged additions. Keep ignored authoring inputs, test artifacts, keys and models private. Release assembly produces an unsigned APK under app/build/outputs/apk/release. Use `python3 tools/release/check_apk.py app/build/outputs/apk/release/app-release-unsigned.apk` to verify the packaged curriculum, native libraries and media. Keep debug and official signing identities separate.

## Dependencies

Scheduled Dependabot updates are off, so update the catalog by hand. The catalog's `security-*` entries are minimum versions for transitive dependencies with published advisories. The app does not call them directly. The root build applies them to the build plugins, Android Lint and KSP. Remove an entry once every parent asks for a fixed version by itself.

The app exposes the catalog's LiteRT-LM version as `BuildConfig.LITERT_LM_VERSION`, and runtime test reports record it. Results recorded with another version do not describe the current one.

## How the code fits together

| Module | Responsibility | Dependencies |
| --- | --- | --- |
| [learning](../learning) | Strict content contracts, exact answer checking, study plans, paper scoring, Free Roam, exam practice and the evidence journal | Kotlin/JVM and serialization |
| [storage](../storage) | Room database and migrations, DataStore, validated package imports, resource loading, encrypted archive format and merge policy | learning and Android storage APIs |
| [app](../app) | Compose, lifecycle, study sessions and platform services including speech and the optional tutor | learning and storage |

`LearningMode` keeps the serialized SAT and IELTS names and adds FREE_ROAM. The source alias `Exam` preserves existing contracts. The selected mode chooses a content pack and filters the evidence used to build its journal. Free Roam is an independent, versioned book. Exam imports never modify it. Preserve historical JSON and the database schemas in [storage/schemas](../storage/schemas).

- `StudyViewModel` coordinates session commands. `StudySession` stores the exact items, position, live work identity and editor revision. `StudyRecords` decodes and merges saved state.
- `StudyWriter` orders persistence on the ViewModel lifecycle. Only adjacent pending snapshots of the same editor can be combined. Attempts, completion and backup operations impose ordering boundaries. A failed write of study records stays ahead of later writes. A settings write is given up after three tries, so it never holds answers back.
- `StudyPlans`, `PaperSessions`, `StudyBackups` and `CalculatorController` own their respective operations. Only deterministic domain logic changes results and review spacing. `LearningJournal` observes that replay and does not create a second source of scores.
- The platform package holds what Android calls into: the daily reminder, launcher shortcuts and the per-app language. Reminders and shortcuts read saved state and never change study records.
- `StudyReview` saves notebook entries and writing revisions. The root of the Compose UI is `StudyApp`. Look in ui/screens for navigation, individual study steps, feedback, exam sections, saved work, and Free Roam's Today, Explore and Phrases pages.
- The [content guide](CONTENT.md) describes the immutable exam bank and the independently versioned supplementary material. Use the same checked-in files in app and host tests.

## Android checks

Use an emulator or a phone that holds no real study data. With exactly one device connected, build, install and run the deterministic tests:

```sh
./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.package=com.tomilov.stylishsat.data,com.tomilov.stylishsat.ui
python3 tools/release/check_device_tests.py app/build/outputs/androidTest-results
```

The second command fails if a test failed, was skipped or did not run. A successful Gradle task alone does not show that. Gradle removes the app and its data afterwards. To keep it installed or to run one suite, use the APKs from the checks above:

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -e package com.tomilov.stylishsat.data com.tomilov.stylishsat.test/androidx.test.runner.AndroidJUnitRunner
adb shell am instrument -w -e package com.tomilov.stylishsat.ui com.tomilov.stylishsat.test/androidx.test.runner.AndroidJUnitRunner
```

Read the final test count and failures here too. With several devices, pass `-s SERIAL` to every adb command. On the maintainer's shared Mac, reserve a device first and follow its local instructions.

The data suite uses isolated databases, real encrypted archives, clock-controlled sessions and complete audio decoding. Screen tests extend `StudyUiTest`, which draws the real screens over an isolated store and can imitate other window sizes, text scales and dates. For release instrumentation build `:app:assembleReleaseAndroidTest -PtestBuildType=release` and sign both APKs with the same authorized identity.

Tests of the updater use a fake release source, so they never contact GitHub. An update can be tried only with a published release or a local stand-in for github.com, because the address is fixed in the app. The Gradle property `releaseCertificate` sets the certificate that the updater accepts. Use it for a rehearsal with a disposable key and never for a release.

For an upgrade rehearsal, use a previous build on a dedicated test target and create synthetic attempts, an open session and a draft. Install the newer build over it with the same signer and compare progress, selected mode, text and work after restart. Never clear a user's device to prepare a test.

The runtime package has separate, explicit opt-in tests. Inspect the capability check and provision the immutable models and fixtures on a compatible device before running it. Keep model checks separate from the deterministic suites. A passing build cannot establish expert content quality, language acquisition or learner motivation.
