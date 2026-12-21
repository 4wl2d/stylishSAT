package com.tomilov.stylishsat.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.LocalReducedMotion
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyMotion
import com.tomilov.stylishsat.ui.theme.StudyType
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch

fun Language.label(en: String, ru: String) = if (this == Language.RU) ru else en

// Old papers and exercises are immutable. Format only the displayed copy; keep stored keys intact.
internal fun String.studyText(): String {
    val legacy = 0xB7.toChar()
    if (legacy !in this) return this
    return replace(" $legacy Module ", ", Module ").replace("Вт${legacy}ч", "Вт ч").replace(legacy, '×')
}

enum class Tab { Today, Library, Exam, Progress }

private enum class Screen { Splash, Failed, Onboarding, Session, Paper, Revision, Review, Notebook, Settings, Tabs }

@Composable
fun StudyApp(vm: StudyViewModel) {
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshDay() }
    val s by vm.state.collectAsStateWithLifecycle()
    CompositionLocalProvider(LocalReducedMotion provides (LocalReducedMotion.current || s.settings.reduceMotion)) { StudyShell(s, vm) }
}

@Composable
private fun StudyShell(s: StudyUiState, vm: StudyViewModel) {
    var tab by rememberSaveable { mutableStateOf(Tab.Today) }
    var practice by rememberSaveable { mutableStateOf(false) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var paperIdValue by rememberSaveable { mutableStateOf<String?>(null) }
    var revisionWorkValue by rememberSaveable { mutableStateOf<String?>(null) }
    var reviewAttemptValue by rememberSaveable { mutableStateOf<String?>(null) }
    var notebookOpen by rememberSaveable { mutableStateOf(false) }
    val l = s.language
    val c = Study.colors
    val reduced = LocalReducedMotion.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val haptic = LocalHapticFeedback.current
    var pendingSwitchValue by remember(s.exam) { mutableStateOf<(() -> Unit)?>(null) }
    val activeSession = { vm.state.value.session?.finished == false }
    fun launchRound(action: () -> Unit) {
        if (activeSession()) pendingSwitchValue = action
        else {
            action()
            practice = activeSession()
            if (practice) settingsOpen = false
        }
    }
    val begin: (ContentSplit, String?) -> Unit = { mode, skill -> launchRound { vm.startSession(mode, skill) } }
    val visit: (RoamTarget) -> Unit = { target -> launchRound { target.open(vm) } }
    val focused: (ExamFocus) -> Unit = { focus -> launchRound { vm.startFocus(focus) } }
    val shortPractice = {
        vm.startShortPractice()
        practice = activeSession()
    }
    val shortDiagnostic = {
        vm.startSession(ContentSplit.DIAGNOSTIC, shortDiagnostic = true)
        practice = activeSession()
    }
    val plannedDay: (Int) -> Unit = { day -> vm.startPlannedDay(day); if (activeSession()) practice = true }
    val openPaper: (String) -> Unit = { id -> paperIdValue = id; settingsOpen = false }
    val openRevision: (String) -> Unit = { attemptId -> vm.review.beginRevision(attemptId)?.let { revisionWorkValue = it; settingsOpen = false } }
    val continueRevision: (String) -> Unit = { workId -> revisionWorkValue = workId }
    val openAttempt: (String) -> Unit = { id -> reviewAttemptValue = id }
    val scope = rememberCoroutineScope()
    val followUps: () -> Unit = {
        launchRound {
            scope.launch {
                if (vm.startFollowUps()) {
                    practice = true
                    notebookOpen = false
                    reviewAttemptValue = null
                }
            }
        }
    }
    val startSection: (String, String, Boolean) -> Unit = { skill, source, strict -> vm.sittings.startSection(skill, source, strict)?.let(openPaper) }
    val onboarding = !s.loading && s.pack != null && !s.settings.onboarded && s.attempts.isEmpty() &&
        s.sessions.isEmpty() && s.plans.isEmpty() && s.dailyPlans.isEmpty()
    val screen = when {
        s.pack == null -> if (s.loading) Screen.Splash else Screen.Failed
        // A draft being restored keeps loading visible; the old finished session must not flash first.
        revisionWorkValue?.let { work -> s.revisions.values.any { it.exam == s.exam && it.workId == work } } == true && !s.loading -> Screen.Revision
        paperIdValue?.let { s.papers[it]?.exam == s.exam } == true && !s.loading -> Screen.Paper
        reviewAttemptValue?.let { id -> s.attempts.any { it.exam == s.exam && it.id == id } } == true && !practice -> Screen.Review
        notebookOpen && !practice -> Screen.Notebook
        practice && s.session != null && !s.loading -> Screen.Session
        onboarding -> Screen.Onboarding
        settingsOpen -> Screen.Settings
        else -> Screen.Tabs
    }
    val back = rememberBackGesture()
    PredictiveBack(back, Screen.Session, screen == Screen.Session) { practice = false }
    BackHandler(screen == Screen.Paper) { paperIdValue = null }
    BackHandler(screen == Screen.Revision) { revisionWorkValue = null }
    BackHandler(screen == Screen.Review) { reviewAttemptValue = null }
    BackHandler(screen == Screen.Notebook) { notebookOpen = false }
    PredictiveBack(back, Screen.Settings, screen == Screen.Settings) { settingsOpen = false }
    BackHandler(screen == Screen.Tabs && tab != Tab.Today) { tab = Tab.Today }
    val tabs = rememberSaveableStateHolder()

    // Behind a page that follows the back gesture, the backdrop darkens a little so the page edge stays visible.
    Box(Modifier.fillMaxSize().drawBehind { drawRect(lerp(c.paper, c.sunken, back.depth)) }) {
        AnimatedContent(screen, transitionSpec = { screenTransition(reduced, rtl) }, label = "screen") { target ->
            // Cutouts and side navigation bars take their space once here; pages only handle top and bottom.
            Box(Modifier.fillMaxSize().followBack(back, target).background(c.paper)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
                when (target) {
                    Screen.Splash -> Splash()
                    Screen.Failed -> Box(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), contentAlignment = Alignment.Center) {
                        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            Text(s.error ?: l.label("Content unavailable", "Материалы недоступны"), style = StudyType.Body, color = c.ink)
                            StudyButton(l.label("Try again", "Попробовать снова"), vm::retryLoad)
                        }
                    }
                    Screen.Onboarding -> OnboardingScreen(s, vm) { short ->
                        when {
                            !s.exam.isExam -> visit(RoamTarget())
                            short -> shortDiagnostic()
                            else -> begin(ContentSplit.DIAGNOSTIC, null)
                        }
                    }
                    Screen.Session -> StudyText(s.settings.textSize) { SessionScreen(s, vm, Modifier.fillMaxSize(), openRevision,
                        close = { practice = false; tab = Tab.Today },
                        again = {
                            val current = vm.state.value
                            when {
                                !current.exam.isExam -> vm.startRoam()
                                current.session?.mode == ContentSplit.DIAGNOSTIC && !current.profile.diagnosticCompleted ->
                                    vm.startSession(ContentSplit.DIAGNOSTIC, shortDiagnostic = true)
                                else -> vm.startShortPractice()
                            }
                            practice = activeSession()
                        }) }
                    Screen.Revision -> StudyText(s.settings.textSize) { RevisionScreen(s, vm, revisionWorkValue.orEmpty()) { revisionWorkValue = null } }
                    Screen.Review -> StudyText(s.settings.textSize) { AttemptReviewScreen(s, vm, reviewAttemptValue.orEmpty(), openRevision) { reviewAttemptValue = null } }
                    Screen.Notebook -> NotebookScreen(s, vm, openAttempt, followUps) { notebookOpen = false }
                    Screen.Paper -> StudyText(s.settings.textSize) { PaperScreen(s, vm, paperIdValue.orEmpty(), openRevision) {
                        // An exam paper returns to the Exam tab; a section returns to where it was opened.
                        if (s.papers[paperIdValue.orEmpty()]?.kind?.let { it != PaperKind.SECTION } == true) tab = Tab.Exam
                        paperIdValue = null
                    } }
                    Screen.Settings -> SettingsScreen(s, vm) { settingsOpen = false }
                    Screen.Tabs -> Column(Modifier.fillMaxSize()) {
                        TopBar(s, onStreak = { tab = Tab.Progress }, onSettings = { settingsOpen = true }) { mode ->
                            if (mode != s.exam) { tab = Tab.Today; vm.selectExam(mode) }
                        }
                        AnimatedContent(tab, Modifier.weight(1f), transitionSpec = { tabTransition(reduced, rtl) }, label = "tab") { shown ->
                            tabs.SaveableStateProvider("${s.exam.name}.${shown.name}") {
                                // Switching exam rebuilds the tab, so its content arrives fresh instead of swapping in place.
                                key(s.exam) {
                                    when (shown) {
                                        Tab.Today -> if (s.exam.isExam) {
                                            TodayScreen(s, vm, begin, plannedDay, openPaper, continueRevision, followUps,
                                                shortPractice, shortDiagnostic, focused) { practice = true }
                                        } else RoamToday(s, vm, visit, { practice = true }, { tab = Tab.Library }, continueRevision, followUps)
                                        Tab.Library -> if (s.exam.isExam) LibraryScreen(s, begin, startSection, openPaper)
                                            else ExplorePage(s, visit)
                                        Tab.Exam -> if (s.exam.isExam) ExamScreen(s, vm, openPaper)
                                            else PhrasebookPage(s, visit, { tab = Tab.Library })
                                        Tab.Progress -> ProgressScreen(s, openRevision, openAttempt) { notebookOpen = true }
                                    }
                                }
                            }
                        }
                        BottomBar(tab, l, s.exam.isExam) {
                            if (it != tab) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            tab = it
                        }
                    }
                }
            }
        }
        LoadingVeil(s.loading && s.pack != null)
        // Above the tab bar or the session's action buttons, never on top of them.
        NoticeBar(s.notice, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding()
            .padding(bottom = if (screen == Screen.Tabs) 68.dp else if (screen == Screen.Settings) 0.dp else 76.dp), vm::dismissNotice)
    }
    pendingSwitchValue?.let { next ->
        AlertDialog(onDismissRequest = { pendingSwitchValue = null }, containerColor = c.paper,
            title = { Text(l.label("Switch activities?", "Сменить занятие?"), style = StudyType.Title, color = c.ink) },
            text = { Text(l.label("Your current round will end. You can return to any unfinished answer from Today.",
                "Текущий раунд завершится. К черновику можно вернуться на вкладке «Сегодня»."), color = c.ink) },
            confirmButton = { TextButton(onClick = {
                pendingSwitchValue = null
                if (vm.finishForNow()) launchRound(next)
            }) { Text(l.label("Save and switch", "Сохранить и перейти"), color = c.ink) } },
            dismissButton = { TextButton(onClick = { pendingSwitchValue = null; practice = true }) {
                Text(l.label("Continue current session", "Продолжить занятие"), color = c.ink)
            } })
    }
    s.error?.takeIf { s.pack != null }?.let { message ->
        AlertDialog(onDismissRequest = vm::clearError, containerColor = c.paper, textContentColor = c.ink,
            text = { Text(message, style = StudyType.Body) },
            confirmButton = { TextButton(onClick = vm::clearError) { Text("OK", style = StudyType.Button, color = c.ink) } })
    }
}

