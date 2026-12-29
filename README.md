<p align="center">
  <img src="docs/media/hero.svg" width="100%" alt="StylishSAT: offline English, SAT and IELTS Academic practice for Android">
</p>

<p align="center">
  <strong>Practise everyday English or prepare for the SAT or IELTS Academic on Android.</strong><br>
  Lessons, audio and explanations work offline. No account and no ads.
</p>

<p align="center">
  <a href="https://github.com/4wl2d/stylishSAT/releases/latest"><img src="docs/media/download.svg" width="196" alt="Download APK"></a><br>
  <sub>Android 10 or later, ARM64 or x86_64</sub>
</p>
<p align="center">
  <a href="docs/INSTALL.md">Installation</a> &nbsp; / &nbsp;
  <a href="docs/README.ru.md" lang="ru">Русский</a> &nbsp; / &nbsp;
  <a href="docs/PRIVACY.md">Privacy</a> &nbsp; / &nbsp;
  <a href="CHANGELOG.md">Changelog</a>
</p>

## Choose a starting point

<p align="center">
  <img src="docs/media/roam-home.png" width="31%" alt="Free Roam: the first scene on the pier in Port Linden">
  <img src="docs/media/today.png" width="31%" alt="SAT: choose a starting point for today's practice">
  <img src="docs/media/library.png" width="31%" alt="IELTS Academic: browse skills and lessons in the library">
</p>

| Mode | First session |
| :--- | :--- |
| **Free Roam** | Meet Mia on the pier, introduce a friend and find the last ferry. No exam or date needed. |
| **SAT** | Try four diagnostic questions or jump into Math or Reading and Writing. In a timed paper, your first module determines the difficulty of the next one. |
| **IELTS Academic** | Listen to a conversation, describe a chart for Task 1 or record a speaking answer. Compare drafts against the task checklist. |

You can change modes at any time. Each one keeps its own goals, drafts, answers and reviews. Menus and explanations are in English or Russian, and tasks stay in English.

## Before you install

- **Your work stays on your device.** The app has no analytics or automatic cloud sync. It goes online only to download a model you ask for and, if you allow it, to look for a new version on GitHub. Nothing reaches another service unless you copy or share it.
- **AI is optional.** Everything above works without it. On [compatible devices](docs/INSTALL.md#optional-local-ai) you can download models that comment on answers and transcribe speech. They run on the device and cannot change answer keys, grades or progress.
- **This is practice, not a score prediction.** The app checks closed questions against fixed keys. Writing and speaking are for self-review. [Practice materials](docs/CONTENT.md) are AI-assisted drafts with synthetic audio, and expert review and student testing are pending. There are no calibrated SAT scores, IELTS bands or pronunciation grades.

## A study session in Port Linden

Start with five minutes. **Today** suggests a scene, or you can open **Explore** and head straight to any of the six neighbourhoods. In **Local radio**, you might listen for a clue, choose a follow-up question and tell the story in your own words.

<details>
<summary>Explore the town and look inside Local radio</summary>

<p align="center">
  <img src="docs/media/roam-explore.png" width="31%" alt="Port Linden's six neighbourhoods, from the harbour to the town square">
  <img src="docs/media/roam-radio.png" width="31%" alt="Local radio stories, including a mystery sound and a caller's clue">
</p>

Answer two different questions in a scene correctly without hints to add a phrase to your collection. Try to recall it before revealing the example. The book includes 36 scenes, 360 activities and 36 voice notes.

</details>

## Prepare for exam day

- **Set your pace.** Enter an exam date for a daily plan, follow a 28-day course without a date, or choose a two-, four- or six-hour intensive.
- **Practise in the exam format.** Take a timed SAT paper or an IELTS section, or work through short drills. Afterwards, go through your mistakes with the explanation and the quoted evidence. The exam bank includes 884 exercises and 48 bilingual lessons.
- **Learn from a missed question.** Reopen the original exercise in the mistake notebook, add a note and queue a related question.
- **Come back when it suits you.** Turn on one quiet reminder a day, or start a short practice from the app icon.

<details>
<summary>See a SAT question</summary>

<p align="center">
  <img src="docs/media/practice.png" width="31%" alt="A SAT Reading and Writing question with tools to strike out answers, highlight, take notes and mark for review">
</p>

</details>

## Keep your progress

Removing the app deletes everything it saved. Before changing devices or uninstalling, export an encrypted backup from **Settings → Your data** and keep the file and passphrase safe. On the new device, restore it on the first page. To update, allow it in **Settings → App updates** or install the new APK over the old one.

Found a mistake in a question or have an idea? [Open an issue](https://github.com/4wl2d/stylishSAT/issues/new/choose) in English or Russian.

## Build and contribute

Follow the [development guide](docs/DEVELOPMENT.md) for the toolchain and checks, then run `./gradlew :app:assembleDebug`. Debug builds use a different signing key, so they cannot replace an official installation. Do not uninstall one that holds saved work.

[Contributing](CONTRIBUTING.md) / [Project rules](AGENTS.md) / [Validation](docs/RELEASE_VALIDATION.md) / [Security](SECURITY.md)

[MIT license](LICENSE) © 2026 4wl2d and contributors. Dependencies and optional models have [separate terms](THIRD_PARTY_NOTICES.md). StylishSAT is an independent project unaffiliated with the SAT or IELTS exam providers.
