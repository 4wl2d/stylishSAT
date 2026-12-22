package com.tomilov.stylishsat.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomilov.stylishsat.*
import com.tomilov.stylishsat.curriculum.*
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType

/** A visit always enters the normal resumable session flow. */
internal data class RoamTarget(
    val skillId: String? = null,
    val focus: RoamFocus? = null,
    val district: District? = null,
    val mix: Boolean = false,
) {
    fun open(vm: StudyViewModel) = vm.startRoam(skillId, focus, district, mix)
}

@Composable
internal fun RoamToday(
    s: StudyUiState,
    vm: StudyViewModel,
    visit: (RoamTarget) -> Unit,
    resume: () -> Unit,
    explore: () -> Unit,
    revision: (String) -> Unit,
    followUps: () -> Unit,
    openNotebook: () -> Unit,
) {
    val l = s.language
    val rhythm = rememberRhythm(s)
    val journal = s.journal ?: return
    val book = s.history.curriculum?.book ?: return
    val active = s.session?.takeUnless { it.finished }
    val round = remember(s.history, rhythm.today) { s.roam(rhythm.today)?.next() } ?: return
    val mistakes = remember(s.attempts, s.exam, s.marks, s.notebook) { s.openMistakes }
    val away = active == null && StudyRhythm.daysAway(rhythm.secondsByDay.keys, rhythm.today)?.let { it >= 7 } == true
    var planSheetValue by rememberSaveable { mutableStateOf(false) }
    val scene = book.bySkill[active?.exercise?.skillId ?: round.exercises.first().skillId] ?: book.scenes.first()
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        if (away) item { WelcomeBack(s, { visit(RoamTarget()) }, Modifier.rise(0)) }
        item {
            VisitCard(s, scene, round, Modifier.rise(0)) {
                if (active == null) visit(RoamTarget()) else resume()
            }
        }
        item { TodayMeter(s, rhythm, { planSheetValue = true }, Modifier.rise(1)) }
        item { JournalStrip(journal, l, rhythm.today, Modifier.rise(2)) }
        if (journal.explored.isNotEmpty()) item {
            Row(Modifier.fillMaxWidth().rise(3), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StudyButton(l.label("Remix", "Повторить"), { visit(RoamTarget(mix = true)) },
                    Modifier.weight(1f), Tone.Quiet, glyph = Glyph.Loop)
                StudyButton(l.label("Explore", "Город"), explore, Modifier.weight(1f), Tone.Line, arrow = true)
            }
        }
        item { FocusShelf(l, null, visit) }
        if (s.drafts.values.any { it.exam == s.exam && !it.submitted && it.workId != active?.workId && it.supersededByWorkId == null })
            item { Drafts(s, vm, resume) }
        if (s.revisions.values.any { it.exam == s.exam && !it.saved }) item { RevisionDrafts(s, revision) }
        if (Notebook.pending(s.notebook.values, s.attempts, s.exam).isNotEmpty()) item { FollowUps(s, followUps) }
        if (mistakes > 0) item { MistakesRow(mistakes, l, openNotebook) }
        item { WeekStrip(s, rhythm) }
    }
    if (planSheetValue) PlanSheet(s, vm) { planSheetValue = false }
}

@Composable
private fun VisitCard(s: StudyUiState, scene: Scene, round: PracticeRound, modifier: Modifier, start: () -> Unit) {
    val l = s.language
    val c = Study.colors
    val active = s.session?.takeUnless { it.finished }
    val label = active?.let { l.label("Step ${it.index+1} of ${it.stepCount}", "Шаг ${it.index+1} из ${it.stepCount}") }
        ?: l.label("About ${minutes((round.expectedSeconds + 59) / 60, l)}", "Около ${minutes((round.expectedSeconds + 59) / 60, l)}")
    val reason = active?.reason ?: round.reason
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(c.hero)) {
        PortPostcard(scene.district, Modifier.fillMaxWidth().aspectRatio(2.57f))
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Meta("${scene.district.title.text(l)}  /  ${scene.number.toString().padStart(2, '0')}  /  $label", color = c.onHeroSoft)
            Text(scene.title.text(l), style = StudyType.Headline.copy(fontSize = 28.sp, lineHeight = 32.sp), color = c.onHero)
            Text(when (reason) {
                PracticeReason.DUE -> l.label("Time to try a familiar phrase in a different situation.",
                    "Попробуйте применить знакомую фразу в другой ситуации.")
                PracticeReason.REPAIR -> l.label("A different example for the part you found tricky.",
                    "Разберём трудный момент на другом примере.")
                PracticeReason.STRETCH -> l.label("Use the phrase in a new setting, then answer in your own words.",
                    "Примените фразу в новой ситуации и ответьте своими словами.")
                else -> scene.goal.text(l)
            }, style = StudyType.Body, color = c.onHero)
            if (active != null) StepTrack(sessionMarks(s, active), onHero = true, reveal = true)
            val action = when {
                active != null -> l.label("Continue", "Продолжить")
                reason == PracticeReason.DUE -> l.label("Try from memory", "Вспомнить")
                reason == PracticeReason.REPAIR -> l.label("Try a fresh example", "Другой пример")
                else -> l.label("Start scene", "Начать сцену")
            }
            StudyButton(action, start, Modifier.fillMaxWidth().padding(top = 4.dp), Tone.Marker, arrow = true)
        }
    }
}

@Composable
internal fun FocusShelf(l: Language, district: District?, visit: (RoamTarget) -> Unit) {
    val c = Study.colors
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel(l.label("Choose a skill", "Выберите навык"))
        RoamFocus.entries.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (focus in pair) {
                    val icon = when (focus) {
                        RoamFocus.WORDS -> Glyph.Bulb
                        RoamFocus.GRAMMAR -> Glyph.Marker
                        RoamFocus.READING -> Glyph.Library
                        RoamFocus.LISTENING -> Glyph.Headphones
                        RoamFocus.WRITING -> Glyph.Note
                        RoamFocus.SPEAKING -> Glyph.Mic
                    }
                    Row(Modifier.weight(1f).fillMaxHeight().heightIn(min = 64.dp)
                        .tapSurface(RoundedCornerShape(17.dp), c.raised, role = Role.Button) {
                            visit(RoamTarget(focus = focus, district = district))
                        }.padding(horizontal = 12.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        GlyphIcon(icon, tint = c.ink, size = 19.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(focus.label.text(l), style = StudyType.Strong.copy(fontSize = 15.sp), color = c.ink)
                    }
                }
            }
        }
    }
}
