package com.tomilov.stylishsat.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.tomilov.stylishsat.*
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.LocalReducedMotion
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyMotion
import com.tomilov.stylishsat.ui.theme.StudyType
import kotlinx.coroutines.delay
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

@Composable
fun TodayScreen(s: StudyUiState, vm: StudyViewModel, begin: (ContentSplit, String?) -> Unit, plannedDay: (Int) -> Unit, openPaper: (String) -> Unit,
    continueRevision: (String) -> Unit, followUps: () -> Unit, shortPractice: () -> Unit,
    shortDiagnostic: () -> Unit, focused: (ExamFocus) -> Unit, openNotebook: () -> Unit, openDraft: (String) -> Unit, resume: () -> Unit) {
    val rhythm = rememberRhythm(s)
    val mistakes = remember(s.attempts, s.exam, s.marks, s.notebook) { s.openMistakes }
    val examIn = s.daysToExam?.takeIf { it in 0..2 }
    val idle = s.session?.finished != false
    val away = idle && examIn == null && StudyRhythm.daysAway(rhythm.secondsByDay.keys, rhythm.today)?.let { it >= 7 } == true
    var intensiveSheet by rememberSaveable { mutableStateOf(false) }
    var choosePracticeValue by rememberSaveable { mutableStateOf(false) }
    var dayDetail by rememberSaveable { mutableStateOf<Int?>(null) }
    var planSheetValue by rememberSaveable { mutableStateOf(false) }
    var timedValue by rememberSaveable { mutableStateOf(false) }
    val plan = s.plan
    // Yesterday's intensive waits behind the daily course until the learner chooses it again, for this day only.
    var continuedValue by rememberSaveable { mutableStateOf<String?>(null) }
    val intensiveKey = "${plan?.id}:${s.today}"
    val pastIntensive = plan?.mode == PlanMode.INTENSIVE && plan.createdEpochDay < s.today && continuedValue != intensiveKey
    val openPlan = { planSheetValue = true }
    Column(Modifier.fillMaxSize().verticalScroll(rememberTabScroll()).padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 32.dp).contentWidth(),
        verticalArrangement = Arrangement.spacedBy(24.dp)) {
        WeekStrip(s, rhythm)
        examIn?.let { ExamSoon(s, it, mistakes, openNotebook, Modifier.rise(1)) }
        if (away) WelcomeBack(s, shortPractice, Modifier.rise(1))
        heroModel(s, vm, begin, plannedDay, openPaper, shortDiagnostic, resume, if (pastIntensive) ({ continuedValue = intensiveKey }) else null)
            ?.let { Hero(it, Modifier.rise(1, 28.dp)) }
        if (idle && !away && examIn != 0) QuickExamRound(s, rhythm.today, shortPractice)
        TodayMeter(s, rhythm, openPlan, Modifier.rise(2))
        s.journal?.let { JournalStrip(it, s.language, rhythm.today) }
        // With nothing fresh left there is nothing to confirm; starting explains why.
        QuickRow(s, vm, { if (s.timedCheck().isEmpty()) begin(ContentSplit.ASSESSMENT, null) else timedValue = true }, { choosePracticeValue = true }, Modifier.rise(3)) { intensiveSheet = true }
        Drafts(s, vm, openDraft, Modifier.rise(4))
        RevisionDrafts(s, continueRevision)
        FollowUps(s, followUps)
        if (mistakes > 0 && examIn == null) MistakesRow(mistakes, s.language, openNotebook)
        ExportHint(s, vm)
        if (plan?.mode == PlanMode.INTENSIVE && !pastIntensive) {
            Column(Modifier.rise(5), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                IntensiveTimeline(s, vm, plan)
                IntensiveSupport(s, vm, begin, resume)
                StudyButton(s.language.label("Back to the daily course", "Вернуться к ежедневному курсу"), { vm.makePlan() }, Modifier.fillMaxWidth(), tone = Tone.Line)
            }
        } else if (plan?.mode == PlanMode.COURSE && plan.days.isNotEmpty()) Route(s, plan, openPlan, Modifier.rise(5)) { dayDetail = it }
    }
    if (choosePracticeValue) ExamPracticeSheet(s, rhythm.today,
        adaptive = { choosePracticeValue = false; begin(ContentSplit.PRACTICE, null) },
        focused = { choice -> choosePracticeValue = false; focused(choice) },
        close = { choosePracticeValue = false })
    if (intensiveSheet) IntensiveSheet(s, vm) { intensiveSheet = false }
    if (planSheetValue) PlanSheet(s, vm) { planSheetValue = false }
    if (timedValue) {
        val items = remember(s.history, s.exam, s.papers, s.priorities) { s.timedCheck() }
        if (items.isNotEmpty()) TimedCheckSheet(s, items, { begin(ContentSplit.ASSESSMENT, null) }) { timedValue = false }
    }
    val detail = dayDetail
    if (detail != null && plan?.mode == PlanMode.COURSE) DaySheet(s, plan, detail, plannedDay) { dayDetail = null }
}

