package com.tomilov.stylishsat.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType
import kotlinx.coroutines.CancellationException

/** Every wrong or skipped answer for the selected exam, each reopening the exact version that was answered. */
@Composable
fun NotebookScreen(s: StudyUiState, vm: StudyViewModel, openAttempt: (String, List<String>) -> Unit, practise: () -> Unit, close: () -> Unit) {
    val l = s.language
    val c = Study.colors
    var statusValue by rememberSaveable(s.exam) { mutableStateOf(NotebookStatus.OPEN) }
    var skillValue by rememberSaveable(s.exam) { mutableStateOf<String?>(null) }
    var causeValue by rememberSaveable(s.exam) { mutableStateOf<MistakeCause?>(null) }
    var withoutNoteValue by rememberSaveable(s.exam) { mutableStateOf(false) }
    val filter = NotebookFilter(statusValue, skillValue, causeValue, withoutNoteValue)
    val marked = remember(s.marks) { s.marks.values.filter { it.marked }.map { it.workId }.toSet() }
    val mistakes = remember(s.attempts, s.exam, marked) { Notebook.mistakes(s.attempts, s.exam, marked) }
    val shown = remember(mistakes, s.notebook, filter) { Notebook.filter(mistakes, s.notebook, filter) }
    fun count(change: NotebookFilter) = Notebook.filter(mistakes, s.notebook, change).size
    val pending = remember(s.notebook, s.attempts, s.exam) { Notebook.pending(s.notebook.values, s.attempts, s.exam).map { it.attemptId }.toSet() }
    val questions = rememberQuestions(s, vm, mistakes)
    val queueable = shown.filter { s.notebook[it.id].let { entry -> entry?.resolved != true && entry?.queuedExerciseId == null } && questions(it) != null }
    Column(Modifier.fillMaxSize().background(c.paper).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            GlyphButton(Glyph.ArrowLeft, l.label("Back", "Назад"), close)
            Text(l.label("Mistake notebook", "Тетрадь ошибок"), Modifier.weight(1f).padding(horizontal = 6.dp).semantics { heading() }, style = StudyType.Title, color = c.ink)
        }
        PageList(rememberLazyListState(), Modifier.weight(1f), bottom = 24.dp, spacing = 10.dp) {
            item(key = "about") {
                Text(l.label("Wrong, skipped and marked answers reopen the exact question you saw: prompt, your answer, key and explanation. Write why it went wrong, then queue a similar new question.",
                    "Неверные, пропущенные и отмеченные ответы открывают то же задание, что вы видели: вопрос, ваш ответ, ключ и объяснение. Запишите, почему ошиблись, и поставьте в очередь похожее новое задание."),
                    style = StudyType.Small, color = c.inkSoft)
            }
            if (pending.isNotEmpty()) item(key = "queue") {
                Block(color = c.sunken) {
                    Text(l.plural(pending.size, "follow-up queued", "follow-ups queued", "задание в очереди", "задания в очереди", "заданий в очереди"), style = StudyType.Title, color = c.ink)
                    Text(l.label("New questions like the ones you missed.", "Новые задания, похожие на те, где были ошибки."), style = StudyType.Small, color = c.ink)
                    StudyButton(l.label("Practise queued", "Решить очередь"), practise, Modifier.fillMaxWidth(), tone = Tone.Ink, compact = true, arrow = true)
                }
            }
            item(key = "status") {
                Segmented(listOf(NotebookStatus.OPEN to l.label("Open", "Открытые"), NotebookStatus.RESOLVED to l.label("Resolved", "Разобраны"), NotebookStatus.ALL to l.label("All", "Все")),
                    statusValue, { statusValue = it }, Modifier.fillMaxWidth(), fill = true)
            }
            if (mistakes.isNotEmpty()) item(key = "filters") {
                val skills = s.pack?.skills.orEmpty().map { it.id to count(filter.copy(skillId = it.id)) }.filter { it.second > 0 || it.first == skillValue }
                val causes = MistakeCause.entries.map { it to count(filter.copy(cause = it)) }.filter { it.second > 0 || it.first == causeValue }
                ChipRow {
                    if (skills.size > 1 || skillValue != null) MenuChip(l.label("All skills", "Все навыки"), skills.map { (id, size) -> id to "${skillTitle(s, id)}, $size" }, skillValue) { skillValue = it }
                    if (causes.isNotEmpty()) MenuChip(l.label("Any reason", "Любая причина"), causes.map { (cause, size) -> cause to "${causeLabel(cause, l)}, $size" }, causeValue) { causeValue = it }
                    val open = count(filter.copy(withoutNote = true))
                    ChoiceChip(l.label("No note yet, $open", "Без заметки, $open"), withoutNoteValue, role = Role.Checkbox) { withoutNoteValue = !withoutNoteValue }
                }
            }
            if (queueable.isNotEmpty()) item(key = "queueAll") {
                StudyButton(l.label("Queue all shown: ${queueable.size}", "Все показанные в очередь: ${queueable.size}"), {
                    val queued = vm.review.queueFollowUps(queueable.mapNotNull { attempt -> questions(attempt)?.let { attempt.id to it } }.toMap())
                    val left = queueable.size - queued.size
                    vm.notify((if (queued.isEmpty()) "" else "Queued ${queued.size}. ") + if (left > 0) "No new question for $left." else "",
                        (if (queued.isEmpty()) "" else "В очередь добавлено: ${queued.size}. ") + if (left > 0) "Без нового задания: $left." else "",
                        l.label("Undo", "Отменить").takeIf { queued.isNotEmpty() }) { queued.forEach(vm.review::removeFromQueue) }
                }, Modifier.fillMaxWidth(), tone = Tone.Quiet, compact = true, glyph = Glyph.Plus)
            }
            if (shown.isEmpty()) item(key = "empty") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(when {
                        mistakes.isEmpty() -> l.label("No wrong or skipped answers yet.", "Пока нет неверных или пропущенных ответов.")
                        filter.narrowed -> l.label("Nothing matches these filters.", "По этим фильтрам ничего нет.")
                        else -> l.label("Nothing in this view.", "Здесь пока пусто.")
                    }, style = StudyType.Body, color = c.inkSoft)
                    if (filter.narrowed) StudyButton(l.label("Clear filters", "Сбросить фильтры"), { skillValue = null; causeValue = null; withoutNoteValue = false }, tone = Tone.Quiet, compact = true)
                }
            }
            items(shown, key = { it.id }) { attempt ->
                val entry = s.notebook[attempt.id]
                Column(Modifier.animateItem().fillMaxWidth().tapSurface(RoundedCornerShape(18.dp), c.raised) { openAttempt(attempt.id, shown.map { it.id }) }.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Meta(listOfNotNull(skillTitle(s, attempt.skillId), shortDate(StudyRhythm.day(attempt, java.time.ZoneId.systemDefault()), l),
                        if (attempt.errorType == "SKIPPED") l.label("skipped", "пропуск") else null,
                        if (attempt.workId in marked) l.label("marked", "отмечено") else null,
                        entry?.cause?.let { causeLabel(it, l) }).joinToString(", "))
                    questions(attempt)?.let { Text(it.prompt.studyText(), style = StudyType.Small, color = c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                    Text(l.label("You: ", "Вы: ") + attempt.answer.studyText().ifBlank { "—" }, style = StudyType.Small.copy(fontSize = 13.sp),
                        color = if (attempt.correct == true) c.ink else c.bad, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val status = listOfNotNull(
                        if (entry?.note?.isNotBlank() == true) l.label("note written", "есть заметка") else null,
                        if (attempt.id in pending) l.label("follow-up queued", "в очереди") else if (entry?.queuedExerciseId != null) l.label("follow-up answered", "похожее задание пройдено") else null,
                        if (entry?.resolved == true) l.label("resolved", "разобрано") else null)
                    if (status.isNotEmpty()) Meta(status.joinToString(", "), color = c.ink)
                }
            }
        }
    }
}