/**
 * Pages move along the path the learner takes: a session rises over Today and sinks back, Settings pushes in
 * from the side, everything else fades through. Reduced motion keeps only short fades.
 */
private fun AnimatedContentTransitionScope<Screen>.screenTransition(reduced: Boolean, rtl: Boolean): ContentTransform {
    val from = initialState
    val to = targetState
    val side = if (rtl) -1 else 1
    if (reduced || from == Screen.Splash || from == Screen.Failed || to == Screen.Failed)
        return fadeIn(StudyMotion.fade(200)) togetherWith fadeOut(StudyMotion.fade(120))
    return when {
        to == Screen.Session ->
            (slideInVertically(StudyMotion.page) { it / 6 } + fadeIn(StudyMotion.fade(140)) + scaleIn(StudyMotion.settle(), 0.97f)) togetherWith
                (fadeOut(StudyMotion.fade(180)) + scaleOut(StudyMotion.settle(), 0.94f))
        from == Screen.Session ->
            ((fadeIn(StudyMotion.fade(200)) + scaleIn(StudyMotion.settle(), 0.94f)) togetherWith
                (slideOutVertically(StudyMotion.page) { it / 5 } + fadeOut(StudyMotion.fade(160)))).apply { targetContentZIndex = -1f }
        to == Screen.Settings ->
            slideInHorizontally(StudyMotion.page) { side * it } togetherWith
                (slideOutHorizontally(StudyMotion.page) { -side * it / 5 } + fadeOut(StudyMotion.fade(220)))
        from == Screen.Settings ->
            ((slideInHorizontally(StudyMotion.page) { -side * it / 5 } + fadeIn(StudyMotion.fade(160))) togetherWith
                slideOutHorizontally(StudyMotion.page) { side * it }).apply { targetContentZIndex = -1f }
        else -> (fadeIn(StudyMotion.fade(220, 60)) + scaleIn(StudyMotion.settle(), 0.97f)) togetherWith fadeOut(StudyMotion.fade(90))
    }
}