/** Moves the shown day at midnight and after a time zone change while the app stays open. */
@Composable
internal fun FollowTheDay(vm: StudyViewModel) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(vm, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                vm.refreshDay()
                // The clock itself can be changed, so midnight is never awaited in one step.
                delay(vm.untilTomorrow().coerceIn(1_000, 600_000))
            }
        }
    }
}

@Composable
internal fun WeekStrip(s: StudyUiState, rhythm: Rhythm) {
    val l = s.language
    val c = Study.colors
    val totals = remember(s.attempts, s.exam, rhythm) { StudyRhythm.totals(s.examAttempts, ZoneId.systemDefault(), rhythm.secondsByDay) }
    var openDayValue by rememberSaveable { mutableStateOf<Long?>(null) }
    val today = LocalDate.ofEpochDay(rhythm.today)
    val monday = today.with(DayOfWeek.MONDAY)
    Row(Modifier.fillMaxWidth()) {
        (0L..6L).forEach { offset ->
            val date = monday.plusDays(offset)
            val delayMillis = 30 + offset * 28
            val day = date.toEpochDay()
            val studied = day in rhythm.secondsByDay
            val isToday = day == rhythm.today
            val future = day > rhythm.today
            Column(Modifier.weight(1f).tapSurface(RoundedCornerShape(16.dp), c.paper, enabled = !future) { openDayValue = day }
                .semantics { contentDescription = shortDate(day, l) + if (future) "" else ": " + dayLine(totals[day], l) }.padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Meta(date.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, l.locale()).take(2), color = if (isToday) c.ink else c.inkSoft)
                Box(Modifier.popIn(delayMillis, 0.4f).size(38.dp).clip(CircleShape)
                    .background(if (studied) c.marker else if (future) Color.Transparent else c.sunken)
                    .then(when {
                        isToday && !studied -> Modifier.border(2.dp, c.ink, CircleShape)
                        future -> Modifier.border(1.dp, c.line, CircleShape)
                        else -> Modifier
                    }), contentAlignment = Alignment.Center) {
                    if (studied) GlyphIcon(Glyph.Check, Modifier.popIn(delayMillis + 120, 0.2f), tint = c.onMarker, size = 18.dp)
                    else Text("${date.dayOfMonth}", style = StudyType.Mono.copy(fontSize = 13.sp), color = if (future) c.inkFaint else c.inkSoft)
                }
            }
        }
    }
    openDayValue?.let { day -> StudiedDaySheet(day, totals[day], l) { openDayValue = null } }
}

/** What the hero offers; [key] names the offer so the card morphs only when the next step really changes. */
private class HeroModel(
    val key: String,
    val label: String,
    val title: String,
    val action: String,
    val onAction: () -> Unit,
    val detail: String? = null,
    val marks: List<Mark>? = null,
    val secondary: Pair<String, () -> Unit>? = null,
)

