package com.tomilov.stylishsat.ui

import android.content.ClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.tomilov.stylishsat.StudyDraft
import com.tomilov.stylishsat.data.*
import com.tomilov.stylishsat.domain.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test

/** Library, progress, notebook, saved work and revisions on the real screens. */
class BrowseUiDeviceTest : StudyUiTest() {
    private val sat = Settings(Exam.SAT, Language.EN, onboarded = true, reduceMotion = true)
    private val ielts = sat.copy(exam = Exam.IELTS)
    private val list get() = compose.onAllNodes(hasScrollToNodeAction()).onFirst()
    private val field get() = compose.onNode(hasSetTextAction())

    private fun reach(label: String) { list.performScrollToNode(hasText(label)); compose.waitForIdle() }
    private fun reachAndTap(label: String) { reach(label); tap(label) }
    private fun part(label: String) = compose.onAllNodes(hasText(label, substring = true, ignoreCase = true)).onFirst()
    /** Presses a control inside a sideways list, which a test cannot scroll into view together with the page around it. */
    private fun press(target: SemanticsMatcher) { compose.onNode(target).performSemanticsAction(SemanticsActions.OnClick); compose.waitForIdle() }
    private fun arrives(label: String) = compose.waitUntil(30_000) { compose.onAllNodesWithText(label, substring = true).fetchSemanticsNodes().isNotEmpty() }
    private suspend fun pack(db: StudyDatabase) = ContentRepository(compose.activity.application, db).initialize()
    private suspend fun put(db: StudyDatabase, attempt: Attempt) =
        db.dao().put(StoredRecord("attempt:${attempt.id}", "attempt", attempt.exam.name, storageJson.encodeToString(attempt)))
    private suspend fun put(db: StudyDatabase, draft: StudyDraft) =
        db.dao().put(StoredRecord("draft:${draft.key}", "draft", draft.exam.name, storageJson.encodeToString(draft)))
    private suspend fun put(db: StudyDatabase, revision: WritingRevision) =
        db.dao().put(StoredRecord("revision:${revision.id}", "revision", revision.exam.name, storageJson.encodeToString(revision)))

    private fun answer(item: Exercise, id: String, text: String, correct: Boolean?, day: Long = 20_000) = Attempt(id, item.id, item.version, item.exam, item.skillId,
        text, correct, day * 86_400_000, elapsedSeconds = 40, localDateEpochDay = day, workId = "work-$id", familyId = item.familyId, sourceId = item.sourceId)
    private fun ContentPack.practice(skill: String) = exercises.filter { it.skillId == skill && it.split == ContentSplit.PRACTICE }

    @Test fun aSearchOpensTheLessonThatExplainsTheRuleAndReturnsToItsResults() {
        open(sat)
        tap("Library")
        field.performTextInput("semicolon comma")
        reachAndTap("Find the sentence skeleton")
        part("lesson 1 of 3").assertIsDisplayed()
        described("Back").performClick()
        field.assertTextContains("semicolon comma")
        list.performScrollToNode(hasSetTextAction())
        described("Clear").performClick()
        reach("Algebra")
    }

    @Test fun lessonsLeadToTheNextOneAndRememberWhichWereRead() {
        open(sat, size = DpSize(360.dp, 640.dp))
        tap("Library")
        reachAndTap("Algebra")
        tap("Translate, solve, check", scroll = true)
        assertTrue(settings.flow.value.readLessons.isEmpty())
        tap("Build a line from two points", scroll = true)
        part("lesson 2 of 3").assertIsDisplayed()
        saved()
        assertTrue("lesson_sat_algebra" in settings.flow.value.readLessons)
        assertTrue(state.attempts.isEmpty())
        // The next lesson replaced the first one, so one step back is the skill page.
        described("Back").performClick()
        compose.onAllNodes(hasStateDescription("Read")).onFirst().assertExists()
        text("Practise this skill").assertIsDisplayed()
    }

    @Test fun tappingTheOpenTabClosesNestedPagesOrReturnsToTheTop() {
        open(sat)
        tap("Library")
        reachAndTap("Geometry and Trigonometry")
        described("Back").assertExists()
        tap("Library")
        compose.onAllNodesWithContentDescription("Back").assertCountEquals(0)
        // The list is back at the place it was left; one more tap goes to its top.
        text("Geometry and Trigonometry").assertIsDisplayed()
        tap("Library")
        field.assertIsDisplayed()
        tap("Progress")
        reach("Geometry and Trigonometry")
        tap("Progress")
        compose.waitUntil(30_000) { compose.onAllNodesWithText("Progress").fetchSemanticsNodes().size == 2 }
        part("independent accuracy").assertIsDisplayed()
    }

