# Changelog

Versions follow the [version policy](docs/VERSIONING.md).

## Unreleased

### New

- Update from inside the app. Allow it in Settings → App updates, and a banner at the top of Settings appears when GitHub has a new version. One tap downloads it, checks it and opens Android's installer. Your answers, drafts and recordings stay.
- The app looks for updates only after you allow it, once a day while it is open. Turn it off at any time.
- An edition for F-Droid, built only from public source code. It has no local AI feedback. Transcription, prepared explanations and everything else are the same.

### Changed

- The app no longer contains Google Play and Play services libraries.
- whisper.cpp is a Git submodule. Clone with `--recurse-submodules` to build the app.

## 0.7.0 — 2026-12-22

### New

**Practice and timed checks**

- Skip a question you cannot solve, except IELTS writing and speaking tasks. It leaves your level as it is and waits in the mistake notebook.
- The round summary lists every question with its result, and **Review missed** opens the ones you got wrong or skipped.
- After you answer, the evidence is marked in the passage and you can jump to it, or play that part of the recording.
- Long passages have a one-tap jump to the question and back. On wide screens the passage, recording or chart stays beside the question.
- Switch a single explanation between English and Russian without changing the app language.
- Answer from a hardware keyboard with letters or digits and Enter.
- While you revise an essay, **Undo all changes** puts back the text of your last saved version.
- Copy sample answers, transcripts, saved essay versions, collected phrases and your own written answers.

**Exam papers and full sections**

- A start page shows the parts, questions, minutes and rules before the clock runs.
- A question list in IELTS papers and sections shows what is answered, blank or marked and takes you to any question.
- Notices at 10, 5 and 1 minutes left, fewer when the time limit is short, and a clock you can hide with a tap. It returns for the last five minutes.
- Passage and questions side by side on wide screens, such as a tablet or most phones in landscape.
- Results can show only mistakes, count answers by skill or question type and open any question in full. Finished sections open again from the Exam tab and the Library.
- SAT modules record how long you spent on each question instead of splitting the module time evenly.
- While you write, the word count, the task and your plan stay in reach above the keyboard.

**Today and your course**

- Set your exam date and daily minutes right from Today. Setup asks for the date too, and "I don't know yet" is a fine answer.
- After a 28-day course you can plan the next 28 days. Your answers, drafts and levels carry over.
- In the last two days before the exam, Today shows your mistakes and the exam-day checklist. After a week or more away, it suggests one short round.
- Today shows how many mistakes are waiting. Tap a day in the week strip to see its minutes and answers.
- An optional daily reminder at a time you choose. It is off by default, silent, and skips days when you have already studied.
- Launcher shortcuts for Continue, Short practice and Mistake notebook.

**Library, notebook and progress**

- Library search opens lessons and full sections directly, finds words in any order and treats ё and е as the same letter.
- Lessons show their number, lead to the next one and remember which you have read to the end.
- Progress has filters for wrong, skipped and hinted answers, a skill filter and a search in your own answers. Tap a day in the activity grid to see what you did.
- **Share summary** prepares a short text with your training counts. You see it before you copy or share it.
- Filter the mistake notebook by skill, reason and missing note, and queue similar questions for every mistake shown.
- Remove a draft you no longer need from your unfinished work and bring it back later. Its text and recordings stay on the device.
- In Free Roam, find a scene or a phrase you have already collected.

**Listening, speaking and local AI**

- In practice and after you answer, listening clips have a position slider, 5-second steps back and forward and the time left. The speed you choose is remembered.
- Speaking tasks with a preparation minute offer a one-minute countdown. It never starts the microphone by itself.
- While you record, a level bar shows that you are heard, long answers have marks at one and two minutes, and the app tells you when the microphone hears nothing. Your takes appear right above the sample so you can compare them.
- Settings lists your recordings with their total size. Save a copy of a take or delete it after a confirmation.
- Remove downloaded AI models and unfinished downloads in Settings, and stop a local explanation or transcription that takes too long. The app asks before it downloads a model over mobile data or limited Wi-Fi.

**App and backups**