/** Exactly one next step, always in the same place. */
private fun heroModel(s: StudyUiState, vm: StudyViewModel, begin: (ContentSplit, String?) -> Unit, plannedDay: (Int) -> Unit, openPaper: (String) -> Unit, shortDiagnostic: () -> Unit, resume: () -> Unit,
    continueIntensive: (() -> Unit)?): HeroModel? {
    val l = s.language
    val pack = s.pack ?: return null
    val session = s.session?.takeIf { !it.finished }
    val section = s.paper
    val plan = s.plan
    val skillName = { id: String -> pack.skills.find { it.id == id }?.title?.text(l) ?: id }
    return when {
        session != null -> HeroModel("session:${session.id}",
            l.label("In progress", "В процессе") + ": " + modeLabel(session.mode, l),
            session.courseDay?.let { l.label("Day $it", "День $it") } ?: session.exercise?.let { skillName(it.skillId) } ?: modeLabel(session.mode, l),
            l.label("Continue", "Продолжить"), resume,
            detail = l.label("Step ${session.index + 1} of ${session.stepCount}", "Шаг ${session.index + 1} из ${session.stepCount}"),
            marks = sessionMarks(s, session))
        section != null -> HeroModel("section:${section.id}",
            l.label("In progress", "В процессе") + ": " + if (section.strict) l.label("Exam conditions", "Экзаменационный режим") else l.label("Section", "Секция"),
            section.part?.title?.studyText() ?: l.label("Section", "Секция"),
            l.label("Continue", "Продолжить"), { openPaper(section.id) },
            detail = section.part?.let { l.label("${section.answered(it)} of ${it.exercises.size} answered", "Отвечено ${section.answered(it)} из ${it.exercises.size}") })
        plan?.mode == PlanMode.INTENSIVE -> {
            val block = plan.blocks.firstOrNull { !it.completed }
            if (block == null) HeroModel("intensive:${plan.id}:done", l.label("Intensive", "Интенсив"), l.label("Every block done.", "Все блоки пройдены."),
                l.label("Back to the daily course", "Вернуться к курсу"), { vm.makePlan() })
            else if (continueIntensive != null) HeroModel("intensive:${plan.id}:earlier", l.label("Intensive", "Интенсив") + ", " + shortDate(plan.createdEpochDay, l),
                l.label("Unfinished intensive", "Незаконченный интенсив"), l.label("Back to the daily course", "Вернуться к курсу"), { vm.makePlan() },
                detail = l.label("Your course is saved where you left it.", "Курс сохранён на том же месте."),
                secondary = l.label("Continue the intensive", "Продолжить интенсив") to continueIntensive)
            else {
                val label = l.label("Intensive: next block", "Интенсив: следующий блок") + ", " + minutes(block.minutes, l)
                val priorities = plan.prioritySkillIds.take(3).map(skillName)
                val mode = when (block.type) {
                    PlanBlockType.DIAGNOSTIC -> ContentSplit.DIAGNOSTIC
                    PlanBlockType.LESSON_PRACTICE -> ContentSplit.PRACTICE
                    PlanBlockType.TIMED_CHECK -> ContentSplit.ASSESSMENT
                    else -> null
                }
                if (mode != null) HeroModel("intensive:${block.id}", label, blockTitle(block.type, l), l.label("Start", "Начать"), { begin(mode, null) },
                    detail = priorities.takeIf { it.isNotEmpty() }?.joinToString(", "),
                    secondary = l.label("Mark block done", "Отметить блок") to { vm.completeBlock(block.id) })
                else if (block.type == PlanBlockType.REVIEW && s.shortPractice(s.today) != null)
                    HeroModel("review:${block.id}", label, blockTitle(block.type, l), l.label("Revisit a priority", "Повторить главное"),
                        { vm.startShortPractice(); if (vm.state.value.session?.finished == false) resume() },
                        detail = l.label("Try fresh questions on the same skills. Review your earlier work below.",
                            "Попробуйте другие задания по тем же темам. Ниже можно разобрать прошлые ответы."),
                        secondary = l.label("Mark block done", "Отметить блок") to { vm.completeBlock(block.id) })
                else HeroModel("intensive:${block.id}", label, blockTitle(block.type, l), l.label("Done", "Готово"), { vm.completeBlock(block.id) },
                    detail = when (block.type) {
                        PlanBlockType.BREAK -> l.label("Step away from the screen. Water, stretch, then pick one mistake to watch for.", "Отойдите от экрана. Вода, разминка, затем выберите одну ошибку, за которой будете следить.")
                        PlanBlockType.REVIEW -> l.label("Your recent errors are below.", "Ваши последние ошибки — ниже.")
                        else -> l.label("The checklist is below.", "Чек-лист — ниже.")
                    })
            }
        }
        // The card for the exam day replaces the usual next step.
        s.daysToExam == 0 -> null
        !s.profile.diagnosticCompleted -> {
            val remaining = StudyPlanner.remainingDiagnostic(pack, s.exam, s.examAttempts)
            val left = remaining.size
            val slice = if (s.exam == Exam.SAT) 4 else 1
            val started = s.examAttempts.any { it.split == ContentSplit.DIAGNOSTIC }
            HeroModel("diagnostic:$left", if (started) l.label("Pick up where you left off", "Продолжите с места остановки")
                else l.label("Find your starting point", "Найдите точку старта"),
                l.label("Diagnostic", "Диагностика"),
                if (started) l.label("Continue diagnostic", "Продолжить диагностику") else l.label("Start diagnostic", "Пройти диагностику"),
                { begin(ContentSplit.DIAGNOSTIC, null) },
                detail = if (s.exam == Exam.SAT) l.label("$left questions left across ${remaining.distinctBy { it.skillId }.size} domains. Skip anything unfamiliar.",
                    "Осталось заданий: $left. Тем: ${remaining.distinctBy { it.skillId }.size}. Незнакомые можно пропустить.")
                    else remaining.joinToString(", ") { skillName(it.skillId) },
                secondary = if (left <= slice) null else
                    (if (s.exam == Exam.SAT) l.label("Just 4 questions", "Только 4 вопроса") else l.label("One skill for now", "Пока один навык")) to shortDiagnostic)
        }
        plan == null -> {
            val left = s.profile.examDateEpochDay?.let { it - s.today }?.takeIf { it > 0 }
            HeroModel("route", l.label("Next", "Дальше"),
                if (left != null) l.label("Your route to exam day", "Маршрут до дня экзамена") else l.label("Your 28-day route", "Маршрут на 28 дней"),
                l.label("Build route", "Составить маршрут"), { vm.makePlan() },
                detail = if (left != null) l.days(left.toInt()) + ", " + l.label("${s.profile.dailyMinutes} min a day, shaped by your date, goal and known result.", "${s.profile.dailyMinutes} мин в день с учётом даты, цели и известного результата.")
                    else l.label("${s.profile.dailyMinutes} min a day. Set your exam date and the route will fit it.", "${s.profile.dailyMinutes} мин в день. Укажите дату экзамена, и маршрут подстроится под неё."))
        }
        else -> {
            val done = s.courseProgress[s.exam]?.takeIf { it.planId == plan.id }?.completedDays.orEmpty()
            val day = plan.days.firstOrNull { it.dayNumber !in done }
            if (day != null && !day.contentExhausted) {
                val names = day.skillIds.map(skillName).distinct()
                val kinds = day.activities.groupingBy { it.kind }.eachCount()
                HeroModel("day:${plan.id}:${day.dayNumber}",
                    l.label("Day ${day.dayNumber} of ${plan.days.size}", "День ${day.dayNumber} из ${plan.days.size}") + ", " + minutes(day.minutes, l),
                    (names.take(2).joinToString(", ") + if (names.size > 2) " +${names.size - 2}" else "").ifBlank { l.label("Day ${day.dayNumber}", "День ${day.dayNumber}") },
                    l.label("Start day ${day.dayNumber}", "Начать день ${day.dayNumber}"), { plannedDay(day.dayNumber) },
                    detail = kinds.takeIf { it.isNotEmpty() }?.let { ActivityKind.entries.filter { kind -> kind in it }.joinToString(", ") { kind -> "${kindLabel(kind, l)} ×${it.getValue(kind)}" } })
            } else HeroModel("practice", if (day == null) l.label("Route complete", "Маршрут пройден") else l.label("Practice", "Практика"),
                l.label("Adaptive practice", "Адаптивная практика"), l.label("Practise", "Практиковаться"), { begin(ContentSplit.PRACTICE, null) },
                detail = l.label("Picked from your weakest skills and due reviews.", "Подобрано по слабым навыкам и повторениям."),
                secondary = if (s.nextRouteReady) l.label("Plan the next 28 days", "Спланировать следующие 28 дней") to { vm.nextRoute() } else null)
        }
    }
}

