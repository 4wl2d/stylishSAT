package com.tomilov.stylishsat.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType
import kotlinx.coroutines.flow.map

@Composable
internal fun Route(s: StudyUiState, plan: StudyPlan, openPlan: () -> Unit, modifier: Modifier = Modifier, openDay: (Int) -> Unit) {
    val l = s.language
    val c = Study.colors
    val done = s.courseProgress[s.exam]?.takeIf { it.planId == plan.id }?.completedDays.orEmpty()
    val next = plan.days.firstOrNull { it.dayNumber !in done }?.dayNumber
    val route = plan.route
    var allWeeks by rememberSaveable(plan.id) { mutableStateOf(false) }
    val weeks = plan.days.chunked(7)
    val currentWeek = weeks.indexOfFirst { week -> week.any { it.dayNumber == next } }.coerceAtLeast(0)
    // Long routes show the current month; the rest opens on request.
    val shown = if (allWeeks || weeks.size <= 5) weeks else weeks.drop(currentWeek).take(5)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel(l.label("Route", "Маршрут"), Modifier.padding(bottom = 4.dp), "${done.size} / ${plan.days.size}")
        if (route != null) RouteSummary(s, plan, route, next, openPlan)
        shown.forEachIndexed { row, week ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                week.forEachIndexed { column, day ->
                    val completed = day.dayNumber in done
                    val isNext = day.dayNumber == next
                    val (fill, content) = when {
                        completed -> c.ink to c.paper
                        isNext && !day.contentExhausted -> c.marker to c.onMarker
                        day.contentExhausted -> Color.Transparent to c.inkFaint
                        else -> c.sunken to c.inkSoft
                    }
                    val sitting = route?.sittingDays?.contains(day.dayNumber) == true
                    Box(Modifier.weight(1f).aspectRatio(1f).popIn(160L + (row + column) * 24L, 0.5f)
                        .tapSurface(RoundedCornerShape(10.dp), fill, border = when {
                            day.contentExhausted -> BorderStroke(1.dp, c.line)
                            sitting && !completed -> BorderStroke(2.dp, c.ink)
                            else -> null
                        }) { openDay(day.dayNumber) }
                        .semantics { contentDescription = l.label("Day ${day.dayNumber}", "День ${day.dayNumber}") + (if (completed) l.label(", done", ", пройден") else "") +
                            if (sitting) l.label(", full sitting suggested", ", рекомендуется полный пробный экзамен") else "" },
                        contentAlignment = Alignment.Center) {
                        if (completed) GlyphIcon(Glyph.Check, tint = content, size = 16.dp)
                        else Text("${day.dayNumber}", style = StudyType.Mono.copy(fontSize = 13.sp), color = content)
                    }
                }
                repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        if (shown.size < weeks.size) Text(l.label("Show all ${plan.days.size} days", "Показать все ${plan.days.size} дн."),
            Modifier.tapSurface(RoundedCornerShape(50), c.paper) { allWeeks = true }.padding(vertical = 14.dp), style = StudyType.Button.copy(fontSize = 14.sp), color = c.ink)
        val planned = route?.days ?: 28
        if (plan.days.size > planned) Text(l.label("+${plan.days.size - planned} catch-up days keep unfinished work within your daily time.", "+${plan.days.size - planned} доп. дн. сохраняют незавершённую работу в пределах дневного лимита."),
            style = StudyType.Small, color = c.inkSoft)
    }
}