- Choose a light or dark theme for the app and a larger or smaller text size for lessons, tasks and reviews.
- On Android 13 and later, StylishSAT appears in Android's app language settings. A change there or in the app applies to both.
- Restore a backup file on first launch.
- Settings shows when you last exported a copy and how many answers are newer than it. After two weeks and 20 new answers, Today reminds you quietly, and you can dismiss it.
- Exports show their progress and can be cancelled.
- About links to the latest version, the changelog and a problem report, and can copy app details that contain nothing about you. The licence screen names the open-source libraries in the app.

### Improved

- Typed answers are read the way people write them, including decimal commas, long minus signs and a trailing full stop. Number words count in IELTS answers that allow a number. If a number cannot be read, the field explains how to write it.
- The keyboard no longer corrects short answers or an essay under exam conditions. Numeric answers open a number pad with minus, fraction and decimal point buttons.
- TRUE, FALSE, NOT GIVEN and similar answers are buttons instead of a text field.
- The calculator and the reference sheet show the question you are working on and, in SAT modules, the remaining time. Copy a result or put it straight into a numeric SAT answer, tap an earlier calculation to edit it and see what a percent stands for. Missing brackets close when you press "=".
- Submitting a paper asks first and names blank questions, marked questions and numbers that cannot be read. The time-up notice stays in sight with **Submit** and **Keep working**.
- The app asks before a paper, a section or a draft ends the round you have open. Back from a round or a section returns to the tab you came from, and an exam paper returns to the Exam tab.
- Tap a chosen answer in a paper again to clear it. An open tool, crossing out and highlighting survive a turn of the phone.
- The screen stays on in timed rounds, papers and sections, and while you record, listen, transcribe or download a model.
- **Timed** on Today says how many fresh questions the check will use before it starts. An intensive from an earlier day shows its date and offers the daily course first.
- Questions you saw in a paper you left without marking come back in new papers and timed checks only when nothing new is left, and then count as repeats. The course is updated after a section or a paper, so the next day does not rely on questions you have used.
- Audio pauses when headphones are unplugged or another app needs the sound, and saved takes can be paused.
- Model downloads continue by themselves after a short loss of connection. Local AI answers show bold text, lists and simple formulas instead of raw symbols. The ChatGPT prompt for an IELTS Listening question includes the script of the recording.
- Your answers are saved while a backup is being written, and the file is checked before the app says it is saved. Restore keeps the newer version of drafts, revisions, notebook entries and marks, and brings back your exam date, goal and finished course days on a new phone.
- Exam profile changes are saved as you make them. The exam date calendar follows the app language and does not accept past dates.
- Tapping the open tab closes the pages above it and then returns to its top. The Library keeps your search and place. In landscape and on wide screens the tabs move to the side.
- Short messages confirm small actions and close by themselves. After you remove a draft from the list or queue several questions, they offer **Undo**.
- Messages about storage, backups, recording and downloads explain in English or Russian what happened and, where possible, what you can do.
- Bars in charts are numbered to match the legend and can be read as a table. Labels in process diagrams and maps stay inside their shapes when you enlarge text.
- Screen readers announce headings, groups of choices, the state of each question, the time left and real chart values. Long Russian labels in switches and counters are no longer cut on narrow phones or with large text.
- In practice rounds the app saves far less often while the clock is running.

### Fixed