    @Test fun theLibraryKeepsItsPlaceBehindASkill() {
        open(sat, size = DpSize(360.dp, 560.dp))
        tap("Library")
        reach("Geometry and Trigonometry")
        val before = text("Geometry and Trigonometry").getUnclippedBoundsInRoot().top
        tap("Geometry and Trigonometry")
        described("Back").performClick()
        compose.waitForIdle()
        assertEquals(before.value, text("Geometry and Trigonometry").getUnclippedBoundsInRoot().top.value, 1f)
    }

    @Test fun aFinishedSectionOpensAgainFromItsCard() {
        open(ielts)
        val section = Sections.of(state.pack!!, Exam.IELTS, ContentSplit.PRACTICE, "ielts_reading").first()
        compose.runOnUiThread { vm.sittings.startSection(section.skillId, section.sourceId, false) }
        saved()
        val run = state.paper!!
        compose.runOnUiThread {
            vm.sittings.paperAnswer(run.id, section.exercises.first().versionKey, section.exercises.first().acceptedAnswers.first())
            vm.sittings.submitPaperPart(run.id, run.part!!.id)
        }
        saved()
        tap("Library")
        reachAndTap("Reading")
        val result = hasText("Last result: 1 of ${section.exercises.size}", substring = true)
        list.performScrollToNode(result)
        compose.onAllNodes(result).onFirst().performClick()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        part("1/${section.exercises.size}").assertExists()
        assertEquals(1, state.papers.size)
    }

    @Test fun answerFiltersAndSearchKeepOnlyWhatMatches() {
        open(sat, seed = { db ->
            val items = pack(db).practice("sat_algebra")
            (1..12).forEach { put(db, answer(items[it], "right$it", "fine $it", true, 20_000L + it)) }
            put(db, answer(items[13], "wrong", "x = 3", false))
            put(db, answer(items[14], "skipped", "", null).copy(errorType = "SKIPPED"))
        })
        tap("Progress")
        reachAndTap("Wrong")
        reach("x = 3")
        compose.onNode(hasText("x = 3") and hasStateDescription("Not correct")).assertExists()
        absent("fine 12")
        reachAndTap("All")
        list.performScrollToNode(hasSetTextAction())
        field.performTextInput("FINE 7")
        reach("fine 7")
        absent("fine 8")
        absent("x = 3")
    }

    @Test fun theNotebookFiltersQueuesWhatIsShownAndTakesItOutAgain() {
        open(sat, seed = { db ->
            val pack = pack(db)
            pack.practice("sat_algebra").take(3).forEachIndexed { index, item -> put(db, answer(item, "a$index", "algebra $index", false, 20_010L + index)) }
            put(db, answer(pack.practice("sat_geometry").first(), "g", "geometry", false))
        })
        tap("Progress")
        reachAndTap("Mistake notebook")
        tap("Queue all shown: 4")
        fun queued() = state.notebook.values.mapNotNull { it.queuedExerciseId }
        assertEquals(4, queued().toSet().size)
        text("4 follow-ups queued").assertExists()
        tap("Undo")
        assertTrue(queued().isEmpty())
        tap("All skills")
        tap("Geometry and Trigonometry, 1")
        absent("You: algebra 2")
        tap("Queue all shown: 1")
        compose.runOnUiThread { state.notice?.let(vm::dismissNotice) }
        assertEquals(listOf("g"), state.notebook.values.filter { it.queuedExerciseId != null }.map { it.attemptId })
        reachAndTap("You: geometry")
        tap("Remove from queue", scroll = true)
        assertTrue(queued().isEmpty())
        text("Queue a similar question").assertExists()
        assertEquals(4, state.attempts.size)
    }

    @Test fun aNotebookRowShowsTheArchivedQuestionThatWasAnswered() {
        open(sat, seed = { db ->
            val pack = pack(db)
            val old = pack.practice("sat_algebra").first().copy(version = 900, prompt = "What did the archived question ask?")
            db.dao().insertPack(StoredPack(pack.id, 1, storageJson.encodeToString(pack.copy(version = 1, exercises = listOf(old)))))
            put(db, answer(old, "old", "4", false))
        })
        tap("Progress")
        reachAndTap("Mistake notebook")
        arrives("What did the archived question ask?")
    }

