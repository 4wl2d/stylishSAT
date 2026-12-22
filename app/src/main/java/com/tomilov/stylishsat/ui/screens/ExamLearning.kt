package com.tomilov.stylishsat.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.curriculum.*
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType

/** A short alternative to a route day or paper, with the reason for the first choice. */
@Composable
internal fun QuickExamRound(s: StudyUiState, today: Long, start: () -> Unit) {
    val l = s.language
    val c = Study.colors
    val round = remember(s.history, s.exam, today, s.priorities, s.papers) { s.shortPractice(today) } ?: return
    val first = round.exercises.first()
    val skill = s.pack?.skills?.firstOrNull { it.id == first.skillId }?.title?.text(l).orEmpty()
    val name = when (round.reason) {
        PracticeReason.DUE -> l.label("Due for review", "Пора повторить")
        PracticeReason.REPAIR -> l.label("Another way in", "Ещё одна попытка")
        else -> if (s.exam == Exam.SAT) l.label("SAT warm-up", "Разминка SAT") else l.label("IELTS warm-up", "Разминка IELTS")
    }
    val explanation = when (round.reason) {
        PracticeReason.REPAIR -> l.label("Start with a different question in $skill.", "Сначала другой вопрос по теме «$skill».")
        PracticeReason.DUE -> l.label("Start with $skill and try without hints.", "Начните с темы «$skill» без подсказок.")
        else -> round.exercises.mapNotNull { item -> s.pack?.skills?.firstOrNull { it.id == item.skillId }?.section }
            .distinct().joinToString(", ")
    }
    Row(Modifier.fillMaxWidth().rise(2).tapSurface(RoundedCornerShape(20.dp), c.raised, role = Role.Button, onClick = start)
        .padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(c.marker), contentAlignment = Alignment.Center) {
            GlyphIcon(if (round.reason == PracticeReason.QUICK) Glyph.Bolt else Glyph.Loop, tint = c.onMarker)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(name, style = StudyType.Strong, color = c.ink)
            Text(explanation, style = StudyType.Small, color = c.inkSoft)
            val count = round.exercises.size
            Meta(l.questions(count) + ", ≈ " + minutes((round.expectedSeconds + 59) / 60, l))
        }
        GlyphIcon(Glyph.ArrowRight, size = 18.dp)
    }
}

/** A retrieval check belongs to the exact lesson. Explanations respond to the chosen distractor. */
@Composable
internal fun TryTheIdea(s: StudyUiState, lesson: Lesson) {
    val check = remember(s.history.curriculum, lesson) { s.history.curriculum?.checkFor(lesson) } ?: return
    val l = s.language
    val c = Study.colors
    var choiceValue by rememberSaveable(check.lessonId) { mutableIntStateOf(-1) }
    val answer = check.choices.getOrNull(choiceValue)
    val solved = choiceValue == check.correct
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        SectionLabel(l.label("Try the idea", "Проверьте себя"), Modifier.padding(top = 6.dp),
            trailing = l.label("No grade", "Без оценки"))
        Text(check.prompt, style = StudyType.Question.copy(fontSize = 19.sp, lineHeight = 27.sp), color = c.ink)
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(9.dp)) { check.choices.forEachIndexed { index, item ->
            val chosen = choiceValue == index
            val background = if (!chosen) c.raised else if (solved) c.marker else c.badSoft
            val ink = if (chosen && solved) c.onMarker else c.ink
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).tapSurface(RoundedCornerShape(16.dp), background,
                role = Role.RadioButton, onClick = { choiceValue = index })
                .semantics { selected = chosen }.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (chosen) GlyphIcon(if (solved) Glyph.Check else Glyph.Bulb, tint = ink, size = 18.dp)
                else Text(('A' + index).toString(), style = StudyType.Mono, color = c.inkSoft)
                Text(item.text, style = StudyType.Body, color = ink)
            }
        } }
        if (answer != null) MarginNote(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            rule = if (solved) c.good else c.warn) {
            Text(if (solved) l.label("That works", "Верно") else l.label("Try another choice", "Попробуйте другой вариант"),
                style = StudyType.Strong, color = c.ink)
            Text(answer.feedback.text(l), style = StudyType.Body, color = c.ink)
        }
    }
}

@Composable
internal fun ExamPracticeSheet(
    s: StudyUiState, today: Long, adaptive: () -> Unit, focused: (ExamFocus) -> Unit, close: () -> Unit,
) {
    val l = s.language
    val c = Study.colors
    val pack = s.availablePack ?: return
    val journal = s.journal ?: return
    val rounds = remember(journal, pack, today, s.priorities) {
        ExamFocus.entries.mapNotNull { focus -> focus.round(pack, journal, today, s.priorities)?.let { focus to it } }
    }
    StudySheet(close) {
        Text(l.label("Choose your practice", "Выберите практику"), Modifier.semantics { heading() }, style = StudyType.Headline, color = c.ink)
        if (s.priorities != null) Text(l.label("These choices follow your intensive priorities.",
            "Темы соответствуют приоритетам интенсива."), style = StudyType.Small, color = c.inkSoft)
        StudyButton(l.label("Adaptive set", "Адаптивная подборка"), adaptive, Modifier.fillMaxWidth(), arrow = true)
        for ((focus, round) in rounds) {
            val count = round.exercises.size
            val kind = if (StudyPlanner.openResponse(round.exercises.first())) l.label("Self-review", "Самопроверка")
                else l.questions(count)
            Row(Modifier.fillMaxWidth().tapSurface(RoundedCornerShape(18.dp), c.raised, role = Role.Button) { focused(focus) }
                .padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(focus.title.text(l), style = StudyType.Strong, color = c.ink)
                    Meta("$kind, ≈ " + minutes((round.expectedSeconds + 59) / 60, l))
                }
                GlyphIcon(Glyph.ArrowRight, size = 18.dp)
            }
        }
    }
}