- **Answers and history.** One damaged record no longer keeps the whole app from opening. It is kept and included in exports. If the study database itself is damaged, the app keeps a copy, tells you and offers to restore a backup instead of silently starting from zero.
- A failed export no longer deletes the earlier backup you chose to replace, and turning the phone while choosing where to save no longer leaves an empty file.
- Notes written after checking an answer are kept. Settings that cannot be saved no longer stop your answers from being saved.
- Finished papers keep the marks they were given, even after answer checking improves.
- **Papers.** A full SAT paper no longer loses its Math section when few new Reading and Writing questions remain, and IELTS Reading papers no longer give more than 40 questions for 60 minutes.
- The end of an exam recording no longer moves you to the next part while you are still writing. Turning the phone no longer stops a recording that plays once, and it no longer starts unheard when the media volume is off.
- The 10-minute SAT break keeps counting while the screen is off. A quick second tap on **Submit** can no longer submit the next part.
- A new passage opens at its top, and one you return to opens where you left it. Answers typed in a paper you left unmarked can be read, and essays can be copied.
- **Course.** A route with an exam date moves through its phases and suggests full sittings on the days it promised. After missed days it continues from today, and overdue reviews come first.
- Today changes at midnight and after a time zone change while the app is open. Time spent on an exercise counts on the day you spent it. Finishing a planned day keeps your streak even when it held only lessons.
- On the exam day the app no longer says that the date has passed.
- **Calculator.** Whole numbers of up to 15 digits show every digit. Expressions such as πsin(30) and 2πe work, squaring a result and switching between degrees and radians behave as expected, and results that should be zero no longer show a tiny leftover.
- **Speech.** Turning the phone no longer ends the recording of your spoken answer. Offline transcription no longer skips sentences in recordings longer than half a minute, and silence is no longer accepted as a transcript.
- Reopened spoken answers show the recording instead of "(blank)". Local AI feedback no longer appears in the field for outside feedback.
- **Screens.** Opened passages and transcripts stay open when you turn the phone, and the keyboard no longer covers the end of Library search results.
- A revision whose task is no longer on the device says so instead of loading forever, and notebook rows show the original question after a content update.
- The Exam tab says how many new questions a SAT paper needs instead of "136 of 54".
- Russian counts of days, minutes, words and questions use the correct forms. The themed app icon shows a book with a check mark instead of two blank shapes.

### Repository

- Run the deterministic data and screen tests on an Android 16 emulator in CI, and fail when a test is skipped or missing.
- Scan the history for secrets and lint the workflows on every CI run. Report small mistakes within seconds, retry SDK downloads and never cancel runs on `main` or tags.
- Update the GitHub Actions, AndroidX Core, Activity and KSP. Replace vulnerable transitive build dependencies and the Guava version packaged with the optional AI runtime.
- Test the release tools. Packaging stops unless the APK carries the official certificate and leaves no partial output after a failure. A valid older release tag is accepted when a newer release already exists.
- Record the actual LiteRT-LM version in runtime test reports.
- Refresh the English and Russian READMEs with new screenshots, and the installation, development and privacy guides. Add a feature request form, and link the private security form from the new issue page and the bug form.
- Extend the JVM and device test suites, including damaged storage, interrupted exports, midnight, papers, sessions and accessibility.

## 0.6.1 — 2026-12-14

- Refresh the English and Russian READMEs with a download button and a visual guide to the three study modes.
- Replace middle dots throughout the app. Content package 8 updates math notation and Russian units in six exercises. Older attempts retain their original keys and results.

## 0.6.0 — 2026-12-13

- Start **Free Roam** without picking an exam or date. Explore six neighbourhoods in Port Linden, follow a suggested scene, or practise a skill of your choice. The offline book includes 36 bilingual mini-lessons, 360 activities and 36 new synthetic voice notes.
- Collect phrases through independent answers, practise a missed idea in another situation and come back for spaced recall. See new successes, recoveries and later recall separately for each mode. Hints and repeat questions count as practice. Writing and speaking are saved for self-review.
- Choose a short SAT or IELTS diagnostic and resume with the remaining skills. Try an ungraded check in each of the 48 exam lessons, with an explanation for each alternative. Warm-ups and focused practice draw only from the practice pool.
- Choose SAT Math or Reading and Writing. In IELTS, pick Reading, Listening, Speaking, a Task 1 visual or a Task 2 essay. Plan open answers, check the first draft against its task and compare revisions. Completed diagnostics leave more time for the other intensive blocks.
- Keep an unfinished response when switching activities. Opening a Free Roam transcript early counts as help. A recording can be saved for review without a transcript. Explicit skips no longer earn daily activity credit.
- Preserve the published exam bank, questions, recordings and schema. Protect each mode's own answers and drafts through imports and encrypted restores, including the first draft before any submission.
- Separate the learning rules and Android storage from the app. Batch common history reads, combine pending editor updates, improve audio and download cleanup, update the build and extend the content, migration and UI tests.

## 0.5.0 — 2026-09-29