    @Test fun aDraftTakenOffTheListKeepsItsTextAndCanComeBack() {
        open(ielts, seed = { db ->
            val item = pack(db).practice("ielts_writing").first()
            put(db, StudyDraft(Exam.IELTS, item.id, item.version, "Half an essay", "draft-work", 90, updatedAt = 5))
        })
        fun draft() = state.drafts.values.single()
        val before = draft()
        press(hasContentDescription("Remove from list"))
        absent("Half an essay")
        saved()
        val stored = runBlocking { db.dao().records() }.single { it.kind == "draft" }
        assertEquals(before, storageJson.decodeFromString<StudyDraft>(stored.payload).also { assertNotNull(it.dismissedAt) }.copy(dismissedAt = null))
        tap("Undo")
        text("Half an essay").assertExists()
        assertEquals(before, draft())
        press(hasContentDescription("Remove from list"))
        // The way back stays after the message has gone.
        tap("Progress")
        reachAndTap("Return removed drafts to Today: 1")
        assertEquals(before, draft())
    }

    @Test fun continuingADraftAsksBeforeItEndsTheOpenRound() {
        open(sat, seed = { db ->
            val item = pack(db).practice("sat_algebra").first { it.type == ExerciseType.NUMERIC }
            put(db, StudyDraft(Exam.SAT, item.id, item.version, "12", "draft-work", 90, updatedAt = 5))
        })
        compose.runOnUiThread { vm.startSession(ContentSplit.PRACTICE, "sat_geometry") }
        saved()
        val round = state.session!!.id
        press(hasText("Continue") and hasAnySibling(hasText("12")))
        text("Switch activities?").assertIsDisplayed()
        assertEquals(round, state.session!!.id)
        tap("Save and switch")
        compose.waitUntil(30_000) { state.session?.workId == "draft-work" }
        assertEquals("12", state.session!!.draft)
        described("Close").assertExists()
    }

    @Test fun aDraftInsideAnOpenSectionWaitsForIt() {
        open(ielts, seed = { db ->
            val item = Sections.of(pack(db), Exam.IELTS, ContentSplit.PRACTICE, "ielts_reading").first().exercises.first()
            put(db, StudyDraft(Exam.IELTS, item.id, item.version, "kept words", "draft-work", 90, updatedAt = 5))
        })
        val section = Sections.of(state.pack!!, Exam.IELTS, ContentSplit.PRACTICE, "ielts_reading").first()
        compose.runOnUiThread { vm.sittings.startSection(section.skillId, section.sourceId, false) }
        saved()
        text("Part of an open section. Finish it first.").assertExists()
        compose.onNode(hasText("Continue") and hasAnySibling(hasText("kept words"))).assertIsNotEnabled()
        assertNull(state.error)
    }

    private suspend fun essay(db: StudyDatabase, version: Int? = null) {
        val item = pack(db).practice("ielts_writing").first()
        val first = WritingRevision(Exam.IELTS, item.id, version ?: item.version, "essay-work", 1, "First text.", createdAt = 1)
        put(db, first)
        put(db, first.copy(number = 2, saved = false, text = "First text, now longer.", updatedAt = 2))
    }

    @Test fun undoingARevisionAsksFirstAndLeavesNothingInProgress() {
        open(ielts, seed = { essay(it) })
        part("Version 2, 4 words").performScrollTo().performClick()
        tap("Undo all changes", scroll = true)
        tap("Keep editing")
        assertEquals("First text, now longer.", state.revisions.getValue("essay-work#2").text)
        tap("Undo all changes", scroll = true)
        tap("Undo changes")
        compose.waitUntil(30_000) { state.revisions.getValue("essay-work#2").text == "First text." }
        assertEquals("First text.", state.revisions.getValue("essay-work#1").text)
        described("Close").performClick()
        compose.waitForIdle()
        compose.onNode(hasText("Revisions in progress", ignoreCase = true)).assertDoesNotExist()
    }

