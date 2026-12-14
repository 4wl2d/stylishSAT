<h1 align="center">StylishSAT</h1>

<p align="center">
  <a href="https://github.com/4wl2d/stylishSAT/releases/latest"><img src="https://img.shields.io/github/v/release/4wl2d/stylishSAT?color=285B48&label=download" alt="Latest release"></a>
  <a href="https://github.com/4wl2d/stylishSAT/actions/workflows/ci.yml"><img src="https://github.com/4wl2d/stylishSAT/actions/workflows/ci.yml/badge.svg" alt="CI"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-MIT-285B48" alt="MIT license"></a>
  <img src="https://img.shields.io/badge/Android-10%2B-38755B" alt="Android 10 or newer">
</p>

<p align="center"><b>Learn everyday English, prepare for the SAT or work on IELTS Academic.</b><br>Three independent paths in one offline Android app.</p>

<p align="center"><a href="https://github.com/4wl2d/stylishSAT/releases/latest">Published APK</a> · <a href="docs/INSTALL.md">Installation</a> · <a href="docs/README.ru.md">Русский</a> · <a href="CHANGELOG.md">Changelog</a></p>

**0.6.0 is a local source build.** The [published 0.5.0 release](https://github.com/4wl2d/stylishSAT/releases/tag/v0.5.0) predates Free Roam. Build this checkout to try the features below. No account, connection or model is required for lessons, feedback and audio.

<p align="center">
  <img src="docs/media/roam-home.png" width="240" alt="Free Roam home with the first harbour scene">
  <img src="docs/media/roam-explore.png" width="240" alt="Explore the six Port Linden districts">
  <img src="docs/media/roam-radio.png" width="240" alt="Choose a story in the local radio district">
</p>

<p align="center"><sub>0.6.0 local release variant on an Android 16 ARM64 emulator</sub></p>

## Take a walk through Port Linden

Start **Free Roam**, pick a daily goal as small as five minutes and meet Mia and her dog on the pier. Learn to introduce yourself. Then read a message, pick a natural reply or write a caption of your own. Later you might need to find the last ferry, negotiate a deadline at the print studio or challenge a claim about the town square.

- **Today** suggests a short scene, a different example of something you missed, or a chance to recall it later.
- **Explore** opens all six neighbourhoods from the start. Practise words in context, grammar, reading, listening, writing or speaking.
- **Phrases** collects a pattern after two different unaided successes in a scene. Try saying it before revealing the example.
- **Progress** distinguishes first successes, recoveries, later recall and original responses. Hints and repeated material are useful practice but don't unlock independent milestones.

The first book contains 36 bilingual scenes, 360 activities and 36 synthetic voice notes. Use the recording controls, type a transcript or ask for the listening text as a hint. Free Roam has no diagnostic, exam date or countdown.

## Work towards an exam

The original bank contains 884 exercises, 48 bilingual lessons and 30 recordings or spoken samples. Each published lesson now includes a separate ungraded check with feedback for every choice. Menus and explanations support English and Russian. Tasks stay in English.

| SAT | IELTS Academic |
| --- | --- |
| Try a three-question warm-up or focus on Reading and Writing or Math. | Start with Reading and Listening, or choose a specific Writing task or Speaking set. |
| Take the diagnostic in one sitting or four questions at a time. | Complete the diagnostic one skill at a time or cover all four together. |
| Work with a calculator, reference sheet, notes, highlighting, elimination and flags. | Listen at different speeds, replay evidence, plan an answer and compare writing revisions. |
| Practise timed modules with an adaptive second module. | Practise full reading and listening sections, or sit timed Reading, Listening and Writing papers. |

Daily routes use your exam date, goal and known result. Without a date the course lasts 28 days. A 2, 4 or 6 hour intensive focuses on your current priorities. A completed diagnostic frees up time for the remaining blocks.

## Keep your place

Switch paths at the top of the screen. Each keeps its own profile, sessions, drafts, attempts and reviews. The mistake notebook reopens the exact version you saw. You can mark a cause, write a note and queue a follow-up. During practice a wrong answer can lead straight to a new example. **Calmer motion** and the Android animation setting reduce movement.

Closed answers are checked deterministically. Writing and speaking stay ungraded. Optional Gemma 4 E2B IT and Whisper base.en models add local feedback and transcription on eligible ARM64 devices in the 8 GB RAM class. Downloads total about 2.74 GB. You can also preview a prompt and choose whether to share it yourself. AI never changes grades, keys or skill levels.

No ads, analytics or automatic cloud sync. **Settings → Your data** exports an encrypted backup. Keep your passphrase and file safe before changing devices. Uninstalling removes private app data. Read [privacy](docs/PRIVACY.md) and [installation](docs/INSTALL.md).

The [learning material](docs/CONTENT.md) is AI-authored draft content. Machine validation does not establish educational effectiveness. Independent editing, expert AI review, human listening and student trials are pending. There are no calibrated exam scores, IELTS bands or pronunciation grades.

## Build and verify

Use JDK 25, the checked-in wrapper and the [pinned Android SDK components](docs/DEVELOPMENT.md). From the checkout you want to test, run

```sh
mkdir -p build
python3 tools/release/check_repository.py
python3 tools/content/validate_bank.py --report build/content-validation.json
./gradlew :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
```

The release output is unsigned until signed separately. Debug builds cannot update an official installation. See the [development guide](docs/DEVELOPMENT.md), [validation record](docs/RELEASE_VALIDATION.md), [version policy](docs/VERSIONING.md), [release procedure](docs/RELEASING.md), [contributing guide](CONTRIBUTING.md) and [agent instructions](AGENTS.md).

## License

[MIT](LICENSE) © 2026 4wl2d and contributors. Dependencies and optional models retain their [own licenses and terms](THIRD_PARTY_NOTICES.md). An independent practice project, unaffiliated with the organizations behind SAT or IELTS.