- Reject unsafe backup recording destinations before writing, including symlinks outside the restore directory and dot-only paths.
- Update the README for the 0.5.0 study flow, distinguish it from the published 0.3.1 APK and label the older screenshots as an archive.
- Full sections: every question for one IELTS Reading passage or Listening recording on one page, with one clock and one saved playback position. Exam conditions add a clock (90 seconds a question for Reading) and play a recording once, then give two minutes to check. Short drills remain the practice mode. Answers given together in one sitting are not counted as repeats of each other.
- Content package 5 (schema 3): five full-length Academic passages of 864–891 words with 13–14 questions each, in formats the bank lacked — True/False/Not Given, Yes/No/Not Given, matching headings, matching information and features, summary completion from a word box, sentence and table completion, and diagram labelling. The three assessment passages (40 questions) are held back from single-item timed checks.
- Seven new Task 1 visuals: line graph, pie charts, tables, a process diagram and before/after maps, drawn in the app with a values table for accessibility.
- Writing revision loop: after submitting, check your own response against a list written for that exact task (both views, your position, the overview, the main comparisons and the required figures), mark each point Yes/Partly/No, note what to change, then write and save new versions. Compare any two versions word by word with your marks side by side. Open it from the result, from Progress history or from Today while a new version is in progress. Writing still saves as "needs review"; no band is given.
- Content package 6: all 31 Writing tasks carry a 4–6 point task checklist (new exercise versions; prompts and visuals unchanged).
- Exam tab: uncalibrated papers under exam timing, separate from Today. Digital SAT: two Reading and Writing modules (27 questions, 32 minutes each) and two Math modules (22 questions, 35 minutes each) with a 10-minute break, one question per screen, skipping, mark-for-review, a review page before submitting each module, and a harder or easier second module chosen from the first module's raw result by a stated 60% practice rule. IELTS: Academic Reading in 60 minutes (the three held-back full-length passages, 40 questions), Listening with four recordings played once and 10 minutes to transfer, and Writing Task 1 in 20 minutes then Task 2 in 40. Papers use unseen items and report raw counts and time only — no scaled SAT score or IELTS band. Answers given after the clock (when you choose to keep working) are recorded as overtime and still count as independent evidence.
- SAT working tools in drills and exam modules: a bundled scientific calculator on every Math question (degrees/radians, inverse trig, logs, powers, roots, factorials, answer recall, exact-fraction display), the Math reference sheet, striking out answer choices, tap-to-highlight sentences in passages, a scratch note per question and mark for review. Struck choices, highlights and notes are saved with the draft or paper and never reach marking; marked questions join the mistake notebook.
- Mistake notebook (Progress → Mistake notebook): every wrong or skipped answer reopens the exact question version you answered, with passage or audio, your answer, the key, the explanation and evidence. Record why it went wrong in your own words, tag a cause, mark it resolved, and queue a fresh unanswered question from the same family (or a similar unseen one in the skill); queued follow-ups appear on Today. Any history row now opens its question, key and explanation. Notes never change results, keys or skill levels.
- New listening voices (content package 7): all 24 Listening recordings and six Speaking samples are re-recorded from the unchanged scripts with Piper neural voices instead of eSpeak NG. Each speaker in a conversation has their own voice, and recordings mix British and American English. Transcripts name the speaker for every line. Answers and keys are unchanged; the 246 affected exercises get new versions, and earlier versions keep their original audio. The audio is still synthetic, and the player says that human listening review is pending.
- Practice listening controls: 0.75×/1×/1.25× speed, loop, and a transcript whose start times you can tap to replay a line (or loop it). They appear in practice drills, in the mistake notebook, in practice sections and after marking (timed checks and the diagnostic keep the plain player until then). Exam conditions still play each recording once with no controls.
- The Exam tab's IELTS Listening paper follows the IELTS order (everyday conversation first, lecture last). If you have already used held-back recordings, it fills the gap with conversations first so the paper keeps two of them.
- Encrypted export and restore (Settings → Your data): save answers, drafts, revisions, plans, the mistake notebook, exam sittings, older content versions and Speaking recordings to one passphrase-encrypted file (AES-256-GCM, PBKDF2-HMAC-SHA256 with 600,000 iterations) wherever you choose. There is no account or cloud sync. Restore checks the whole file before changing anything, adds what is missing, and keeps work already on the device. Models and app settings are not included.
- The course follows the exam date. Without a date it stays 28 days. With a date, it runs from today to the day before the exam (up to 120 days planned ahead; phases stay timed to the real date) and is re-planned when you open the app on a new day or finish a course day, keeping the days you have already done. Up to three weeks out: a sprint with new work on the three weakest SAT skills or two weakest IELTS skills, harder practice in the second half and one full sitting midway. Up to eight weeks, or more: a rules-first block, mixed practice, then harder exam practice with a full sitting every two weeks. A goal and known result on the exam's own scale (for example 1350, or 6.5) set the gap. A larger gap lengthens the rules block. If the known result already meets the goal, the rules block is dropped and a full sitting is suggested every week. The gap only shapes the route; nothing predicts a score. Today explains the current phase, focus, gap and next suggested sitting, and marks sitting days on the route grid.
- Motion system: sessions rise over Today and sink back, Settings and library pages push in from the side, tabs fade through under a stretching highlighter indicator, and Settings, sessions, library pages and onboarding steps follow the predictive back gesture.
- Study feedback: answer options cascade in, the key is marked by a drawn highlighter stroke, a wrong answer shakes, a correct one sparks, the timer ticks through its last ten seconds and a finished session counts up its score with a one-time confetti burst.
- Today, Library, Progress and Settings open with short staggered entrances; numbers count up, rings and bars fill, the activity map ripples in week by week and the route grid fills as a wave. Presses spring back, buttons lean toward where they lead and the segmented controls slide.
- Settings → Motion → **Calmer motion** replaces slides with fades and turns off confetti, shakes, pulses and staggered entrances. Android's *Remove animations* setting is followed as well.
- Short answers can be checked with the keyboard's Done key, onboarding choices confirm themselves before advancing, and the loading veil only appears when loading takes noticeably long.