    @Test fun aComparisonStaysOpenWhenThePhoneIsTurnedAndStartsFreshAfterClosing() {
        open(ielts, size = DpSize(400.dp, 800.dp), seed = { db ->
            val item = pack(db).practice("ielts_writing").first()
            listOf("First text.", "First text, now longer.", "Something else entirely.", "Something else entirely again.").forEachIndexed { index, text ->
                put(db, WritingRevision(Exam.IELTS, item.id, item.version, "essay-work", index + 1, text, saved = index < 3, createdAt = index + 1L))
            }
        })
        // The counts of the chosen pair stand only on the comparison itself.
        part("Version 4, 4 words").performScrollTo().performClick()
        tap("Compare")
        compose.onAllNodesWithText("V2").onLast().performClick()
        compose.waitForIdle()
        text("2 → 4").assertExists()
        for (size in listOf(DpSize(800.dp, 360.dp), DpSize(400.dp, 800.dp))) {
            turn(size)
            text("2 → 4").assertExists()
        }
        described("Close").performClick()
        compose.waitForIdle()
        part("Version 4, 4 words").performScrollTo().performClick()
        text("Undo all changes").assertExists()
        absent("2 → 4")
    }

    @Test fun aRevisionWhoseTaskIsGoneSaysSoAndStaysEditable() {
        open(ielts, seed = { essay(it, version = 900) })
        part("Version 2, 4 words").performScrollTo().performClick()
        arrives("This version of the task is no longer on this device.")
        field.performTextInput("Still mine. ")
        compose.waitUntil(30_000) { state.revisions.getValue("essay-work#2").text.contains("Still mine.") }
    }

    @Test fun theSummaryIsShownBeforeItIsCopied() {
        open(sat, seed = { db -> put(db, answer(pack(db).practice("sat_algebra").first(), "one", "private answer", true)) })
        tap("Progress")
        reachAndTap("Share summary")
        tap("All time")
        part("Training counts, not an official score.").assertExists()
        tap("Copy", scroll = true)
        text("Copied").assertExists()
        var copied = ""
        compose.runOnUiThread { copied = compose.activity.getSystemService(ClipboardManager::class.java).primaryClip!!.getItemAt(0).text.toString() }
        assertTrue(copied, copied.startsWith("StylishSAT, SAT") && "Algebra: 1 of 1" in copied)
        assertFalse("private" in copied)
        text(copied).assertExists()
    }

    @Test fun aPhraseIsFoundOnlyOnceItIsCollected() {
        open(sat.copy(exam = Exam.FREE_ROAM))
        val scene = state.history.curriculum!!.book.scenes.first()
        tap("Explore")
        field.performTextInput(scene.phrase)
        part("Nothing found.").assertExists()
        absent(scene.title.en)
        field.performTextReplacement(scene.title.en.uppercase())
        text(scene.title.en).assertExists()
    }

    private fun tab(label: String) = compose.onNode(hasText(label) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).getUnclippedBoundsInRoot()

    @Test fun wideAndShortWindowsKeepTheTabsAtTheSide() {
        open(sat, size = DpSize(1280.dp, 800.dp))
        for (size in listOf(DpSize(1280.dp, 800.dp), DpSize(800.dp, 360.dp))) {
            show(size = size)
            compose.waitForIdle()
            assertEquals(tab("Today").left.value, tab("Library").left.value, 1f)
            assertTrue(tab("Library").top >= tab("Today").bottom)
        }
        show(size = DpSize(400.dp, 800.dp))
        compose.waitForIdle()
        assertEquals(tab("Today").top.value, tab("Library").top.value, 1f)
        assertTrue(tab("Library").left >= tab("Today").right)
    }

    private fun fits(label: String) {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onAllNodesWithText(label, useUnmergedTree = true).onFirst().performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        // hasVisualOverflow also compares the offered width with the used one, which differ for a short label.
        assertFalse(label, layout.didOverflowHeight || (0 until layout.lineCount).any(layout::isLineEllipsized))
    }

    @Test fun russianLabelsAreNotCutOnANarrowPhone() {
        val phone = DpSize(360.dp, 740.dp)
        open(sat.copy(language = Language.RU), size = phone)
        for (scale in listOf(1f, 1.3f, 2f)) {
            show(scale = scale, size = phone)
            compose.waitForIdle()
            listOf("Сегодня", "Библиотека", "Экзамен", "Прогресс").forEach(::fits)
            tap("Прогресс")
            reachAndTap("Тетрадь ошибок")
            reach("Разобраны")
            listOf("Открытые", "Разобраны", "Все").forEach(::fits)
            described("Назад").performClick()
        }
    }

    @Test fun screensHaveHeadingsAndTabsFormOneGroup() {
        open(sat)
        tap("Progress")
        compose.onNode(hasText("Progress") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).assertExists()
        assertTrue(compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup)).fetchSemanticsNodes().isNotEmpty())
        reach("SKILLS")
        compose.onNode(hasText("SKILLS") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).assertExists()
    }
}
