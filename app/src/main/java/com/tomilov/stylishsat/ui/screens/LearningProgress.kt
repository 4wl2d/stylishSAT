package com.tomilov.stylishsat.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.curriculum.*
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType

/** The daily goal is deliberately modest. Repeated items and hints never fill independent slots. */
@Composable
internal fun JournalStrip(journal: LearningJournal, l: Language, today: Long, modifier: Modifier = Modifier) {
    val c = Study.colors
    val events = remember(journal, today) { journal.events.filter { it.day == today } }
    val wins = events.count { it.independentWin }
    val recovered = events.count { Discovery.RECOVERED in it.discoveries }
    val retained = events.count { Discovery.RETAINED in it.discoveries }
    val originals = events.count { Discovery.EXPRESSED in it.discoveries }
    val target = 2
    val title = when {
        retained > 0 -> l.label("You remembered it later", "Вы вспомнили спустя время")
        recovered > 0 -> l.label("A mistake turned around", "Ошибка позади")
        wins >= target -> l.label("Two fresh wins", "Два успеха без подсказок")
        originals > 0 -> l.label("In your own words", "Своими словами")
        else -> l.label("Two on your own", "Два самостоятельных ответа")
    }
    val detail = when {
        retained > 0 -> l.label("You got a new question right on a later review.", "При повторении вы решили новое задание самостоятельно.")
        recovered > 0 -> l.label("You solved a different question in the same skill.", "Вы решили другое задание на тот же навык.")
        wins >= target -> l.label("$wins new answers right without hints today.", "Сегодня верных ответов без подсказок на новые вопросы: $wins.")
        originals > 0 -> l.label("You created a response today. Revisit it in Progress.", "Вы составили свой ответ. К нему можно вернуться в разделе «Прогресс».")
        else -> l.label("Get two new questions right without hints today.", "Ответьте сегодня верно на два новых вопроса без подсказок.")
    }
    Row(modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        GlyphIcon(if (wins >= target) Glyph.Spark else Glyph.Bulb, Modifier.pop(wins), size = 26.dp, tint = if (wins >= target) c.good else c.ink)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = StudyType.Strong, color = c.ink)
            Text(detail, style = StudyType.Small, color = c.inkSoft)
        }
        if (retained + recovered + originals == 0 || wins >= target) {
            Spacer(Modifier.width(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                repeat(target) { index ->
                    val earned = wins > index
                    Box(Modifier.size(24.dp).pop(earned).clip(RoundedCornerShape(8.dp)).background(if (earned) c.marker else c.sunken),
                        contentAlignment = Alignment.Center) {
                        GlyphIcon(if (earned) Glyph.Check else Glyph.Dot, tint = if (earned) c.onMarker else c.inkSoft, size = 16.dp)
                    }
                }
            }
        }
    }
}