/** The card stays put while its content morphs: the old step lifts away and the next one rises in. */
@Composable
private fun Hero(model: HeroModel, modifier: Modifier = Modifier) {
    val c = Study.colors
    val reduced = LocalReducedMotion.current
    AnimatedContent(model, modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(c.hero), contentKey = { it.key }, transitionSpec = {
        (if (reduced) fadeIn(StudyMotion.fade(180)) togetherWith fadeOut(StudyMotion.fade(90))
        else (fadeIn(StudyMotion.fade(200, 40)) + slideInVertically(StudyMotion.page) { it / 4 }) togetherWith
            (fadeOut(StudyMotion.fade(80)) + slideOutVertically(StudyMotion.page) { -it / 6 })) using SizeTransform { _, _ -> StudyMotion.size }
    }, label = "hero") { m ->
        Column(Modifier.fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Meta(m.label, color = c.onHeroSoft)
            Text(m.title, color = c.onHero, maxLines = 3, overflow = TextOverflow.Ellipsis,
                style = if (m.title.length > 28) StudyType.Headline.copy(fontSize = 25.sp, lineHeight = 29.sp, letterSpacing = (-0.6).sp) else StudyType.Headline)
            m.marks?.let { Spacer(Modifier.height(2.dp)); StepTrack(it, onHero = true, reveal = true) }
            m.detail?.let { Text(it, style = StudyType.Small, color = c.onHeroSoft, maxLines = 3, overflow = TextOverflow.Ellipsis) }
            Spacer(Modifier.height(6.dp))
            StudyButton(m.action, m.onAction, Modifier.fillMaxWidth(), tone = Tone.Marker, arrow = true)
            m.secondary?.let { (text, action) ->
                Text(text, Modifier.tapSurface(RoundedCornerShape(50), c.hero, onClick = action).padding(vertical = 14.dp, horizontal = 4.dp),
                    style = StudyType.Button.copy(fontSize = 14.sp), color = c.onHeroSoft)
            }
        }
    }
}