/** What the exam date, goal and known result did to the route, in plain words. Nothing here is a predicted score. */
@Composable
private fun RouteSummary(s: StudyUiState, plan: StudyPlan, route: CourseRoute, next: Int?, openPlan: () -> Unit) {
    val l = s.language
    val c = Study.colors
    val pack = s.pack ?: return
    val skillName = { id: String -> pack.skills.find { it.id == id }?.title?.text(l) ?: id }
    val checksFrom = plan.days.firstOrNull { day -> day.activities.any { it.kind == ActivityKind.ASSESSMENT } }?.dayNumber
    val unit = if (s.exam == Exam.SAT) l.label("points", "баллов") else l.label("band", "балла")
    val left = route.daysLeft ?: 0
    val daysLeft = l.form(left, "$left day left", "$left days left", "Остался $left день", "Осталось $left дня", "Осталось $left дней")
    fun number(value: Double) = if (value % 1.0 == 0.0) value.toInt().toString() else value.toString()
    val lines = buildList {
        when {
            route.pace == RoutePace.OPEN -> add(if (route.datePassed) l.label("Your exam date has passed, so this is the standard 28-day course. Set a new date and the route will fit it.",
                "Дата экзамена прошла, поэтому это стандартный курс на 28 дней. Укажите новую дату, и маршрут подстроится под неё.")
                else l.label("No exam date: the standard 28-day course.", "Дата экзамена не указана: стандартный курс на 28 дней."))
            left == 0 -> add(l.label("Your exam is today. Nothing new is planned.", "Экзамен сегодня. Новых заданий в плане нет."))
            route.pace == RoutePace.SPRINT -> add(l.label("$daysLeft: a short route with no separate rules block.", "$daysLeft: короткий маршрут без отдельного блока правил."))
            else -> add("$daysLeft.")
        }
        // The heading names the current part of the route, so only the next one is announced here.
        route.phases.firstOrNull { next != null && it.firstDay > next }?.let { ahead ->
            val day = ahead.firstDay
            add(if (ahead.kind == RoutePhaseKind.EXAM_PRACTICE) l.label("From day $day: exam practice, one level above your current level.", "С дня $day: экзаменационная практика на уровень выше текущего.")
                else l.label("From day $day: mixed practice and reviews.", "С дня $day: смешанная практика и повторение."))
        }
        if (route.capped) add(l.label("The next ${CourseRoutes.MAX_DAYS} days are planned; the route extends as you complete days, and harder practice and final checks stay timed to the exam date.",
            "Спланированы ближайшие ${CourseRoutes.MAX_DAYS} дн.; маршрут продлится по мере прохождения, а трудная практика и финальные проверки привязаны к дате экзамена."))
        if (route.focusSkillIds.isNotEmpty()) add(l.label("New work stays on your weakest areas: ", "Новая работа — только по самым слабым темам: ") + route.focusSkillIds.joinToString(", ") { skillName(it) } + ".")
        val gap = route.gap
        val target = route.target
        val known = route.known
        if (gap != null && target != null && known != null) add(if (route.targetMet)
            l.label("Your result (${number(known)}) meets your goal (${number(target)}). Expect more timed practice.",
                "Ваш результат (${number(known)}) уже достигает цели (${number(target)}). Будет больше практики на время.")
            else l.label("Goal ${number(target)}, known ${number(known)}, gap ${number(gap)} $unit. The gap sets the pace of the route.",
                "Цель ${number(target)}, результат ${number(known)}, разница ${number(gap)} $unit. Разница задаёт темп маршрута."))
        else if (route.pace != RoutePace.OPEN && (s.profile.target.isNotBlank() || s.profile.knownResult.isNotBlank()) && (route.target == null || route.known == null))
            add(l.label("Add both a goal and a known result as ${if (s.exam == Exam.SAT) "SAT totals such as 1350" else "IELTS bands such as 6.5"} to size the gap.",
                "Укажите цель и известный результат как ${if (s.exam == Exam.SAT) "итог SAT, например 1350" else "балл IELTS, например 6.5"}, чтобы учесть разницу."))
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.raised).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        next?.let { day ->
            val phase = when {
                checksFrom != null && day >= checksFrom -> l.label("Final skill checks", "Финальные проверки навыков")
                else -> when (route.phaseOn(day)) {
                    RoutePhaseKind.FOUNDATION -> l.label("Rules first: a short lesson before each new topic", "Сначала правила: короткий урок перед каждой новой темой")
                    RoutePhaseKind.EXAM_PRACTICE -> l.label("Exam practice: items one level above your current level", "Экзаменационная практика: задания на уровень выше текущего")
                    RoutePhaseKind.BUILD -> l.label("Mixed practice and reviews", "Смешанная практика и повторение")
                    null -> null
                }
            }
            phase?.let { Text(l.label("Day $day: ", "День $day: ") + it, style = StudyType.Strong, color = c.ink) }
        }
        lines.forEach { Text(it, style = StudyType.Small, color = c.inkSoft) }
        route.sittingDays.firstOrNull { next == null || it >= next }?.let { day ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlyphIcon(Glyph.Sheet, size = 16.dp)
                Spacer(Modifier.width(8.dp))
                val today = day == next && plan.days.any { it.dayNumber == day && it.epochDay == s.today }
                Text(if (today) l.label("Suggested today: a full sitting in the Exam tab, outside your daily minutes. Raw counts only.", "Сегодня рекомендуется полный пробный экзамен во вкладке «Экзамен», сверх дневного лимита. Только число верных ответов.")
                    else l.label("Next full sitting: day $day (Exam tab, outside your daily minutes).", "Следующий полный пробный экзамен: день $day (вкладка «Экзамен», сверх дневного лимита)."),
                    style = StudyType.Small, color = c.ink)
            }
        }
        val date = s.profile.examDateEpochDay
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).tapSurface(RoundedCornerShape(12.dp), c.raised, onClickLabel = l.label("Change plan", "Изменить план"), onClick = openPlan),
            verticalAlignment = Alignment.CenterVertically) {
            GlyphIcon(Glyph.Calendar, size = 16.dp)
            Spacer(Modifier.width(8.dp))
            Text(date?.let { l.label("Exam date: ", "Дата экзамена: ") + shortDate(it, l) } ?: l.label("Add exam date", "Указать дату экзамена"),
                Modifier.weight(1f), style = StudyType.Strong.copy(fontSize = 15.sp), color = c.ink)
            GlyphIcon(Glyph.ChevronRight, tint = c.inkSoft, size = 16.dp)
        }
    }
}

