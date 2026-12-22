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
import com.tomilov.stylishsat.StudyDraft
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType

/** Below this, leaving a question without a trace of work is a glance, not something to finish. */
private const val WorthListingSeconds = 5

/** Unfinished work the learner may want back: written or recorded answers first, then the newest. */
internal fun unfinishedDrafts(drafts: Collection<StudyDraft>, exam: Exam, openWorkId: String?): List<StudyDraft> = drafts.filter { draft ->
    draft.exam == exam && !draft.submitted && draft.supersededByWorkId == null && draft.dismissedAt == null &&
        (openWorkId == null || draft.workId != openWorkId) && (draft.answered || draft.note.isNotBlank() || draft.hintsUsed > 0 ||
        draft.reviewGuidanceViewed || draft.eliminated.isNotEmpty() || draft.highlights.isNotEmpty() || draft.elapsedSeconds >= WorthListingSeconds)
}.sortedWith(compareByDescending<StudyDraft> { it.answered }.thenByDescending { it.updatedAt })

private val StudyDraft.recorded get() = recordingPath != null || recordingPaths.isNotEmpty()
private val StudyDraft.answered get() = text.isNotBlank() || recorded

internal fun StudyUiState.unfinishedDrafts() = unfinishedDrafts(drafts.values, exam, session?.takeIf { !it.finished }?.workId)

/** Work the learner took off the list. It would be listed again without that choice. */
internal fun StudyUiState.removedDrafts() = unfinishedDrafts(drafts.values.filter { it.dismissedAt != null }.map { it.copy(dismissedAt = null) }, exam, null)

@Composable
internal fun Drafts(s: StudyUiState, vm: StudyViewModel, open: (String) -> Unit, modifier: Modifier = Modifier) {
    val drafts = remember(s.drafts, s.exam, s.session?.workId, s.session?.finished) { s.unfinishedDrafts() }
    if (drafts.isEmpty()) return
    val l = s.language
    val c = Study.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel(l.label("Unfinished", "Незавершённое"), trailing = "${drafts.size}")
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(drafts, key = { it.key }) { draft ->
                val exercise = s.pack?.exercises?.firstOrNull { it.id == draft.exerciseId && it.version == draft.exerciseVersion }
                    ?: s.sessions[s.exam]?.exercises?.firstOrNull { it.id == draft.exerciseId && it.version == draft.exerciseVersion }
                    ?: (s.plans.values + s.dailyPlans.values).asSequence().flatMap { it.days.asSequence() }
                        .flatMap { it.activities.asSequence() }.mapNotNull { it.exerciseSnapshot }
                        .firstOrNull { it.id == draft.exerciseId && it.version == draft.exerciseVersion }
                val withinPriorities = s.plan?.mode != PlanMode.INTENSIVE || exercise == null ||
                    exercise.split == ContentSplit.DIAGNOSTIC || exercise.skillId in s.plan!!.prioritySkillIds.take(3)
                val reserved = remember(exercise, s.papers) { exercise != null && exercise in s.reservations }
                val title = exercise?.let { ex -> s.pack?.skills?.firstOrNull { it.id == ex.skillId }?.title?.text(l) } ?: l.label("Saved response", "Сохранённый ответ")
                Column(Modifier.animateItem().width(250.dp).clip(RoundedCornerShape(20.dp)).background(c.raised).padding(start = 16.dp, bottom = 16.dp, end = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Meta(title, Modifier.weight(1f))
                        GlyphButton(Glyph.Close, l.label("Remove from list", "Убрать из списка"), {
                            vm.review.dismissDraft(draft.key, true)
                            vm.notify("Removed from the list. The work is kept.", "Убрано из списка. Работа сохранена.", l.label("Undo", "Вернуть")) { vm.review.dismissDraft(draft.key, false) }
                        }, tint = c.inkSoft)
                    }
                    Column(Modifier.padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(exercise?.prompt?.studyText() ?: "", style = StudyType.Small, color = c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis, minLines = 2)
                        Text(draft.text.studyText().ifBlank {
                            if (draft.recorded) l.label("Recording saved", "Запись сохранена") else l.label("Time and hints saved", "Время и подсказки сохранены")
                        }, style = StudyType.Small.copy(fontSize = 13.sp), color = c.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (reserved) Text(l.label("Part of an open section. Finish it first.", "Входит в открытую секцию. Сначала завершите её."), style = StudyType.Small.copy(fontSize = 12.sp), color = c.inkSoft)
                        else if (!withinPriorities) Text(l.label("Opens in the daily course.", "Откроется в ежедневном курсе."), style = StudyType.Small.copy(fontSize = 12.sp), color = c.inkSoft)
                        StudyButton(l.label("Continue", "Продолжить"), { open(draft.key) }, Modifier.fillMaxWidth(),
                            tone = Tone.Quiet, compact = true, enabled = withinPriorities && !reserved && !s.loading)
                    }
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
            Text(l.plural(pending.size, "follow-up from your notebook", "follow-ups from your notebook", "задание из тетради ошибок", "задания из тетради ошибок", "заданий из тетради ошибок"),
                style = StudyType.Strong, color = c.ink)
            Text(l.label("New questions like the ones you missed", "Новые задания, похожие на те, где были ошибки"), style = StudyType.Small, color = c.inkSoft)
        }
        GlyphIcon(Glyph.ArrowRight, tint = c.inkSoft, size = 18.dp)
    }
}

/** Next versions of written answers that already differ from the last saved text. */
@Composable
internal fun RevisionDrafts(s: StudyUiState, open: (String) -> Unit) {
    val drafts = remember(s.revisions, s.exam) { Revisions.changedDrafts(s.revisions.values, s.exam) }
    if (drafts.isEmpty()) return
    val l = s.language
    val c = Study.colors
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel(l.label("Revisions in progress", "Доработка ответов"), trailing = "${drafts.size}")
        drafts.forEach { draft ->
            val prompt = s.pack?.exercises?.firstOrNull { it.id == draft.exerciseId }?.prompt.orEmpty()
            Row(Modifier.fillMaxWidth().tapSurface(RoundedCornerShape(20.dp), c.raised) { open(draft.workId) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Meta(l.label("Version ${draft.number}, ", "Версия ${draft.number}, ") + l.words(AnswerChecker.wordCount(draft.text)))
                    Text(prompt.studyText(), style = StudyType.Small, color = c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                GlyphIcon(Glyph.ChevronRight, tint = c.inkSoft, size = 18.dp)
            }
        }
    }
}