/** Tabs fade through with a short slide toward the tab that was tapped. */
private fun AnimatedContentTransitionScope<Tab>.tabTransition(reduced: Boolean, rtl: Boolean): ContentTransform {
    if (reduced) return fadeIn(StudyMotion.fade(160, 40)) togetherWith fadeOut(StudyMotion.fade(80))
    val direction = (if (targetState.ordinal > initialState.ordinal) 1 else -1) * (if (rtl) -1 else 1)
    return (slideInHorizontally(StudyMotion.page) { direction * it / 8 } + fadeIn(StudyMotion.fade(200, 50))) togetherWith
        (slideOutHorizontally(StudyMotion.page) { -direction * it / 14 } + fadeOut(StudyMotion.fade(80)))
}

@Composable
private fun Splash() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Wordmark(Modifier.popIn(from = 0.9f)) }
}

@Composable
fun Wordmark(modifier: Modifier = Modifier) {
    MarkedText("stylishSAT", StudyType.Headline.copy(fontSize = 36.sp), modifier)
}

/** Blocks input at once, but only becomes visible if loading lasts long enough to notice. */
@Composable
private fun LoadingVeil(visible: Boolean) {
    val c = Study.colors
    AnimatedVisibility(visible, enter = fadeIn(tween(200, delayMillis = 280)), exit = fadeOut(StudyMotion.fade(120))) {
        Box(Modifier.fillMaxSize().background(c.paper.copy(alpha = 0.7f))
            .clickable(remember { MutableInteractionSource() }, indication = null) {}, contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(28.dp), color = c.ink, strokeWidth = 2.5.dp)
        }
    }
}

