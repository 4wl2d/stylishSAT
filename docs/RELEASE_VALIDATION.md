# Release validation

This page records what was checked for each release, on which device, and what was not. Exact file hashes and source commits are also attached to [every GitHub release](https://github.com/4wl2d/stylishSAT/releases). Automated checks cannot establish that the material is good teaching: expert review and student testing are pending for all releases.

## Signing identity

Official release certificate SHA-256:

```text
c51f1787d42609ce87844064db0dfd2fd4f7de21911b57510e841c8295e1f625
```

Every published APK carries this certificate. Verify with Android SDK `apksigner verify --verbose --print-certs APK`. The private key is never committed, included in artifacts or uploaded to CI.

## 0.7.0: 2026-12-22

| Check | Evidence |
| --- | --- |
| Identity | [Release 0.7.0](https://github.com/4wl2d/stylishSAT/releases/tag/v0.7.0), Android version code 15. The source commit and the APK SHA-256 are in the release notes and in the attached `provenance.json`. |
| Hosted CI | The checks of [pull request 30](https://github.com/4wl2d/stylishSAT/pull/30), including the first runs of the data and screen tests on an x86_64 Android 16 emulator. The first run found an endless animation while a recorded answer played and a test that rebuilt the screen in an unrealistic way. A later run lost a tap because a test pressed a button while the keyboard was still moving it. All three were corrected before merging, and every check passed on the merged commit. Two later runs of the same app code failed because of the tests themselves: a background thread of the backup tests outlived its folder, and the reminder test left the installed app running, which clears its own reminder when opened. Both tests were corrected after the release. |
| Host | 428 JVM tests and 33 tests of the release tools passed with no skips. Bank validation passed and both Android modules reported no release lint issues. |
| Android 16 emulators | 199 instrumented tests in the data and screen suites on ARM64 Pixel 9 emulators: isolated stores, real encrypted archives, complete Opus decoding, screens in English and Russian, large text, landscape and tablet windows. All of them passed in one run on the code that was merged. |
| Upgrade rehearsal | The published 0.6.1 APK and a release build of 0.7.0, both signed again with a disposable test key. A checked answer, a draft with a note, an open IELTS Writing paper, an intensive and the Russian interface were created in 0.6.1. After the update all 7 Room records were byte-identical and the draft, note and essay reopened. |
| Signed upgrade | The officially signed 0.7.0 APK was installed over the published 0.6.1 APK on an Android 16 ARM64 emulator. All 6 Room records stayed byte-identical. The answer, the draft with its note and the open IELTS Writing paper reopened, a new answer survived a restart and a listening clip played. The 77 data tests also passed on the signed APK. |
| Backup rehearsal | An encrypted export through the Android file picker, with the phone turned while the picker was open. After the app data was erased, a wrong passphrase changed nothing and the right one restored the answer, drafts, papers and plans from the first page. |
| Real rotation | Typed text, the calculator and a recording that plays once continued through real rotations. The recording paused when the app was left and offered to resume from the same second. |
| Other screens | Dark theme with 200% system text, and the daily reminder with its permission, its alarm and the new alarm after an update. |

Not verified for 0.7.0: any physical device, hardware microphone capture, TalkBack, on-device Gemma or Whisper inference with the updated runtime libraries, and transcription of long recordings with a real model. The app was not measured for speed or battery use.

## 0.6.1: published 2026-12-14

| Check | Evidence |
| --- | --- |
| Identity | [Release 0.6.1](https://github.com/4wl2d/stylishSAT/releases/tag/v0.6.1), Android version code 14, commit [2e592f2](https://github.com/4wl2d/stylishSAT/commit/2e592f2849266d81dead0fee2b4fb6d9a826dfca). APK SHA-256 `998729cc2639816f0483abfa032722761e005c22ba8c2b0c7e6d163a80ae2169`. |
| Hosted CI | The [run on main](https://github.com/4wl2d/stylishSAT/actions/runs/49208497585) passed on its second attempt, after an NDK download failed in the first. The [run on the tag](https://github.com/4wl2d/stylishSAT/actions/runs/49209973547) passed. |
| Host | 189 JVM tests. |
| Android 16 emulator | 33 instrumented tests. Launch, study flows, audio controls and saved progress were checked. Version 0.6.1 was installed over 0.6.0 on the same emulator. |

## 0.6.0: published 2026-12-14

| Check | Evidence |
| --- | --- |
| Identity | [Release 0.6.0](https://github.com/4wl2d/stylishSAT/releases/tag/v0.6.0), Android version code 13, commit [9116c1c](https://github.com/4wl2d/stylishSAT/commit/9116c1c7ec2bcf4ce0ba5c909b6f31f2ca62cb63). APK SHA-256 `cbb53d46107e27d425e137550094050c84460884c18c7127455edb8256ed8ab2`. |
| Hosted CI | The [run on the source commit](https://github.com/4wl2d/stylishSAT/actions/runs/49207620586) passed. The [run on the tag](https://github.com/4wl2d/stylishSAT/actions/runs/49209973931) failed only because the version check compared it with the newer v0.6.1 tag, which already existed. |
| Host | 188 JVM tests. |
| Android 16 emulator | 33 instrumented tests. Launch, study flows, audio controls and saved progress were checked. |

### Local rehearsal on 2026-12-13

These checks used local builds of 0.6.0 (code 13) made before publication and signed with a disposable test certificate. They cannot be used to update an official installation, and their hashes differ from the published APK.

| Check | Local evidence |
| --- | --- |
| Source and content | Repository and version checks, a redacted Gitleaks scan of the exported tree, and bank validation. Package 7 remains unchanged. Book 1 adds 36 scenes, 360 activities, 36 voice notes and 48 separate exam lesson checks. |
| Host | 188 JVM tests passed with no skips across learning, storage and app. Both Android modules reported no release lint issues. The debug and release APKs and their matching test APKs assembled. |
| Clean source | A fresh Git archive built with the build cache disabled. The 289 entries in the unsigned app APK matched the workspace build by name. SHA-256 matched for 288 entries, including all native libraries. Only the Git revision metadata differed. |
| Upgrade rehearsal | Android 15 ARM64 Pixel 9 emulator. A locally built 0.5.0 debug APK was updated in place to 0.6.0 debug. The 10 synthetic Room records, installed content package and DataStore file were byte-identical after the first new launch. Both modes reopened their paused answers, including a SAT note and an IELTS listening draft. |
| Offline release upgrade | On a fresh Android 16 ARM64 Pixel 9 emulator, the local non-debuggable build from tag v0.5.0 (code 12) was updated in place to 0.6.0 (code 13) in airplane mode. Both used the same QA key. The paused SAT answer and scratch note, the active IELTS Writing paper, chart, response and clock survived. Free Roam opened independently and its typed answer survived a force-stop and restart. Playback, a clue, transcript assistance, speaking by text and completion worked with no active network. |
| Additional UI checks | An Android 11 ARM64 Small Phone emulator at 360 × 640 dp exercised Russian onboarding, keyboard input and resumption. Its debug UI and audio suite passed 20 tests at that point in development. |
| Android 16 release suites | All 58 deterministic data tests and 21 UI and audio tests passed on the upgraded installation with no network and no skips. The tests used isolated stores for learner scenarios. Coverage includes all three histories, complete Opus decoding, legacy paper recovery, draft retries, archive integrity, screen navigation, Russian text at 140% scale, reduced motion and self-review. |
| Release payload | The local non-debuggable APK passed signing, digest and ZIP alignment verification. The package audit checked 66 current audio clips, book and exam hashes, both ABIs and all 14 native libraries. Each library has 16 KiB ELF LOAD alignment. No optional model weights are packaged. |

The local release test APK targets the same application and signer. The local app APK used for the offline Android 16 checks has SHA-256 `f7987c64eb1821e72924f7eb29141648bf0421c1f326aecb784f1013c0cccb80`. This digest identifies the test copy only.

The Android 16 emulator uses 4 KiB memory pages. The 36 Free Roam voice notes are synthetic. Audio-only persistence tests used a PCM fixture. A manual permission-denial check used a typed speaking response. Two attempts to provision the Android 17 image timed out during boot, before installation. Structural alignment alone cannot establish 16 KiB runtime support. Hardware microphone capture, on-device Gemma/Whisper inference, accessibility service testing, human editorial and listening review, educational effectiveness and return rates were not verified. The [development guide](DEVELOPMENT.md) separates deterministic checks from the provisioned model suite.

## 0.5.0: published 2026-09-29

The evidence is in the [release notes](https://github.com/4wl2d/stylishSAT/releases/tag/v0.5.0).

## 0.3.1: published 2026-09-07

The 0.3.1 release uses a non-debuggable Android release variant and a dedicated RSA-4096 signing certificate. The package script builds an isolated export of the exact Git commit, verifies the APK and emits SHA256SUMS plus provenance.json. Downloaded model weights and private local files are absent from that export.

### Automated checks

- 92 release-variant JVM tests passed, with zero failures/errors/skips during preparation.
- Android Lint: zero errors, 36 warnings and one informational hint. Dependency/style recommendations remain; the release does not claim a warning-free codebase.
- Content validation: 810 exercises, 48 lessons and 30 audio files passed structure, checksum, split and historical-version checks.
- Gitleaks scanned the public export. The only exclusions are the `keyPrefixSha256` field in two immutable prompt regression fixtures; these are content digests rather than credentials.
- GitHub CI independently builds from the public checkout. Its status and reports are available in [Actions](https://github.com/4wl2d/stylishSAT/actions/workflows/ci.yml).

Exact final APK SHA-256, source commit and installation/device results are recorded with [the release assets and notes](https://github.com/4wl2d/stylishSAT/releases/tag/v0.3.1). Intermediate local APKs are not release artifacts.

### Android release checks

The signed 0.3.0 release variant passed all 35 deterministic instrumentation tests on an Android 15 ARM64 emulator in 96.216 seconds. Coverage includes all 30 audio files, full decoding of the 27 Opus derivatives, content migrations, Unicode storage, course replay, draft continuation and timers. The exact APK used in this preparation run had SHA-256 `202eace4ab709dfd065cec6a49d279f3c9779e066d14bf7e60467b39c3c3ae8c`. The archived 0.3.0 screenshots were captured from that release variant. Final artifact identity is recorded in the release assets.

All eight packaged native libraries have ELF LOAD alignment of at least 16 KiB, and APK zip alignment verification passes. This structural check is not a physical 16 KiB-device test. The final release has not been revalidated on a physical phone: the available clean ARM64 phone required user interaction for USB installation; another clean phone used an unsupported 32-bit Android system. Existing development installations were preserved.

### Evidence boundaries

Bundled material is machine-validated draft content. Independent editorial review, expert AI-quality acceptance and the student pilot remain pending. Native AI timing depends on model/device state and has not been rebenchmarked for this publication. Older development benchmarks are not represented as measurements of the new release APK. 32-bit-only Android systems are unsupported.
