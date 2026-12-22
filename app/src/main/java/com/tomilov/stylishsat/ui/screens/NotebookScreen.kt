package com.tomilov.stylishsat.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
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

private enum class NotebookFilter { Open, Resolved, All }

/** Every wrong or skipped answer for the selected exam, each reopening the exact version that was answered. */
@Composable
fun NotebookScreen(s: StudyUiState, vm: StudyViewModel, openAttempt: (String, List<String>) -> Unit, practise: () -> Unit, close: () -> Unit) {
    val l = s.language
    val c = Study.colors
    var filterValue by rememberSaveable(s.exam) { mutableStateOf(NotebookFilter.Open) }
    val marked = remember(s.marks) { s.marks.values.filter { it.marked }.map { it.workId }.toSet() }
    val mistakes = remember(s.attempts, s.exam, marked) { Notebook.mistakes(s.attempts, s.exam, marked) }
    val shown = mistakes.filter { attempt ->
        val resolved = s.notebook[attempt.id]?.resolved == true
        when (filterValue) { NotebookFilter.Open -> !resolved; NotebookFilter.Resolved -> resolved; NotebookFilter.All -> true }
    }
    val pending = remember(s.notebook, s.attempts, s.exam) { Notebook.pending(s.notebook.values, s.attempts, s.exam) }
    Column(Modifier.fillMaxSize().background(c.paper).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            GlyphButton(Glyph.ArrowLeft, l.label("Back", "Назад"), close)
            Text(l.label("Mistake notebook", "Тетрадь ошибок"), Modifier.weight(1f).padding(horizontal = 6.dp), style = StudyType.Title, color = c.ink)
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Text(l.label("Wrong, skipped and marked answers reopen the exact question you saw: prompt, your answer, key and explanation. Write why it went wrong, then queue a fresh question from the same family.",
                    "Неверные, пропущенные и отмеченные ответы открывают то же задание, что вы видели: вопрос, ваш ответ, ключ и объяснение. Запишите, почему ошиблись, и поставьте в очередь новое задание той же семьи."),
                    style = StudyType.Small, color = c.inkSoft)
            }
            if (pending.isNotEmpty()) item {
                Block(color = c.sunken) {
                    Text(l.label("${pending.size} follow-up(s) queued", "В очереди: ${pending.size}"), style = StudyType.Title, color = c.ink)
                    Text(l.label("Fresh questions chosen from the families you missed.", "Новые задания из семей, где были ошибки."), style = StudyType.Small, color = c.ink)
                    StudyButton(l.label("Practise queued", "Решить очередь"), practise, Modifier.fillMaxWidth(), tone = Tone.Ink, compact = true, arrow = true)
                }
            }
            item {
                Segmented(listOf(NotebookFilter.Open to l.label("Open", "Открытые"), NotebookFilter.Resolved to l.label("Resolved", "Разобранные"), NotebookFilter.All to l.label("All", "Все")),
                    filterValue, { filterValue = it }, Modifier.fillMaxWidth(), fill = true)
            }
            if (shown.isEmpty()) item {
                Text(if (mistakes.isEmpty()) l.label("No wrong or skipped answers yet.", "Пока нет неверных или пропущенных ответов.")
                    else l.label("Nothing in this view.", "Здесь пока пусто."), style = StudyType.Body, color = c.inkSoft)
            }
            items(shown, key = { it.id }) { attempt ->
                val entry = s.notebook[attempt.id]
                val skill = s.pack?.skills?.firstOrNull { it.id == attempt.skillId }?.title?.text(l) ?: attempt.skillId
                val prompt = s.pack?.exercises?.firstOrNull { it.id == attempt.exerciseId && it.version == attempt.exerciseVersion && it.exam == attempt.exam }?.prompt
                Column(Modifier.fillMaxWidth().tapSurface(RoundedCornerShape(18.dp), c.raised) { openAttempt(attempt.id, shown.map { it.id }) }.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Meta(listOfNotNull(skill, shortDate(StudyRhythm.day(attempt, java.time.ZoneId.systemDefault()), l),
                        if (attempt.errorType == "SKIPPED") l.label("skipped", "пропуск") else null,
                        if (attempt.workId in marked) l.label("marked", "отмечено") else null,
                        entry?.cause?.let { causeLabel(it, l) }).joinToString(", "))
                    prompt?.let { Text(it, style = StudyType.Small, color = c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                    Text(l.label("You: ", "Вы: ") + attempt.answer.studyText().ifBlank { "—" }, style = StudyType.Small.copy(fontSize = 13.sp),
                        color = if (attempt.correct == true) c.ink else c.bad, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val status = listOfNotNull(
                        if (entry?.note?.isNotBlank() == true) l.label("note written", "заметка") else null,
                        if (entry?.queuedExerciseId != null) l.label("follow-up queued", "в очереди") else null,
                        if (entry?.resolved == true) l.label("resolved", "разобрано") else null)
                    if (status.isNotEmpty()) Meta(status.joinToString(", "), color = c.ink)
                }
            }
        }
    }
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
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MistakeCause.entries.forEach { cause ->
            val on = entry?.cause == cause
            Text(causeLabel(cause, l), Modifier.tapSurface(RoundedCornerShape(50), if (on) c.ink else c.raised, border = BorderStroke(1.dp, if (on) c.ink else c.line), role = Role.RadioButton) {
                vm.review.notebookCause(attempt.id, if (on) null else cause)
            }.semantics { selected = on }.padding(horizontal = 14.dp, vertical = 9.dp), style = StudyType.Button.copy(fontSize = 14.sp), color = if (on) c.paper else c.ink)
        }
    }
    key(attempt.id) {
        val note = rememberTextFieldState(entry?.note.orEmpty())
        LaunchedEffect(note) { snapshotFlow { note.text.toString() }.collect { vm.review.notebookNote(attempt.id, it) } }
        OutlinedTextField(state = note, modifier = Modifier.fillMaxWidth(), label = { Text(l.label("In your words: what went wrong, and what will you check next time?", "Своими словами: в чём ошибка и что проверить в следующий раз?")) },
            lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 3, maxHeightInLines = 8), shape = RoundedCornerShape(16.dp), colors = studyFieldColors())
    }
    val queued = entry?.queuedExerciseId?.let { id ->
        val version = entry.queuedExerciseVersion
        if (version != null) rememberExercise(s, vm, entry.exam, id, version)
        else s.pack?.exercises?.firstOrNull { it.id == id && it.exam == entry.exam }
    }
    if (queued != null) MarginNote {
        Meta(if (entry.queuedFromFamily) l.label("Queued: same question family", "В очереди: задание из той же группы") else l.label("Queued: similar question in this skill", "В очереди: похожее задание на тот же навык"))
        Text(queued.prompt.studyText(), style = StudyType.Small, color = c.ink, maxLines = 3, overflow = TextOverflow.Ellipsis)
        val answered = s.examAttempts.any { it.exerciseId == queued.id && it.exerciseVersion == queued.version && it.timestampEpochMillis >= (entry.queuedAt ?: 0) }
        if (answered) Meta(l.label("Answered", "Решено"), color = c.good)
    } else if (exercise != null) StudyButton(l.label("Queue a fresh question from this family", "Поставить в очередь новое задание этой семьи"), { vm.review.queueFollowUp(attempt.id, exercise) },
        Modifier.fillMaxWidth(), tone = Tone.Ink, compact = true, glyph = Glyph.Plus)
    StudyButton(if (entry?.resolved == true) l.label("Reopen resolved question", "Вернуть задание в разбор") else l.label("Mark as resolved", "Отметить как разобранное"),
        { vm.review.resolveMistake(attempt.id, entry?.resolved != true) }, Modifier.fillMaxWidth(), tone = Tone.Quiet, compact = true, glyph = if (entry?.resolved == true) Glyph.Check else null)
    Text(l.label("Notes and follow-ups never change the saved result, the key or your skill level.", "Заметки и повторения не меняют сохранённый результат, ключ или уровень навыка."),
        style = StudyType.Small, color = c.inkSoft)
}