/** Streak and minute totals, recomputed only when saved attempts or the exam change. */
data class Rhythm(
    val today: Long,
    val secondsByDay: Map<Long, Int>,
    val streak: Int,
    val todayMinutes: Int,
) { val studiedToday get() = today in secondsByDay }

@Composable
fun rememberRhythm(s: StudyUiState): Rhythm {
    val today = s.today
    return remember(s.attempts, s.exam, today) {
        val zone = ZoneId.systemDefault()
        val byDay = StudyRhythm.secondsByDay(s.attempts.filter { it.exam == s.exam }, zone)
        Rhythm(today, byDay, StudyRhythm.streak(byDay.keys, today), StudyRhythm.minutes(byDay[today] ?: 0))
    }
}

fun Language.locale(): Locale = if (this == Language.RU) Locale.forLanguageTag("ru") else Locale.ENGLISH

fun shortDate(epochDay: Long, l: Language): String =
    LocalDate.ofEpochDay(epochDay).format(DateTimeFormatter.ofPattern("EEE d MMM", l.locale()))

fun minutes(value: Int, l: Language) = l.label("$value min", "$value мин")

fun clock(seconds: Int): String = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"

@Composable
fun ScreenTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.padding(top = 8.dp, bottom = 4.dp).semantics { heading() }, style = StudyType.Headline, color = Study.colors.ink)
}
