package com.tomilov.stylishsat

import androidx.room.withTransaction
import com.tomilov.stylishsat.data.*
import com.tomilov.stylishsat.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import java.util.UUID

/** One owner of paper transitions, including per-part timing, held-out selection and atomic results. */
class PaperSessions internal constructor(
    private val mutableState: MutableStateFlow<StudyUiState>,
    private val database: StudyDatabase,
    private val writer: StudyWriter,
    private val now: () -> Long,
    private val today: () -> Long,
    private val finishForNow: () -> Boolean,
    private val refreshCourse: (Exam) -> Unit,
) {
    private val savedParts = mutableSetOf<String>()

    /** The first write after loading also splits legacy inline parts. A separate parts row and
     * the lightweight paper must commit in the same transaction before any clock-only update. */
    private fun savePaper(run: PaperRun) {
        val partsChanged = savedParts.add(run.id) || mutableState.value.papers[run.id]?.parts !== run.parts
        mutableState.update { it.copy(papers = it.papers + (run.id to run)) }
        writer.enqueue(if (partsChanged) null else "paper:${run.id}:${run.partIndex}") {
            val light = withContext(Dispatchers.Default) { storageJson.encodeToString(run.copy(parts = emptyList())) }
            val parts = if (partsChanged) withContext(Dispatchers.Default) { storageJson.encodeToString(PaperPartsRecord(run.id, run.parts)) } else null
            database.withTransaction {
                parts?.let { database.dao().put(StoredRecord("paper_parts:${run.id}", "paper_parts", run.exam.name, it)) }
                database.dao().put(StoredRecord("paper:${run.id}", "paper", run.exam.name, light))
            }
        }
    }

    /** Opens every question for one passage or recording. Returns the run id, or null if it could not start. */
    fun startSection(skillId: String, sourceId: String, strict: Boolean): String? {
        var s = mutableState.value
        if (s.loading || s.exam != LearningMode.IELTS) return null
        val pack = s.pack ?: return null
        if (s.paper != null) {
            mutableState.update { it.copy(error = if (it.language == Language.RU)
                "Сначала завершите открытую секцию или экзамен. Ответы в ней сохранены."
                else "Finish the open section or exam first. Its answers are saved.") }
            return null
        }
        if (s.session?.let { !it.finished } == true) {
            if (!finishForNow()) return null
            s = mutableState.value
        }
        val section = Sections.of(pack, s.exam, skillId = skillId).firstOrNull { it.sourceId == sourceId } ?: return null
        val part = PaperPart(section.sourceId, section.title, section.exercises,
            timeLimitSeconds = if (strict) Sections.strictSeconds(section) else null,
            transferSeconds = if (strict && section.listening) Sections.LISTENING_CHECK_SECONDS else 0)
        val run = PaperRun(UUID.randomUUID().toString(), s.exam, PaperKind.SECTION, strict, listOf(part), startedAt = now(),
            sourceSkillId = skillId, sourceId = sourceId)
        savePaper(run)
        return run.id
    }

    /** Starts an uncalibrated exam paper. SAT second modules are built later from the first module's raw result. */
    fun startExam(kind: PaperKind, satSections: List<ExamPapers.SatSection> = ExamPapers.SatSection.entries): String? {
        var s = mutableState.value
        if (s.loading || kind == PaperKind.SECTION || (kind == PaperKind.SAT && satSections.isEmpty())) return null
        val pack = s.pack ?: return null
        val exam = if (kind == PaperKind.SAT) Exam.SAT else Exam.IELTS
        if (s.exam != exam) return null
        if (s.paper != null) {
            mutableState.update { it.copy(error = if (it.language == Language.RU)
                "Сначала завершите открытую секцию или экзамен. Ответы в ней сохранены."
                else "Finish the open section or exam first. Its answers are saved.") }
            return null
        }
        if (s.session?.let { !it.finished } == true) {
            if (!finishForNow()) return null
            s = mutableState.value
        }
        val built = ExamPapers.open(kind, satSections, pack, s.attempts, s.exposure)
        if (built.parts.isEmpty()) {
            mutableState.update { it.copy(error = if (it.language == Language.RU) "Для этой части не осталось новых заданий." else "No unseen items remain for this paper.") }
            return null
        }
        val run = PaperRun(UUID.randomUUID().toString(), exam, kind, strict = true, parts = built.parts, startedAt = now(),
            plannedStages = built.planned, skippedStages = built.skipped)
        savePaper(run)
        return run.id
    }

    /** Moves within a one-at-a-time module; leaving the review page on the way. */
    fun paperGo(runId: String, index: Int) {
        val run = livePaper(runId) ?: return
        val part = run.part ?: return
        val target = index.coerceIn(0, (part.exercises.size - 1).coerceAtLeast(0))
        if (run.itemIndex != target || run.reviewing) savePaper(run.copy(itemIndex = target, reviewing = false))
    }

    fun paperFlag(runId: String, versionKey: String) {
        val run = livePaper(runId) ?: return
        if (run.part?.exercises?.none { it.versionKey == versionKey } != false) return
        savePaper(run.copy(flagged = if (versionKey in run.flagged) run.flagged - versionKey else run.flagged + versionKey))
    }

    fun paperReview(runId: String, open: Boolean) {
        val run = livePaper(runId) ?: return
        if (run.reviewing != open) savePaper(run.copy(reviewing = open))
    }

    /** Ends a break early or after its clock; the next module starts with its own clock. */
    fun endBreak(runId: String) = change(runId) { endBreak() }

    /** Remembers which passage or recording of a sheet is open, for reopening it and for the time spent on it. */
    fun paperOpenSource(runId: String, sourceId: String) = change(runId) { openSource(sourceId) }

    /** Call when the learner starts a recording: its questions open. The end of a recording moves nobody. */
    fun paperStartRecording(runId: String, path: String) = change(runId) { startRecording(path) }

    private fun livePaper(runId: String): PaperRun? = mutableState.value.papers[runId]?.takeIf { it.active && it.exam == mutableState.value.exam && !mutableState.value.loading }

    /** Applies one transition from the learning module; an unchanged sitting is not written again. */
    private fun change(runId: String, transition: PaperRun.() -> PaperRun) {
        val run = livePaper(runId) ?: return
        val next = run.transition()
        if (next !== run) savePaper(next)
    }

    fun paperAnswer(runId: String, versionKey: String, text: String) {
        val run = livePaper(runId) ?: return
        val part = run.part ?: return
        if (run.phase == PaperPhase.FINISHED || part.exercises.none { it.versionKey == versionKey } || run.answers[versionKey].orEmpty() == text) return
        savePaper(run.copy(answers = run.answers + (versionKey to text)))
    }

    fun paperTick(runId: String, partId: String) = change(runId) { tick(partId, now()) }

    /** Keep working after the clock. The extra time is recorded; the answers remain ordinary evidence. */
    fun paperOvertime(runId: String) = change(runId) { workOvertime() }

    /** One playback position per recording. [playing] marks a report from a clip that is still running, which practice saves less often. */
    fun paperAudio(runId: String, path: String, positionMs: Long, completed: Boolean, playing: Boolean = false) =
        change(runId) { heard(path, positionMs, completed, playing) }

    /** Marks the named part, saves one attempt per question and moves on; the last part finishes the sitting. */
    fun submitPaperPart(runId: String, partId: String) {
        val s = mutableState.value
        val run = livePaper(runId) ?: return
        val time = now()
        val (next, attempts) = run.submit(partId, s.pack ?: return, s.attempts, s.exposure, time, today()) { UUID.randomUUID().toString() } ?: return
        // Questions marked for review in this part stay marked in the notebook after the sitting.
        val newMarks = run.part?.exercises.orEmpty().filter { it.versionKey in run.flagged }.map { ReviewMark("${run.id}:${it.versionKey}", run.exam, true, time) }
        mutableState.update { it.copy(history = it.history.plus(attempts), papers = it.papers + (next.id to next), marks = it.marks + newMarks.associateBy { mark -> mark.workId }) }
        writer.enqueue {
            val records = withContext(Dispatchers.Default) {
                attempts.map { StoredRecord("attempt:${it.id}", "attempt", run.exam.name, storageJson.encodeToString(it)) } +
                    StoredRecord("paper_parts:${next.id}", "paper_parts", run.exam.name, storageJson.encodeToString(PaperPartsRecord(next.id, next.parts))) +
                    StoredRecord("paper:${next.id}", "paper", run.exam.name, storageJson.encodeToString(next.copy(parts = emptyList()))) +
                    newMarks.map { StoredRecord("mark:${it.workId}", "mark", run.exam.name, storageJson.encodeToString(it)) }
            }
            database.withTransaction { records.forEach { database.dao().put(it) } }
        }
        if (next.finished) refreshCourse(run.exam)
    }

    /** Leaves an unsubmitted sitting without marking it. Its typed answers stay in the saved record. */
    fun abandonPaper(runId: String) {
        val run = livePaper(runId) ?: return
        savePaper(run.abandon())
        if (run.submittedParts.isNotEmpty()) refreshCourse(run.exam)
    }

    fun paperEliminate(runId: String, versionKey: String, option: String) {
        val run = livePaper(runId) ?: return
        val current = run.eliminated[versionKey].orEmpty()
        savePaper(run.copy(eliminated = run.eliminated + (versionKey to if (option in current) current - option else current + option)))
    }

    fun paperHighlight(runId: String, passageKey: String, sentence: Int) {
        val run = livePaper(runId) ?: return
        val current = run.highlights[passageKey].orEmpty()
        savePaper(run.copy(highlights = run.highlights + (passageKey to if (sentence in current) current - sentence else current + sentence)))
    }

    fun paperNote(runId: String, versionKey: String, text: String) {
        val run = livePaper(runId) ?: return
        if (run.notes[versionKey].orEmpty() != text) savePaper(run.copy(notes = run.notes + (versionKey to text)))
    }
}