@Composable
internal fun TodayMeter(s: StudyUiState, rhythm: Rhythm, openPlan: () -> Unit, modifier: Modifier = Modifier) {
    val l = s.language
    val c = Study.colors
    val goal = s.profile.dailyMinutes.coerceAtLeast(1)
    val seconds = rhythm.secondsByDay[rhythm.today] ?: 0
    // Lessons and reviews are not answer time, so a finished planned day meets the goal by itself.
    val dayDone = s.dayDoneToday
    // Large text needs the whole width, so the countdown moves under the time.
    val stacked = LocalDensity.current.fontScale >= 1.5f
    val reached = seconds >= goal * 60 || dayDone != null
    Row(modifier.fillMaxWidth().tapSurface(RoundedCornerShape(18.dp), c.paper, onClickLabel = l.label("Change plan", "Изменить план"), onClick = openPlan)
        .padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(46.dp), contentAlignment = Alignment.Center) {
            val ring by animateColorAsState(if (reached) c.good else c.ink, StudyMotion.fade(300), label = "ring")
            Ring(if (reached) 1f else seconds.toFloat() / (goal * 60), Modifier.fillMaxSize(), color = ring)
            if (reached) GlyphIcon(Glyph.Check, Modifier.popIn(500, 0.2f), tint = c.good, size = 18.dp)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            CountUp(seconds, StudyType.Title, format = { "${clock(it)} / ${minutes(goal, l)}" })
            Meta(l.label("Answer time today", "Время ответов сегодня"))
            dayDone?.let { Meta(l.label("Day $it done", "День $it пройден"), color = c.good) }
            if (s.exam.isExam && stacked) Column(Modifier.padding(top = 8.dp)) { ExamCountdown(s.daysToExam, l) }
        }
        if (s.exam.isExam && !stacked) Column(Modifier.padding(start = 12.dp), horizontalAlignment = Alignment.End) { ExamCountdown(s.daysToExam, l) }
    }
}