@Composable
internal fun GrowthCard(s: StudyUiState, modifier: Modifier = Modifier) {
    val l = s.language
    val journal = s.journal ?: return
    val c = Study.colors
    val due = journal.due(rememberRhythm(s).today)
    val skills = s.pack?.skills.orEmpty().associateBy { it.id }
    val last = journal.events.lastOrNull { it.discoveries.isNotEmpty() }
    Block(modifier, color = c.hero) {
        Meta(l.label("What changed", "Что изменилось"), color = c.onHeroSoft)
        Row(Modifier.fillMaxWidth()) {
            val counts = listOf(
                journal.earned.size to if (s.exam.isExam) l.label("Skills", "Навыки") else l.label("Phrases", "Фразы"),
                journal.recovered.size to l.label("Recovered", "Исправлено"),
                journal.retained.size to l.label("Retained", "Закреплено"),
            )
            counts.forEach { (count, label) ->
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                    Text("$count", color = c.marker, style = StudyType.Numeral)
                    Text(label, color = c.onHero, style = StudyType.Small.copy(fontSize = 13.sp))
                }
            }
        }
        if (last != null) {
            val skill = skills[last.attempt.skillId]?.title?.text(l).orEmpty()
            Text(skill, style = StudyType.Strong, color = c.onHero)
            Text(last.summary(l), style = StudyType.Body, color = c.onHero)
        }
        if (due.isNotEmpty()) {
            Text(l.label("Due for review", "Пора повторить") + " · " + due.take(3).mapNotNull { skills[it]?.title?.text(l) }.joinToString(", "),
                style = StudyType.Small, color = c.onHero)
        }
        Disclosure(l.label("How progress works", "Как считается прогресс"), null) {
            Text(l.label("Each number counts skills. Two different unaided successes earn a skill or phrase. A fresh success after a mistake counts as recovery. A fresh success on a later scheduled review shows retention.",
                "Каждое число отражает количество навыков. Два разных верных ответа без подсказок пополняют коллекцию. Новый успех после ошибки означает исправление. Успех при повторении в другой день показывает, что материал закрепился."),
                style = StudyType.Small, color = c.ink)
            Text(l.label("Hints, repeats and self-review are practice. Writing and speaking are saved separately from accuracy.",
                "Подсказки, повторы и самопроверка служат для тренировки. Письмо и устная речь сохраняются отдельно от точности."),
                style = StudyType.Small, color = c.inkSoft)
        }
    }
}

internal fun LearningEvent.summary(l: Language): String = when {
    Discovery.RECOVERED in discoveries -> l.label("You answered a fresh question on your own after a mistake.",
        "После ошибки вы самостоятельно решили новое задание.")
    Discovery.RETAINED in discoveries -> l.label("You remembered this on a later day, in a new question.",
        "В другой день вы вспомнили правило и применили его в новом задании.")
    Discovery.ADVANCED in discoveries -> l.label("Your next practice can stretch a little further.",
        "Теперь можно попробовать более сложные задания.")
    Discovery.FIRST in discoveries -> l.label("Your first independent success here.", "Первый самостоятельный успех в этой теме.")
    Discovery.EXPRESSED in discoveries -> l.label("You put the idea into your own words.", "Вы выразили мысль своими словами.")
    attempt.errorType == "SKIPPED" -> l.label("You can come back to this one.", "К этому заданию можно вернуться.")
    attempt.correct == false -> l.label("Look for the clue below. A new example will help you try it again.",
        "Найдите подсказку в разборе. На другом примере можно попробовать ещё раз.")
    attempt.hintsUsed > 0 -> l.label("You used a hint. Next time, try a new example on your own.",
        "Вы воспользовались подсказкой. В следующий раз попробуйте новый пример самостоятельно.")
    attempt.isRepeat -> l.label("A useful rehearsal of a familiar question.", "Вы повторили знакомое задание.")
    else -> l.label("Another independent answer.", "Ещё один самостоятельный ответ.")
}

@Composable
internal fun EvidenceLine(s: StudyUiState, workId: String) {
    val l = s.language
    val c = Study.colors
    val journal = s.journal ?: return
    val event = journal.events.lastOrNull { it.attempt.workId == workId } ?: return
    if (event.attempt.correct == null) return
    val collected = !s.exam.isExam && event.independentWin && journal.states[event.attempt.skillId]?.independentCorrectCount == 2
    val scene = if (collected) s.history.curriculum?.book?.bySkill?.get(event.attempt.skillId) else null
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        GlyphIcon(if (event.independentWin) Glyph.Spark else Glyph.Bulb, Modifier.pop(workId), size = 22.dp,
            tint = if (event.independentWin) c.good else c.inkSoft)
        Column(Modifier.weight(1f)) {
            Text(event.summary(l), style = StudyType.Small, color = c.ink)
            if (scene != null) Text(l.label("Phrase collected", "Фраза в коллекции") + " · " + scene.phrase,
                style = StudyType.Strong, color = c.good)
        }
    }
}