## 0.4.0 — 2026-09-27

Not published as a GitHub release; included in 0.5.0.

- Redesigned interface: paper-and-ink look with one highlighter accent, a system-following dark theme and a drawn icon set.
- First-run setup chooses language, exam and daily minutes, then goes straight to the diagnostic.
- Today leads with a single next step (continue, diagnostic, route day or intensive block), plus a week strip, streak, answer time against the daily goal and the course route as a tappable grid.
- Sessions show one progress segment per step coloured by its saved result, mark the key and your choice in place, keep actions in a bottom bar above the keyboard, add haptic feedback and offer another round from the summary.
- Library opens skills and lessons as pages; Progress adds a 17-week activity map; Settings adds an exam-date picker and daily-minute presets and checks model files off the main thread.
- Content status, privacy and grading notes are consolidated in Settings → About instead of repeating on every screen.

## 0.3.1 — 2026-09-07

First installable GitHub Release, including all functionality in the 0.3.0 source snapshot.

- Provision pinned Android SDK tools on clean GitHub runners.
- Restore and verify the remote annotated tag after Actions checkout, which can flatten the triggering tag into a local commit reference.
- Publish a signed APK, SHA256SUMS and source/signature provenance from the verified release commit.

## 0.3.0 — 2026-09-07

First public source snapshot, following local 0.2.5-draft builds. The published tag is preserved; its APK release was superseded by 0.3.1 during CI verification.

- Offline SAT and IELTS Academic practice: 810 exercises, 48 bilingual lessons and 30 bundled audio files.
- Diagnostics, adaptive practice, 28-day courses, spaced review and 2/4/6-hour intensive plans.
- Saved drafts, course continuation, active-time limits, counted hints and separate exam histories.
- Writing charts and prepared feedback; Speaking recording, playback and editable transcripts.
- Optional verified Gemma 4 E2B IT and Whisper base.en downloads for local feedback and transcription on eligible devices.
- Manual ChatGPT prompt preview/copy/share, with returned feedback separate from grading.
- Signed release APK, checksums, MIT license, public documentation, CI and agent release rules.

The authored bank remains machine-validated draft content. Independent editorial review, expert AI-quality acceptance and the student pilot are pending. No calibrated SAT scores, IELTS bands or pronunciation assessment are provided.