@Composable
internal fun DaySheet(s: StudyUiState, plan: StudyPlan, dayNumber: Int, plannedDay: (Int) -> Unit, dismiss: () -> Unit) {
    val l = s.language
    val c = Study.colors
    val pack = s.pack ?: return
    val day = plan.days.firstOrNull { it.dayNumber == dayNumber } ?: return
    val done = s.courseProgress[s.exam]?.takeIf { it.planId == plan.id }?.completedDays.orEmpty()
    val next = plan.days.firstOrNull { it.dayNumber !in done }?.dayNumber
    val skillName = { id: String -> pack.skills.find { it.id == id }?.title?.text(l) ?: id }
    StudySheet(dismiss) {
        Meta(shortDate(day.epochDay, l) + ", " + minutes(day.minutes, l))
        Text(l.label("Day ${day.dayNumber}", "День ${day.dayNumber}"), style = StudyType.Headline, color = c.ink)
        if (day.skillIds.isNotEmpty()) Text(day.skillIds.map(skillName).distinct().joinToString(", "), style = StudyType.Body, color = c.inkSoft)
        if (day.activities.isNotEmpty()) Column {
            day.activities.forEach { activity ->
                Hairline()
                Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(kindLabel(activity.kind, l), style = StudyType.Strong, color = c.ink)
                        Text(skillName(activity.skillId) + if (activity.continuation) l.label(" (continued)", " (продолжение)") else "", style = StudyType.Small, color = c.inkSoft)
                    }
                    Text(minutes(activity.minutes, l), style = StudyType.Mono, color = c.inkSoft)
                }
            }
            Hairline()
        }
        if (day.contentExhausted) Text(l.label("No suitable new material is left for this day. Use the library or import an update.", "Для этого дня не осталось подходящих новых материалов. Используйте библиотеку или обновите пакет."), style = StudyType.Small, color = c.inkSoft)
        when {
            day.dayNumber in done -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlyphIcon(Glyph.Check, tint = c.good, size = 18.dp); Text(l.label("Done", "Пройден"), style = StudyType.Strong, color = c.good)
            }
            day.dayNumber == next && !day.contentExhausted -> StudyButton(l.label("Start day ${day.dayNumber}", "Начать день ${day.dayNumber}"),
                { dismiss(); plannedDay(day.dayNumber) }, Modifier.fillMaxWidth(), arrow = true)
            next != null && day.dayNumber > next -> Text(l.label("Opens after day ${day.dayNumber - 1}.", "Откроется после дня ${day.dayNumber - 1}."), style = StudyType.Small, color = c.inkSoft)
        }
    }
}
