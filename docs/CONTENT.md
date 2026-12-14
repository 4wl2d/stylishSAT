# Learning content

## Port Linden, book 1

Free Roam has its own versioned [book](../app/src/main/assets/roam/v1), separate from imported exam packages. There are six connected scenes in each of six districts. A scene introduces a phrase or pattern, gives a dialogue and a bilingual explanation, and supplies ten activities. Each book contains 36 lessons and 360 activities. The 288 closed questions use deterministic keys. The 72 open tasks include one writing and one speaking invitation per scene, each with a sample and two self-checks.

First visits combine recognition, a short typed response, a reading or listening task, and original production. Learners can also select a district or focus. Later rounds use fresh contexts, missed concepts and scheduled recall. A review-only day leaves the following visit open for new material. Rehearsing familiar items cannot earn independent credit. The phrase collection needs two successes on different questions without hints. A recovery needs a fresh unaided success after a wrong answer in the same skill. Skips stay in the notebook and answers from a single sitting cannot recover one another. Retention needs previous independent evidence and a successful later scheduled review.

The [36 voice notes](../app/src/main/assets/roam/v1/audio.json) are single-speaker synthetic Ogg/Opus clips. Each entry records a script digest, file digest, voice and duration. Transcripts can be opened before answering as a hint. Human listening review remains pending.

The same [supplement manifest](../app/src/main/assets/curriculum-v1.json) binds 48 [lesson checks](../app/src/main/assets/lesson_checks) to the original SAT and IELTS lesson texts. A changed imported lesson cannot inherit a check written for a different example. These supplementary questions never enter grading, level calculations or diagnostic and paper selection.

Run `python3 tools/content/validate_bank.py --report build/content-validation.json` to check both collections. The separate `python3 tools/content/render_roam_audio.py --check` decodes every new clip with FFmpeg. The renderer is an authoring tool. Its voice models stay outside Git and the APK. Before changing published material, introduce a new version and retain the old assets and exact exercise versions for earlier attempts.

## Exam bank, package 8

Four SAT exercises use × for multiplication. Two IELTS tasks use a narrow nonbreaking space between units of power and time. These six exercises have new revisions. Their IDs, answer choices in order, correct choices and assessment splits are preserved. The validator reverses the notation changes in memory and checks the exact package 7 digest. Archived attempts keep their original text and keys.

Historical fixtures use ASCII separators in titles and formulas. The migration and prompt tests reconstruct the original input in memory to exercise real upgrade behavior and preserve frozen comparisons.

884 exercises and 48 bilingual mini-lessons: 288 SAT questions; 24 short IELTS Reading passages × 10 questions plus five full-length Academic passages (864–891 words, 13–14 questions each); 24 Listening recordings × 10 questions; 31 Writing tasks; and 18 Speaking sets. Also included: 12 written samples and six spoken samples.

Every Writing task has a 4–6 point self-check list written for that task: the views and position a Task 2 prompt asks for, or the overview, comparisons and figures a Task 1 visual requires. Learners mark their own response against it and save revised versions; the app compares versions but never assigns a band.

Every Reading passage and Listening recording can be practised as a full section, with all of its questions on one page, or as short drills. The full-length passages use True/False/Not Given, Yes/No/Not Given, matching headings, matching information and features, summary completion from a word box, sentence and table completion, and diagram labelling. Their three assessment passages form one 40-question paper and are not used for single-item timed checks. Task 1 covers bar, line, pie and table charts, a process diagram and before/after maps.

Questions/answers are in English; UI, lessons and explanations support Russian/English. Content package 7 re-records all 24 Listening recordings and six Speaking samples from the unchanged scripts with Piper neural voices: each speaker in a conversation has their own voice, and the recordings mix British and American English (one British and four American voices; no other accents yet). The Exam tab's Listening paper opens with a conversation and uses the reserved assessment recordings, which include both accents. Every transcript segment names its speaker and start time. A Whisper base.en transcription check found a mean word error rate of 2.9% (worst file 5.9%) against the scripts (eSpeak NG: 7.2%); this catches gross synthesis faults only. The audio is still synthetic and has had no human listening review. Earlier eSpeak NG files stay bundled so answers to earlier exercise versions reopen with the recording they used. [listening-voices-manifest.json](content/listening-voices-manifest.json) records voices, settings, checksums and timings; large masters and local authoring work are excluded from Git.

Materials were authored with AI assistance and remain `AI_DRAFT_MACHINE_VALIDATED`. Structural, checksum, exact-key and version-preservation checks do not establish human editorial acceptance, semantic independence or educational effectiveness. Expert content review, expert AI-quality acceptance and student testing are pending.

Exam mode assembles papers from unseen items: SAT modules follow the Digital SAT lengths and clocks, with a second module chosen from the first module's raw result by a simple practice rule, not the official adaptive design. Papers report raw counts and time only.

The deterministic checker owns closed-answer results. Writing/Speaking receive practice feedback without calibrated SAT scores, IELTS bands or pronunciation assessment. Optional models can make mistakes; prepared material remains useful without them.

StylishSAT is an independent project, unaffiliated with the exam organizations. SAT and IELTS names belong to their respective owners. No official exam bank/recording is bundled. See [third-party notices](../THIRD_PARTY_NOTICES.md).