private fun skillTitle(s: StudyUiState, id: String) = s.pack?.skills?.firstOrNull { it.id == id }?.title?.text(s.language) ?: id

/** The version each mistake answered. Archived packages are read once, and only when the current one no longer holds them all. */
@Composable
private fun rememberQuestions(s: StudyUiState, vm: StudyViewModel, mistakes: List<Attempt>): (Attempt) -> Exercise? {
    fun index(exercises: List<Exercise>) = exercises.filter { it.exam == s.exam }.associateBy { it.id to it.version }
    val current = remember(s.pack, s.exam) { index(s.pack?.exercises.orEmpty()) }
    val complete = remember(current, mistakes) { mistakes.all { (it.exerciseId to it.exerciseVersion) in current } }
    val archived by produceState(emptyMap<Pair<String, Int>, Exercise>(), complete, s.exam) {
        if (!complete) value = try { index(vm.contentRepository.allExercises()) } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { emptyMap() }
    }
    return { attempt -> (attempt.exerciseId to attempt.exerciseVersion).let { current[it] ?: archived[it] } }
}

fun causeLabel(cause: MistakeCause, l: Language): String = when (cause) {
    MistakeCause.MISREAD_QUESTION -> l.label("Misread the question", "Неверно понял вопрос")
    MistakeCause.MISSED_EVIDENCE -> l.label("Missed the evidence", "Упустил подтверждение")
    MistakeCause.RULE_OR_CONCEPT -> l.label("Rule or concept", "Правило или понятие")
    MistakeCause.CALCULATION_OR_SLIP -> l.label("Calculation or slip", "Вычисление или описка")
    MistakeCause.ANSWER_FORM -> l.label("Answer form or limit", "Форма ответа или лимит")
    MistakeCause.TIME_PRESSURE -> l.label("Time pressure", "Нехватка времени")
    MistakeCause.GUESSED -> l.label("Guessed", "Угадывал")
}

