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
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.openWorkTime
import com.tomilov.stylishsat.secondsByDay
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.platform.OpenShortcut
import com.tomilov.stylishsat.platform.ShortcutInbox
import com.tomilov.stylishsat.platform.StudyShortcut
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.LocalReducedMotion
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyMotion
import com.tomilov.stylishsat.ui.theme.StudyType
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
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

/** A screen together with the record it shows, so a closing page keeps its own content until it has left. */
private data class Page(val screen: Screen, val id: String = "")

@Composable
fun StudyApp(vm: StudyViewModel, shortcuts: ShortcutInbox? = null) {
    FollowTheDay(vm)
    val s by vm.state.collectAsStateWithLifecycle()
    val speed = remember(vm, s.settings.playbackSpeed) { PracticeSpeed(s.settings.playbackSpeed) { value -> vm.changeSettings { it.copy(playbackSpeed = value) } } }
    CompositionLocalProvider(LocalReducedMotion provides (LocalReducedMotion.current || s.settings.reduceMotion), LocalPracticeSpeed provides speed) { StudyShell(s, vm, shortcuts) }
}

@Composable
private fun StudyShell(s: StudyUiState, vm: StudyViewModel, shortcuts: ShortcutInbox?) {
    var tab by rememberSaveable { mutableStateOf(Tab.Today) }
    var practice by rememberSaveable { mutableStateOf(false) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var paperIdValue by rememberSaveable { mutableStateOf<String?>(null) }
    var revisionWorkValue by rememberSaveable { mutableStateOf<String?>(null) }
    var reviewAttemptValue by rememberSaveable { mutableStateOf<String?>(null) }
    var reviewListValue by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var notebookOpen by rememberSaveable { mutableStateOf(false) }
    val l = s.language
    val c = Study.colors
    val reduced = LocalReducedMotion.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var reselectedValue by remember { mutableIntStateOf(0) }
    var pendingSwitchValue by remember(s.exam) { mutableStateOf<(() -> Unit)?>(null) }
    val activeSession = { vm.state.value.session?.finished == false }
    /** Anything that ends the open round asks first. */
    fun afterCurrentRound(next: () -> Unit) { if (activeSession()) pendingSwitchValue = next else next() }
    fun launchRound(action: () -> Unit) = afterCurrentRound {
        action()
        practice = activeSession()
        if (practice) settingsOpen = false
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
    val plannedDay: (Int) -> Unit = { day ->
        if (activeSession() && vm.state.value.session?.courseDay == day) practice = true else launchRound { vm.startPlannedDay(day) }
    }
    val openPaper: (String) -> Unit = { id -> paperIdValue = id; settingsOpen = false }
    val openRevision: (String) -> Unit = { attemptId -> vm.review.beginRevision(attemptId)?.let { revisionWorkValue = it; settingsOpen = false } }
    val continueRevision: (String) -> Unit = { workId -> revisionWorkValue = workId }
    /** Starts a paper or a section and opens it; the lambda returns the id of the new run. */
    val launchPaper: (() -> String?) -> Unit = { start -> afterCurrentRound { start()?.let(openPaper) } }
    /** Opens one saved answer inside the list it was chosen from. */
    val openAttempt: (String, List<String>) -> Unit = { id, list -> reviewListValue = list; reviewAttemptValue = id }
    /** The session page opens only once the saved work is back. A draft that cannot open leaves the learner where they were. */
    val openDraft: (String) -> Unit = { key ->
        afterCurrentRound {
            if (vm.resumeDraft(key)) scope.launch {
                vm.state.first { !it.loading }
                practice = activeSession()
            }
        }
    }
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
    var examSectionValue by remember(s.exam) { mutableStateOf<Pair<String, String>?>(null) }
    val startSection: (String, String, Boolean) -> Unit = { skill, source, strict ->
        if (strict) examSectionValue = skill to source else launchPaper { vm.sittings.startSection(skill, source, false) }
    }
    val onboarding = !s.loading && s.pack != null && !s.settings.onboarded && s.attempts.isEmpty() &&
        s.sessions.isEmpty() && s.plans.isEmpty() && s.dailyPlans.isEmpty()
    if (shortcuts != null) OpenShortcut(shortcuts, ready = s.pack != null && !s.loading) { shortcut ->
        val paper = s.paper
        if (onboarding || shortcut == StudyShortcut.CONTINUE && !activeSession() && paper == null) return@OpenShortcut
        // These pages save as they go and would cover the one that was asked for.
        revisionWorkValue = null; reviewAttemptValue = null; paperIdValue = null; settingsOpen = false
        when (shortcut) {
            StudyShortcut.CONTINUE -> if (activeSession()) practice = true else paper?.let { openPaper(it.id) }
            StudyShortcut.SHORT_PRACTICE -> if (s.exam.isExam) launchRound(shortPractice) else visit(RoamTarget())
            StudyShortcut.NOTEBOOK -> { practice = false; notebookOpen = true }
        }
    }
    val screen = when {
        s.pack == null -> if (s.loading) Screen.Splash else Screen.Failed
        // A draft being restored keeps loading visible; the old finished session must not flash first.
        revisionWorkValue?.let { work -> s.revisions.values.any { it.exam == s.exam && it.workId == work } } == true && !s.loading -> Screen.Revision
        // A saved answer opens over the results it came from and returns to them.
        reviewAttemptValue?.let { id -> s.attempts.any { it.exam == s.exam && it.id == id } } == true && !(practice && activeSession()) -> Screen.Review
        paperIdValue?.let { s.papers[it]?.exam == s.exam } == true && !s.loading -> Screen.Paper
        notebookOpen && !practice -> Screen.Notebook
        // Settings can open over a session to download a model, and close back to it.
        settingsOpen && !onboarding -> Screen.Settings
        practice && s.session != null && !s.loading -> Screen.Session
        onboarding -> Screen.Onboarding
        else -> Screen.Tabs
    }
    val page = Page(screen, when (screen) {
        Screen.Revision -> revisionWorkValue.orEmpty()
        Screen.Paper -> paperIdValue.orEmpty()
        Screen.Review -> reviewAttemptValue.orEmpty()
        else -> ""
    })
    // Pages under another page keep their place. A page the learner closed starts fresh next time.
    val pages = rememberSaveableStateHolder()
    fun pageKey(page: Page) = "${page.screen.name}.${if (page.screen == Screen.Notebook) s.exam.name else page.id}"
    fun closePaper() {
        // An exam paper returns to the Exam tab; a section returns to where it was opened.
        val paper = s.papers[paperIdValue.orEmpty()]
        if (paper != null && paper.kind != PaperKind.SECTION) tab = Tab.Exam
        if (paper?.active != true) pages.removeState(pageKey(Page(Screen.Paper, paperIdValue.orEmpty())))
        paperIdValue = null
    }
    // Text kept for a page that was left would be written over a newer version that a backup has brought in since.
    // Turning the phone disposes of the page too but does not leave it, so only a change of the open id counts.
    listOf(Screen.Revision to revisionWorkValue, Screen.Review to reviewAttemptValue).forEach { (kind, id) ->
        val shown = remember { arrayOf(id) }
        SideEffect {
            val left = shown[0]
            shown[0] = id
            if (left != null && left != id) pages.removeState(pageKey(Page(kind, left)))
        }
    }
    fun closeNotebook() { notebookOpen = false; pages.removeState(pageKey(Page(Screen.Notebook))) }
    fun closeSettings() { settingsOpen = false; pages.removeState(pageKey(Page(Screen.Settings))) }
    val updateFound = remember(vm) { vm.updates.state.map { it.release != null } }.collectAsStateWithLifecycle(false).value && s.settings.checkUpdates == true
    val back = rememberBackGesture()
    PredictiveBack(back, Screen.Session, screen == Screen.Session) { practice = false }
    BackHandler(screen == Screen.Paper) { closePaper() }
    BackHandler(screen == Screen.Revision) { revisionWorkValue = null }
    BackHandler(screen == Screen.Review) { reviewAttemptValue = null }
    BackHandler(screen == Screen.Notebook) { closeNotebook() }
    PredictiveBack(back, Screen.Settings, screen == Screen.Settings) { closeSettings() }
    BackHandler(screen == Screen.Tabs && tab != Tab.Today) { tab = Tab.Today }
    val tabs = rememberSaveableStateHolder()

    // Behind a page that follows the back gesture, the backdrop darkens a little so the page edge stays visible.
    Box(Modifier.fillMaxSize().drawBehind { drawRect(lerp(c.paper, c.sunken, back.depth)) }) {
        // The key names the saved state of every page, so it has to be the same after the system has stopped the app. An enum's hash is not.
        AnimatedContent(page, contentKey = ::pageKey, transitionSpec = { screenTransition(initialState.screen, targetState.screen, reduced, rtl) }, label = "screen") { shownPage ->
            val target = shownPage.screen
            // Cutouts and side navigation bars take their space once here; pages only handle top and bottom.
            Box(Modifier.fillMaxSize().followBack(back, target).background(c.paper)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
                pages.SaveableStateProvider(pageKey(shownPage)) { when (target) {
                    Screen.Splash -> Splash()
                    Screen.Failed -> LoadFailedScreen(s, vm)
                    Screen.Onboarding -> OnboardingScreen(s, vm) { short ->
                        when {
                            !s.exam.isExam -> visit(RoamTarget())
                            short -> shortDiagnostic()
                            else -> begin(ContentSplit.DIAGNOSTIC, null)
                        }
                    }
                    Screen.Session -> CompositionLocalProvider(LocalOpenSettings provides { settingsOpen = true }) { StudyText(s.settings.textSize) { SessionScreen(s, vm, Modifier.fillMaxSize(), openRevision, openAttempt,
                        // Closing returns to the page the round was started from.
                        close = { practice = false },
                        again = {
                            val current = vm.state.value
                            when {
                                !current.exam.isExam -> vm.startRoam()
                                current.session?.mode == ContentSplit.DIAGNOSTIC && !current.profile.diagnosticCompleted ->
                                    vm.startSession(ContentSplit.DIAGNOSTIC, shortDiagnostic = true)
                                else -> vm.startShortPractice()
                            }
                            practice = activeSession()
                        }) } }
                    Screen.Revision -> StudyText(s.settings.textSize) { RevisionScreen(s, vm, shownPage.id) { revisionWorkValue = null } }
                    Screen.Review -> StudyText(s.settings.textSize) { AttemptReviewScreen(s, vm, shownPage.id, reviewListValue, { reviewAttemptValue = it }, openRevision) { reviewAttemptValue = null } }
                    Screen.Notebook -> NotebookScreen(s, vm, openAttempt, followUps) { closeNotebook() }
                    Screen.Paper -> StudyText(s.settings.textSize) { PaperScreen(s, vm, shownPage.id, openRevision, openAttempt) { closePaper() } }
                    Screen.Settings -> SettingsScreen(s, vm) { closeSettings() }
                    Screen.Tabs -> TabFrame(tab, l, s.exam.isExam, reselectedValue, { chosen ->
                        if (chosen == tab) reselectedValue++ else {
                            haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            tab = chosen
                        }
                    }) {
                        TopBar(s, updateFound, onStreak = { tab = Tab.Progress }, onSettings = { settingsOpen = true }) { mode ->
                            if (mode != s.exam) { tab = Tab.Today; vm.selectExam(mode) }
                        }
                        AnimatedContent(tab, Modifier.weight(1f), transitionSpec = { tabTransition(reduced, rtl) }, label = "tab") { shown ->
                            tabs.SaveableStateProvider("${s.exam.name}.${shown.name}") {
                                // Switching exam rebuilds the tab, so its content arrives fresh instead of swapping in place.
                                key(s.exam) {
                                    when (shown) {
                                        Tab.Today -> if (s.exam.isExam) {
                                            TodayScreen(s, vm, begin, plannedDay, openPaper, continueRevision, followUps,
                                                shortPractice, shortDiagnostic, focused, { notebookOpen = true }, openDraft) { practice = true }
                                        } else RoamToday(s, vm, visit, { practice = true }, { tab = Tab.Library }, continueRevision, followUps, { notebookOpen = true }, openDraft)
                                        Tab.Library -> if (s.exam.isExam) LibraryScreen(s, vm, begin, startSection, openPaper)
                                            else ExplorePage(s, visit)
                                        Tab.Exam -> if (s.exam.isExam) ExamScreen(s, vm, openPaper, launchPaper)
                                            else PhrasebookPage(s, visit, { tab = Tab.Library })
                                        Tab.Progress -> ProgressScreen(s, vm, openRevision, openAttempt) { notebookOpen = true }
                                    }
                                }
                            }
                        }
                    }
                } }
            }
        }
        LoadingVeil(s.loading && s.pack != null)
        // Above the tab bar or the session's action buttons, never on top of them.
        NoticeBar(s.notice, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding()
            .padding(bottom = when (screen) { Screen.Tabs -> if (tabBarBelow) 68.dp else 0.dp; Screen.Settings -> 0.dp; else -> 76.dp }), vm::dismissNotice)
    }
    BackupHost(s, vm)
    examSectionValue?.let { (skill, source) ->
        SectionStartSheet(s, skill, source, { examSectionValue = null; launchPaper { vm.sittings.startSection(skill, source, true) } }) { examSectionValue = null }
    }
    pendingSwitchValue?.let { next ->
        val day = s.session?.courseDay
        AlertDialog(onDismissRequest = { pendingSwitchValue = null }, containerColor = c.paper,
            title = { Text(l.label("Switch activities?", "Сменить занятие?"), style = StudyType.Title, color = c.ink) },
            text = { Text(if (day != null) l.label("Day $day will be closed. Its unfinished work moves to the next day.",
                "День $day будет закрыт. Незаконченная работа перейдёт на следующий день.")
                else l.label("Your current round will end. You can return to any unfinished answer from Today.",
                "Текущее занятие завершится. К черновику можно вернуться на вкладке «Сегодня»."), color = c.ink) },
            confirmButton = { TextButton(onClick = {
                pendingSwitchValue = null
                if (vm.finishForNow()) next()
            }) { Text(l.label("Save and switch", "Сохранить и перейти"), color = c.ink) } },
            dismissButton = { TextButton(onClick = { pendingSwitchValue = null; settingsOpen = false; practice = true }) {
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
private fun AnimatedContentTransitionScope<Page>.screenTransition(from: Screen, to: Screen, reduced: Boolean, rtl: Boolean): ContentTransform {
    val side = if (rtl) -1 else 1
    if (reduced || from == Screen.Splash || from == Screen.Failed || to == Screen.Failed)
        return fadeIn(StudyMotion.fade(200)) togetherWith fadeOut(StudyMotion.fade(120))
    return when {
        to == Screen.Settings ->
            slideInHorizontally(StudyMotion.page) { side * it } togetherWith
                (slideOutHorizontally(StudyMotion.page) { -side * it / 5 } + fadeOut(StudyMotion.fade(220)))
        from == Screen.Settings ->
            ((slideInHorizontally(StudyMotion.page) { -side * it / 5 } + fadeIn(StudyMotion.fade(160))) togetherWith
                slideOutHorizontally(StudyMotion.page) { side * it }).apply { targetContentZIndex = -1f }
        to == Screen.Session ->
            (slideInVertically(StudyMotion.page) { it / 6 } + fadeIn(StudyMotion.fade(140)) + scaleIn(StudyMotion.settle(), 0.97f)) togetherWith
                (fadeOut(StudyMotion.fade(180)) + scaleOut(StudyMotion.settle(), 0.94f))
        from == Screen.Session ->
            ((fadeIn(StudyMotion.fade(200)) + scaleIn(StudyMotion.settle(), 0.94f)) togetherWith
                (slideOutVertically(StudyMotion.page) { it / 5 } + fadeOut(StudyMotion.fade(160)))).apply { targetContentZIndex = -1f }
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

/** Streak and minute totals, recomputed only when saved work or the exam change. */
data class Rhythm(
    val today: Long,
    val secondsByDay: Map<Long, Int>,
    val streak: Int,
    val todayMinutes: Int,
) { val studiedToday get() = today in secondsByDay }

@Composable
fun rememberRhythm(s: StudyUiState): Rhythm {
    val today = s.today
    val open = remember(s.drafts, s.exam) { s.openWorkTime }
    return remember(s.attempts, s.exam, today, open, s.courseProgress[s.exam]) {
        val byDay = s.secondsByDay(ZoneId.systemDefault(), open)
        Rhythm(today, byDay, StudyRhythm.streak(byDay.keys, today), StudyRhythm.minutes(byDay[today] ?: 0))
    }
}

fun Language.locale(): Locale = if (this == Language.RU) Locale.forLanguageTag("ru") else Locale.ENGLISH

fun shortDate(epochDay: Long, l: Language): String =
    LocalDate.ofEpochDay(epochDay).format(DateTimeFormatter.ofPattern("EEE d MMM", l.locale()))

fun minutes(value: Int, l: Language) = l.label("$value min", "$value мин")

/** Working time in words: seconds under a minute, otherwise minutes and seconds. */
fun duration(seconds: Int, l: Language): String = if (seconds < 60) l.label("$seconds s", "$seconds с") else clock(seconds)

fun clock(seconds: Int): String = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"

@Composable
fun ScreenTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.padding(top = 8.dp, bottom = 4.dp).semantics { heading() }, style = StudyType.Headline, color = Study.colors.ink)
}
