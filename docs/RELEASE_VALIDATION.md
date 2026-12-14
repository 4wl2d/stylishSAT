# Release validation

## 0.6.0 local verification · 2026-12-13

This is a local source build with Android version code 13. The [published 0.5.0 release](https://github.com/4wl2d/stylishSAT/releases/tag/v0.5.0) remains unchanged. The local QA copies used a disposable test certificate. They cannot be used to update an official installation.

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

The local release test APK targets the same application and signer. The final app APK used for the offline Android 16 checks has SHA-256 `f7987c64eb1821e72924f7eb29141648bf0421c1f326aecb784f1013c0cccb80`. This digest identifies the test copy only.

The Android 16 emulator uses 4 KiB memory pages. The 36 Free Roam voice notes are synthetic. Audio-only persistence tests used a PCM fixture. A manual permission-denial check used a typed speaking response. Two attempts to provision the Android 17 image timed out during boot, before installation. Structural alignment alone cannot establish 16 KiB runtime support. The build has no hosted CI run, production signature or publication. Hardware microphone capture, on-device Gemma/Whisper inference, accessibility service testing, human editorial and listening review, educational effectiveness and return rates remain unverified. The [development guide](DEVELOPMENT.md) separates deterministic checks from the provisioned model suite.

## Historical evidence for 0.3.x

The 0.3.1 release uses a non-debuggable Android release variant and a dedicated RSA-4096 signing certificate. The package script builds an isolated export of the exact Git commit, verifies the APK and emits SHA256SUMS plus provenance.json. Downloaded model weights and private local files are absent from that export.

### Signing identity

Official release certificate SHA-256:

```text
c51f1787d42609ce87844064db0dfd2fd4f7de21911b57510e841c8295e1f625
```

Verify with Android SDK `apksigner verify --verbose --print-certs APK`. The private key is never committed, included in artifacts or uploaded to CI.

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