/**
 * Reopen one saved answer against the exact version it answered. [ids] is the list the learner came from, kept as it was
 * when they opened it, so resolving a mistake does not shift the ones still ahead.
 */
@Composable
fun AttemptReviewScreen(s: StudyUiState, vm: StudyViewModel, attemptId: String, ids: List<String>, show: (String) -> Unit,
    openRevision: (String) -> Unit, close: () -> Unit) {
    val l = s.language
    val c = Study.colors
    val attempt = s.attempts.firstOrNull { it.id == attemptId }
    if (attempt == null) { LaunchedEffect(attemptId) { close() }; return }
    val saved = rememberSavedExercise(s, vm, attempt.exam, attempt.exerciseId, attempt.exerciseVersion)
    val exercise = (saved as? SavedExercise.Found)?.exercise
    val entry = s.notebook[attempt.id]
    val marked = attempt.workId?.let { s.marks[it]?.marked } == true
    val mistake = attempt.correct == false || attempt.errorType == "SKIPPED" || marked
    val index = ids.indexOf(attemptId)
    Column(Modifier.fillMaxSize().background(c.paper).statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            GlyphButton(Glyph.ArrowLeft, l.label("Back", "Назад"), close)
            Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                Text(s.pack?.skills?.firstOrNull { it.id == attempt.skillId }?.title?.text(l) ?: attempt.skillId, Modifier.semantics { heading() },
                    style = StudyType.Strong, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Meta(listOfNotNull(if (index >= 0 && ids.size > 1) l.label("${index + 1} of ${ids.size}", "${index + 1} из ${ids.size}") else null,
                    l.label("question v${attempt.exerciseVersion}", "задание v${attempt.exerciseVersion}")).joinToString(", "), maxLines = 1)
            }
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.contentWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Meta(listOfNotNull(when (attempt.correct) { true -> l.label("Correct", "Верно"); false -> l.label("Not correct", "Неверно"); null -> if (attempt.errorType == "SKIPPED") l.label("Skipped", "Пропущено") else l.label("Saved for review", "Сохранено для разбора") },
                    shortDate(StudyRhythm.day(attempt, java.time.ZoneId.systemDefault()), l), duration(attempt.elapsedSeconds, l),
                    if (attempt.hintsUsed > 0) l.label("with hint", "с подсказкой") else null,
                    if (attempt.isRepeat) l.label("repeat", "повтор") else null).joinToString(", "), color = if (attempt.correct == false) c.bad else c.ink)
                when (saved) {
                    is SavedExercise.Found -> {
                        SavedQuestion(saved.exercise, attempt, l)
                        saved.exercise.sampleAudioAssetPath?.let { ListeningPlayer(it, l, sample = true) }
                    }
                    SavedExercise.Loading -> Text(l.label("Loading the version you answered. A newer version never replaces its key.", "Загружается версия, на которую вы отвечали. Новая версия не подменяет её ключ."),
                        style = StudyType.Body, color = c.inkSoft)
                    SavedExercise.Missing -> {
                        Text(l.label("This version of the question is no longer on this device. Your answer and its result are kept.",
                            "Этой версии задания больше нет на устройстве. Ваш ответ и результат сохранены."), style = StudyType.Body, color = c.inkSoft)
                        RecordedReply(attempt, l)
                        if (attempt.answer.isNotBlank() || !attempt.hasRecording) AnswerPair(l.label("You", "Вы"), attempt.answer.studyText().ifBlank { l.label("(blank)", "(пусто)") }, wrong = attempt.correct?.not())
                    }
                }
                ScratchNote(s.scratchNote(attempt), l)
                if (exercise?.type == ExerciseType.WRITING && attempt.answer.isNotBlank())
                    StudyButton(l.label("Check and revise", "Проверить и доработать"), { openRevision(attempt.id) }, Modifier.fillMaxWidth(), tone = Tone.Quiet, compact = true, arrow = true)
                if (marked) StudyButton(l.label("Remove review flag", "Снять отметку о повторении"), { attempt.workId?.let(vm::toggleMark) },
                    Modifier.fillMaxWidth(), tone = Tone.Quiet, compact = true, glyph = Glyph.Bookmark)
                if (mistake) NotebookTools(s, vm, attempt, exercise, entry)
            }
        }
        if (index >= 0 && ids.size > 1) ReviewSteps(l, previous = ids.getOrNull(index - 1)?.let { { show(it) } }, next = ids.getOrNull(index + 1)?.let { { show(it) } },
            resolve = if (mistake && entry?.resolved != true) { { vm.review.resolveMistake(attempt.id, true); ids.getOrNull(index + 1)?.let(show) ?: close() } } else null)
    }
}