@Composable
private fun ExamCountdown(days: Int?, l: Language) {
    val c = Study.colors
    when {
        days == null -> Text(l.label("Set exam date", "Указать дату"), Modifier.clip(RoundedCornerShape(50)).background(c.sunken).padding(horizontal = 14.dp, vertical = 10.dp),
            style = StudyType.Button.copy(fontSize = 14.sp), color = c.ink)
        days > 0 -> {
            CountUp(days, StudyType.Numeral.copy(fontSize = 26.sp, lineHeight = 28.sp))
            Meta(l.form(days, "day to exam", "days to exam", "день до экзамена", "дня до экзамена", "дней до экзамена"))
        }
        days == 0 -> Meta(l.label("Exam today", "Экзамен сегодня"), color = c.ink)
        else -> Meta(l.label("Exam date passed", "Дата экзамена прошла"))
    }
}

@Composable
private fun QuickRow(s: StudyUiState, vm: StudyViewModel, timed: () -> Unit, choose: () -> Unit, modifier: Modifier = Modifier, openIntensive: () -> Unit) {
    val l = s.language
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        QuickTile(Glyph.Today, l.label("Practice", "Практика"), l.label("Choose focus", "Выбор темы"), Modifier.weight(1f), choose)
        QuickTile(Glyph.Clock, l.label("Timed", "На время"), l.label("Fresh items", "Новые задания"), Modifier.weight(1f), timed)
        if (s.plan?.mode == PlanMode.INTENSIVE) QuickTile(Glyph.Calendar, l.label("Course", "Курс"), l.label("Daily route", "Каждый день"), Modifier.weight(1f)) { vm.makePlan() }
        else QuickTile(Glyph.Bolt, l.label("Intensive", "Интенсив"), l.label("2, 4 or 6 h", "2, 4 или 6 ч"), Modifier.weight(1f), onClick = openIntensive)
    }
}

@Composable
private fun QuickTile(glyph: Glyph, title: String, detail: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = Study.colors
    Column(modifier.fillMaxHeight().tapSurface(RoundedCornerShape(20.dp), c.raised, onClick = onClick).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        GlyphIcon(glyph, size = 22.dp, filled = glyph == Glyph.Bolt)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = StudyType.Strong, color = c.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, style = StudyType.Small.copy(fontSize = 12.sp, lineHeight = 16.sp), color = c.inkSoft, maxLines = 2)
        }
    }
}

@Composable
fun SectionLabel(title: String, modifier: Modifier = Modifier, trailing: String? = null) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Meta(title, Modifier.semantics { heading() }, color = Study.colors.ink)
        Spacer(Modifier.weight(1f))
        trailing?.let { Meta(it) }
    }
}

fun kindLabel(kind: ActivityKind, l: Language) = when (kind) {
    ActivityKind.LESSON -> l.label("Lesson", "Урок")
    ActivityKind.REVIEW -> l.label("Review", "Разбор")
    ActivityKind.PRACTICE -> l.label("Practice", "Практика")
    ActivityKind.ASSESSMENT -> l.label("Fresh check", "Проверка")
}

fun modeLabel(mode: ContentSplit, l: Language) = when (mode) {
    ContentSplit.DIAGNOSTIC -> l.label("Diagnostic", "Диагностика")
    ContentSplit.PRACTICE -> l.label("Practice", "Практика")
    ContentSplit.ASSESSMENT -> l.label("Timed check", "Проверка на время")
}
