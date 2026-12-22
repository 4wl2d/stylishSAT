package com.tomilov.stylishsat.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.StudySession
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.curriculum.*
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType

/** Local reflection marks are separate from the learner's answer and from saved writing revisions. */
@Composable
internal fun ResponseReflection(item: Exercise, step: String, l: Language, recorded: Boolean) {
    if (item.criteria.isEmpty()) return
    val c = Study.colors
    Block {
        Text(if (recorded) l.label("Listen back once", "Послушайте свой ответ")
            else l.label("Say your reply aloud once", "Произнесите ответ вслух"), style = StudyType.Title, color = c.ink)
        Text(l.label("Tick what you’ve checked. Just for this step.", "Отметьте, что проверили. Отметки действуют только на этом шаге."),
            style = StudyType.Small, color = c.inkSoft)
        item.criteria.forEachIndexed { index, criterion ->
            var tickedValue by rememberSaveable(step, index) { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .tapSurface(RoundedCornerShape(14.dp), if (tickedValue) c.sunken else c.raised, role = Role.Checkbox) {
                    tickedValue = !tickedValue
                }.semantics { toggleableState = ToggleableState(tickedValue) }.padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(24.dp).clip(RoundedCornerShape(7.dp)).background(if (tickedValue) c.marker else c.sunken),
                    contentAlignment = Alignment.Center) {
                    if (tickedValue) GlyphIcon(Glyph.Check, Modifier.popIn(), tint = c.onMarker, size = 16.dp)
                }
                Text(criterion.text(l).studyText(), style = StudyType.Body, color = c.ink)
            }
        }
    }
}

internal fun nextLabel(s: StudyUiState, session: StudySession): String {
    val l = s.language
    return when {
        !s.exam.isExam -> l.label("Keep exploring", "Продолжить")
        session.mode == ContentSplit.DIAGNOSTIC && !s.profile.diagnosticCompleted -> l.label("Next part", "Следующая часть")
        else -> l.label("Short practice", "Короткая практика")
    }
}

@Composable
internal fun RoundTakeaway(s: StudyUiState, session: StudySession, attempts: List<Attempt>, today: Long) {
    val c = Study.colors
    val l = s.language
    val journal = s.journal ?: return
    val skills = s.pack?.skills.orEmpty().associateBy { it.id }
    val evidence = attempts.mapNotNull { journal.byAttempt[it.id] }
    val best = listOf(Discovery.RETAINED, Discovery.RECOVERED, Discovery.ADVANCED, Discovery.EXPRESSED, Discovery.FIRST)
        .firstNotNullOfOrNull { discovery -> evidence.lastOrNull { discovery in it.discoveries } }
    val next = if (s.exam.isExam) s.shortPractice(today) else s.roam(today)?.next()
    val pending = journal.unresolved.keys.lastOrNull { id -> attempts.any { it.skillId == id } }
    val nextReview = evidence.mapNotNull { journal.states[it.attempt.skillId]?.nextReviewEpochDay }.minOrNull()
    if (best != null || pending != null) {
        MarginNote {
            if (best != null) {
                Meta(skills[best.attempt.skillId]?.title?.text(l).orEmpty())
                Text(best.summary(l), style = StudyType.Strong, color = c.ink)
            }
            pending?.let { skills[it] }?.let { skill ->
                Text(l.label("Worth another look", "Стоит повторить") + ": " + skill.title.text(l),
                    style = StudyType.Body, color = c.ink)
            }
            nextReview?.let { date ->
                Text(l.label("Next review", "Следующее повторение") + ": " + shortDate(date, l), style = StudyType.Small, color = c.inkSoft)
            }
        }
    }
    if (session.mode == ContentSplit.DIAGNOSTIC && !s.profile.diagnosticCompleted) {
        val remaining = s.pack?.let { StudyPlanner.remainingDiagnostic(it, s.exam, s.examAttempts) }.orEmpty()
        Text(l.label("Diagnostic in progress. ${l.questions(remaining.size)} left. Your answers are saved.",
            "Диагностика продолжается. Осталось заданий: ${remaining.size}. Ответы сохранены."), style = StudyType.Body, color = c.ink)
    } else next?.let {
        val skill = skills[it.exercises.first().skillId] ?: return@let
        Block(spacing = 6.dp) {
            Meta(l.label("Up next", "Дальше") + ": ≈ " + minutes((it.expectedSeconds + 59) / 60, l))
            Text(skill.title.text(l), style = StudyType.Title, color = c.ink)
            Text(when (it.reason) {
                PracticeReason.REPAIR -> l.label("Work through a different example of a skill you missed.", "Попробуйте новый пример на трудную тему.")
                PracticeReason.DUE -> l.label("See what you can bring back without a hint.", "Попробуйте вспомнить без подсказки.")
                else -> if (!s.exam.isExam) skill.description.text(l)
                    else l.label("A short set based on your answers. Full papers stay separate.",
                        "Короткая подборка по вашим ответам. Полные экзамены остаются отдельно.")
            }, style = StudyType.Small, color = c.inkSoft)
        }
    }
}

/** First self-check is inline. Marking it opens the same revision thread as a full review. */
@Composable
internal fun WritingReflection(
    s: StudyUiState, vm: StudyViewModel, session: StudySession, item: Exercise,
    attempt: Attempt, openRevision: (String) -> Unit,
) {
    val l = s.language
    val c = Study.colors
    val wordCount = remember(attempt.answer) { AnswerChecker.wordCount(attempt.answer) }
    val target = item.minWords
    val checklist = remember(item, s.pack) { Revisions.checklist(item, s.pack?.exercises.orEmpty()) }
    val original = s.revisions[WritingRevision.revisionId(session.workId, 1)]
    var indexValue by rememberSaveable(attempt.id) { mutableIntStateOf(0) }
    Block {
        Text(l.label("Check your draft", "Проверьте черновик"), style = StudyType.Title, color = c.ink)
        if (target != null) {
            if (wordCount < target) {
                Text(l.label("${l.words(wordCount)} so far. The task asks for at least $target.",
                    "Сейчас слов: $wordCount. По заданию нужно не меньше $target."), color = c.warn, style = StudyType.Strong)
                Text(if (item.figure != null || item.chart != null) l.label(
                    "Look for a contrast, a stage or a change that your overview needs to explain.",
                    "Проверьте, какие различия, этапы или изменения стоит раскрыть в обзоре.")
                    else l.label("Which point still needs a reason or a concrete example?",
                        "Какую мысль ещё нужно подкрепить доводом или примером?"),
                    color = c.ink, style = StudyType.Body)
            } else Meta(l.label("${l.words(wordCount)}, minimum $target", "Слов: $wordCount, минимум $target"))
        }
        checklist.getOrNull(indexValue)?.let { check ->
            Meta(l.label("Self-check", "Самопроверка") + ": ${indexValue + 1}/${checklist.size}")
            Text(check.text.text(l).studyText(), style = StudyType.Body, color = c.ink)
            MarkChips(original?.checks?.get(check.id), l) { mark ->
                vm.review.beginRevision(attempt.id)?.let { work -> vm.review.markCheck(work, 1, check.id, mark) }
            }
            if (original?.checks?.get(check.id) != null && indexValue < checklist.lastIndex) {
                StudyButton(l.label("Next check", "Следующий пункт"), { indexValue++ }, Modifier.fillMaxWidth(), tone = Tone.Quiet, compact = true)
            }
        }
        StudyButton(l.label("Check and revise", "Проверить и доработать"), { openRevision(attempt.id) },
            Modifier.fillMaxWidth(), tone = Tone.Ink, compact = true, arrow = true)
    }
}
