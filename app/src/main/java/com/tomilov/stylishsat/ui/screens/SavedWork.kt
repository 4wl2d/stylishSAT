package com.tomilov.stylishsat.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType

@Composable
internal fun Drafts(s: StudyUiState, vm: StudyViewModel, resume: () -> Unit, modifier: Modifier = Modifier) {
    val drafts = remember(s.drafts, s.exam) {
        s.drafts.values.filter { draft ->
            draft.exam == s.exam && (s.session?.finished != false || s.session?.workId != draft.workId) && !draft.submitted && draft.supersededByWorkId == null &&
                (draft.text.isNotBlank() || draft.recordingPath != null || draft.recordingPaths.isNotEmpty() || draft.hintsUsed > 0 || draft.reviewGuidanceViewed || draft.elapsedSeconds > 0)
        }.sortedByDescending { it.updatedAt }
    }
    if (drafts.isEmpty()) return
    val l = s.language
    val c = Study.colors
    val active = s.session?.finished == false
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel(l.label("Unfinished", "Незавершённое"), trailing = "${drafts.size}")
        if (active) Text(l.label("Finish the current session to open a draft.", "Завершите текущую сессию, чтобы открыть черновик."), style = StudyType.Small, color = c.inkSoft)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(drafts, key = { it.key }) { draft ->
                val exercise = s.pack?.exercises?.firstOrNull { it.id == draft.exerciseId && it.version == draft.exerciseVersion }
                    ?: s.sessions[s.exam]?.exercises?.firstOrNull { it.id == draft.exerciseId && it.version == draft.exerciseVersion }
                    ?: (s.plans.values + s.dailyPlans.values).asSequence().flatMap { it.days.asSequence() }
                        .flatMap { it.activities.asSequence() }.mapNotNull { it.exerciseSnapshot }
                        .firstOrNull { it.id == draft.exerciseId && it.version == draft.exerciseVersion }
                val withinPriorities = s.plan?.mode != PlanMode.INTENSIVE || exercise == null ||
                    exercise.split == ContentSplit.DIAGNOSTIC || exercise.skillId in s.plan!!.prioritySkillIds.take(3)
                val title = exercise?.let { ex -> s.pack?.skills?.firstOrNull { it.id == ex.skillId }?.title?.text(l) } ?: l.label("Saved response", "Сохранённый ответ")
                Column(Modifier.animateItem().width(250.dp).clip(RoundedCornerShape(20.dp)).background(c.raised).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Meta(title)
                    Text(exercise?.prompt?.studyText() ?: "", style = StudyType.Small, color = c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis, minLines = 2)
                    Text(draft.text.ifBlank {
                        if (draft.recordingPath != null || draft.recordingPaths.isNotEmpty()) l.label("Recording saved", "Запись сохранена") else l.label("Time and hints saved", "Время и подсказки сохранены")
                    }, style = StudyType.Small.copy(fontSize = 13.sp), color = c.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!withinPriorities) Text(l.label("Opens in the daily course.", "Откроется в ежедневном курсе."), style = StudyType.Small.copy(fontSize = 12.sp), color = c.inkSoft)
                    StudyButton(l.label("Continue", "Продолжить"), { if (vm.resumeDraft(draft.key)) resume() }, Modifier.fillMaxWidth(),
                        tone = Tone.Quiet, compact = true, enabled = !active && withinPriorities && !s.loading)
                }
            }
        }
    }
}

/** Fresh questions queued from the mistake notebook. */
@Composable
internal fun FollowUps(s: StudyUiState, practise: () -> Unit) {
    val pending = remember(s.notebook, s.attempts, s.exam) { Notebook.pending(s.notebook.values, s.attempts, s.exam) }
    if (pending.isEmpty()) return
    val l = s.language
    val c = Study.colors
    Row(Modifier.fillMaxWidth().tapSurface(RoundedCornerShape(20.dp), c.raised, enabled = s.session?.finished != false, onClick = practise).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        GlyphIcon(Glyph.Bulb, size = 22.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(l.label("${pending.size} follow-up(s) from your notebook", "Из тетради ошибок: ${pending.size}"), style = StudyType.Strong, color = c.ink)
            Text(l.label("Fresh questions from the families you missed", "Новые задания из семей, где были ошибки"), style = StudyType.Small, color = c.inkSoft)
        }
        GlyphIcon(Glyph.ArrowRight, tint = c.inkSoft, size = 18.dp)
    }
}

/** Unsaved next versions of written answers. */
@Composable
internal fun RevisionDrafts(s: StudyUiState, open: (String) -> Unit) {
    val drafts = remember(s.revisions, s.exam) { s.revisions.values.filter { it.exam == s.exam && !it.saved }.sortedByDescending { it.updatedAt } }
    if (drafts.isEmpty()) return
    val l = s.language
    val c = Study.colors
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel(l.label("Revisions in progress", "Доработка ответов"), trailing = "${drafts.size}")
        drafts.forEach { draft ->
            val prompt = s.pack?.exercises?.firstOrNull { it.id == draft.exerciseId }?.prompt.orEmpty()
            Row(Modifier.fillMaxWidth().tapSurface(RoundedCornerShape(20.dp), c.raised) { open(draft.workId) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Meta(l.label("Version ${draft.number}, ${AnswerChecker.wordCount(draft.text)} words", "Версия ${draft.number}, ${AnswerChecker.wordCount(draft.text)} слов"))
                    Text(prompt.studyText(), style = StudyType.Small, color = c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                GlyphIcon(Glyph.ChevronRight, tint = c.inkSoft, size = 18.dp)
            }
        }
    }
}