/** Moves along the list without going back to it. */
@Composable
private fun ReviewSteps(l: Language, previous: (() -> Unit)?, next: (() -> Unit)?, resolve: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().background(Study.colors.paper).padding(horizontal = 12.dp, vertical = 8.dp).navigationBarsPadding(),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        GlyphButton(Glyph.ArrowLeft, l.label("Previous answer", "Предыдущий ответ"), { previous?.invoke() }, enabled = previous != null)
        if (resolve != null) StudyButton(l.label("Resolved, next", "Разобрано, дальше"), resolve, Modifier.weight(1f), tone = Tone.Ink, compact = true)
        else Spacer(Modifier.weight(1f))
        GlyphButton(Glyph.ArrowRight, l.label("Next answer", "Следующий ответ"), { next?.invoke() }, enabled = next != null)
    }
}

@Composable
private fun NotebookTools(s: StudyUiState, vm: StudyViewModel, attempt: Attempt, exercise: Exercise?, entry: NotebookEntry?) {
    val l = s.language
    val c = Study.colors
    Hairline()
    SectionLabel(l.label("Why was it wrong?", "Почему ошибка?"))
    ChipRow {
        MistakeCause.entries.forEach { cause ->
            val on = entry?.cause == cause
            ChoiceChip(causeLabel(cause, l), on) { vm.review.notebookCause(attempt.id, if (on) null else cause) }
        }
    }
    key(attempt.id) {
        val note = rememberTextFieldState(entry?.note.orEmpty())
        LaunchedEffect(note) { snapshotFlow { note.text.toString() }.collect { vm.review.notebookNote(attempt.id, it) } }
        OutlinedTextField(state = note, modifier = Modifier.fillMaxWidth(), label = { Text(l.label("In your words: what went wrong, and what will you check next time?", "Своими словами: в чём ошибка и что проверить в следующий раз?")) },
            lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 3, maxHeightInLines = 8), shape = RoundedCornerShape(16.dp), colors = studyFieldColors())
    }
    val waiting = entry != null && Notebook.pending(listOf(entry), s.attempts, s.exam).isNotEmpty()
    entry?.queuedExerciseId?.let { id ->
        val version = entry.queuedExerciseVersion ?: s.pack?.exercises?.firstOrNull { it.id == id && it.exam == entry.exam }?.version ?: 1
        val queued = rememberSavedExercise(s, vm, entry.exam, id, version)
        MarginNote {
            Meta(if (entry.queuedFromFamily) l.label("Follow-up: same question family", "Похожее задание той же группы") else l.label("Follow-up: similar question in this skill", "Похожее задание на тот же навык"))
            when (queued) {
                is SavedExercise.Found -> Text(queued.exercise.prompt.studyText(), style = StudyType.Small, color = c.ink, maxLines = 3, overflow = TextOverflow.Ellipsis)
                SavedExercise.Missing -> Text(l.label("This question is no longer on this device.", "Этого задания больше нет на устройстве."), style = StudyType.Small, color = c.inkSoft)
                SavedExercise.Loading -> Unit
            }
            if (waiting) StudyButton(l.label("Remove from queue", "Убрать из очереди"), { vm.review.removeFromQueue(attempt.id) }, tone = Tone.Quiet, compact = true)
            else Meta(l.label("Answered", "Решено"), color = c.good)
        }
    }
    if (!waiting && exercise != null) StudyButton(if (entry?.queuedExerciseId == null) l.label("Queue a similar question", "Поставить в очередь похожее задание") else l.label("Queue one more", "Поставить в очередь ещё одно"),
        { vm.review.queueFollowUp(attempt.id, exercise) }, Modifier.fillMaxWidth(), tone = Tone.Ink, compact = true, glyph = Glyph.Plus)
    StudyButton(if (entry?.resolved == true) l.label("Reopen resolved question", "Вернуть задание в разбор") else l.label("Mark as resolved", "Отметить как разобранное"),
        { vm.review.resolveMistake(attempt.id, entry?.resolved != true) }, Modifier.fillMaxWidth(), tone = Tone.Quiet, compact = true, glyph = if (entry?.resolved == true) Glyph.Check else null)
    Text(l.label("Notes and follow-ups never change the saved result, the key or your skill level.", "Заметки и повторения не меняют сохранённый результат, ключ или уровень навыка."),
        style = StudyType.Small, color = c.inkSoft)
}
