package com.tomilov.stylishsat.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.curriculum.District
import com.tomilov.stylishsat.domain.Exam
import com.tomilov.stylishsat.domain.Language
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.LocalReducedMotion
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyMotion
import com.tomilov.stylishsat.ui.theme.StudyType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class SetupStep { Language, Mode, Minutes, ExamDate, Start }

/** Free Roam has no exam, so it is never asked for a date. Everything before that question is the same for all modes. */
private fun setupSteps(mode: Exam) = SetupStep.entries.filter { it != SetupStep.ExamDate || mode.isExam }

/**
 * Language and mode apply as they are tapped, so every later step is already in the learner's language. A tapped
 * choice confirms itself for a moment before the next step slides in.
 */
@Composable
fun OnboardingScreen(s: StudyUiState, vm: StudyViewModel, start: (shortDiagnostic: Boolean) -> Unit) {
    val l = s.language
    val c = Study.colors
    var step by rememberSaveable { mutableIntStateOf(0) }
    var pickedModeValue by rememberSaveable { mutableStateOf<Exam?>(null) }
    var minutesValue by rememberSaveable(s.exam) { mutableIntStateOf(s.profile.dailyMinutes) }
    var examDateValue by rememberSaveable(s.exam) { mutableStateOf(s.profile.examDateEpochDay) }
    var dateSkipped by rememberSaveable(s.exam) { mutableStateOf(false) }
    var pickingDate by rememberSaveable { mutableStateOf(false) }
    val steps = setupSteps(s.exam)
    val finish = { vm.finishOnboarding(minutesValue, examDateValue) }
    val reduced = LocalReducedMotion.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val advance = { from: Int ->
        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
        scope.launch {
            if (!reduced) delay(170)
            if (step == from) step = from + 1
        }
        Unit
    }
    fun choose(mode: Exam) {
        pickedModeValue = mode
        vm.selectExam(mode)
        advance(1)
    }

    val back = rememberBackGesture()
    PredictiveBack(back, step, step > 0) { step-- }
    Column(Modifier.fillMaxSize().drawBehind { drawRect(lerp(c.paper, c.sunken, back.depth)) }.safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 22.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp)) {
                androidx.compose.animation.AnimatedVisibility(step > 0, enter = fadeIn(StudyMotion.fade()) + scaleIn(StudyMotion.bounce(), 0.6f),
                    exit = fadeOut(StudyMotion.fade(100)) + scaleOut(StudyMotion.settle(), 0.6f)) {
                    GlyphButton(Glyph.ArrowLeft, l.label("Back", "Назад"), { step-- })
                }
            }
            StepTrack(List(steps.size) { if (it < step) Mark.Done else if (it == step) Mark.Now else Mark.Todo }, Modifier.weight(1f).padding(horizontal = 12.dp))
            Text(l.label("Skip", "Пропустить"), Modifier.tapSurface(RoundedCornerShape(50), c.paper) {
                // Answers already given on the way here still count.
                if (pickedModeValue == null) { vm.selectExam(Exam.FREE_ROAM); vm.finishOnboarding() } else finish()
            }.heightIn(min = 48.dp).wrapContentHeight().padding(horizontal = 12.dp),
                style = StudyType.Button, color = c.inkSoft)
        }
        AnimatedContent(step, Modifier.weight(1f), transitionSpec = {
            if (reduced) fadeIn(StudyMotion.fade(160)) togetherWith fadeOut(StudyMotion.fade(90))
            else {
                val forward = targetState > initialState
                ((slideInHorizontally(StudyMotion.page) { if (forward) it / 4 else -it / 4 } + fadeIn(StudyMotion.fade(180, 40))) togetherWith
                    (slideOutHorizontally(StudyMotion.page) { if (forward) -it / 6 else it / 6 } + fadeOut(StudyMotion.fade(100))))
                    .apply { if (!forward) targetContentZIndex = -1f }
            }
        }, label = "onboarding") { current ->
            Column(Modifier.fillMaxSize().followBack(back, current).background(c.paper).verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp).padding(top = 28.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (steps.getOrElse(current) { SetupStep.Start }) {
                    SetupStep.Language -> {
                        Wordmark(Modifier.rise(0))
                        WelcomeArt()
                        Question("Language / Язык", 1)
                        Choice("English", null, l == Language.EN, 2) { vm.selectLanguage(Language.EN); advance(0) }
                        Choice("Русский", null, l == Language.RU, 3) { vm.selectLanguage(Language.RU); advance(0) }
                        StudyButton(l.label("I have a backup file", "У меня есть файл с копией"), vm.backups::askRestore, Modifier.fillMaxWidth().rise(4),
                            tone = Tone.Quiet, enabled = !backupRunning(vm))
                        BackupStatusLine(vm, l)
                    }
                    SetupStep.Mode -> {
                        Question(l.label("Where do you want to start?", "С чего хотите начать?"), 0)
                        Text(l.label("Switch any time. Each path keeps its own progress.", "Меняйте режим в любой момент. Прогресс сохраняется отдельно."),
                            style = StudyType.Body, color = c.inkSoft)
                        Choice("Free Roam", l.label("Everyday English in Port Linden. Explore at your own pace.",
                            "Английский для жизни. Исследуйте Порт-Линден в своём темпе."), pickedModeValue == Exam.FREE_ROAM, 1) { choose(Exam.FREE_ROAM) }
                        Choice("SAT", l.label("Reading & Writing, Math", "Чтение и письмо, математика"), pickedModeValue == Exam.SAT, 2) { choose(Exam.SAT) }
                        Choice("IELTS Academic", l.label("Reading, Listening, Writing, Speaking", "Чтение, аудирование, письмо, устная речь"), pickedModeValue == Exam.IELTS, 3) { choose(Exam.IELTS) }
                    }
                    SetupStep.Minutes -> {
                        Question(l.label("Minutes a day?", "Сколько минут в день?"), 0)
                        Text(l.label("Pick a comfortable goal. You can change it any time.", "Выберите удобную цель. Её всегда можно изменить."),
                            style = StudyType.Body, color = c.inkSoft)
                        val goals = if (s.exam.isExam) listOf(15, 30, 45, 60) else listOf(5, 10, 15, 20)
                        goals.forEachIndexed { index, value ->
                            Choice(minutes(value, l), null, minutesValue == value, index + 1) { minutesValue = value; advance(2) }
                        }
                    }
                    SetupStep.ExamDate -> {
                        Question(l.label("When is your exam?", "Когда экзамен?"), 0)
                        Text(l.label("With a date, the course ends on the day of the exam. You can set or change it later in Settings.",
                            "С датой курс закончится ко дню экзамена. Указать или изменить её можно позже в настройках."),
                            style = StudyType.Body, color = c.inkSoft)
                        Choice(examDateValue?.let { fullDate(it, l) } ?: l.label("Choose a date", "Выбрать дату"), null, examDateValue != null, 1) { pickingDate = true }
                        Choice(l.label("I don't know yet", "Пока не знаю"), null, dateSkipped && examDateValue == null, 2) {
                            examDateValue = null; dateSkipped = true; advance(3)
                        }
                    }
                    SetupStep.Start -> {
                        if (s.exam == Exam.FREE_ROAM) {
                            WelcomeArt()
                            val scene = s.history.curriculum?.book?.scenes?.first()
                            MarkedText(scene?.title?.text(l).orEmpty(), StudyType.Headline, Modifier.rise(1))
                            Text(l.label("Mia and Toast are waiting by the water. Meet them, then introduce someone of your own.",
                                "Мия и Тост ждут вас у воды. Познакомьтесь с ними и представьте кого-нибудь сами."),
                                style = StudyType.Body, color = c.inkSoft)
                            StudyButton(l.label("Meet Mia", "Познакомиться с Мией"), { finish(); start(false) },
                                Modifier.fillMaxWidth().rise(2), arrow = true)
                        } else {
                            MarkedText(l.label("Find your starting point", "Найдите точку старта"), StudyType.Headline, Modifier.rise(0))
                            val sat = s.exam == Exam.SAT
                            Text(if (sat) l.label("16 questions across reading, writing and math. Your answers shape your first study route.",
                                "16 заданий по чтению, письму и математике. По результатам составим первый маршрут.")
                                else l.label("Reading, listening, writing and speaking. Your writing and speech are for self-review.",
                                    "Чтение, аудирование, письмо и устная речь. Текст и запись вы проверяете сами."),
                                Modifier.rise(1), style = StudyType.Body, color = c.inkSoft)
                            StudyButton(l.label("Start diagnostic", "Пройти диагностику"), { finish(); start(false) },
                                Modifier.fillMaxWidth().rise(2), arrow = true)
                            StudyButton(if (sat) l.label("Just 4 questions", "Только 4 вопроса") else l.label("One skill for now", "Пока один навык"),
                                { finish(); start(true) }, Modifier.fillMaxWidth(), tone = Tone.Line)
                        }
                        StudyButton(l.label("Look around first", "Сначала осмотреться"), { finish() },
                            Modifier.fillMaxWidth().rise(3), tone = Tone.Quiet)
                    }
                }
            }
        }
    }
    if (pickingDate) ExamDateDialog(l, examDateValue, s.today, dismiss = { pickingDate = false }) { day ->
        examDateValue = day
        dateSkipped = false
        pickingDate = false
        advance(3)
    }
}

@Composable
private fun WelcomeArt() {
    PortPostcard(District.HARBOUR, Modifier.fillMaxWidth().aspectRatio(2.57f).clip(RoundedCornerShape(24.dp)))
}

@Composable
private fun Question(text: String, order: Int) {
    Text(text, Modifier.padding(bottom = 12.dp).rise(order).semantics { heading() }, style = StudyType.Headline, color = Study.colors.ink)
}

@Composable
private fun Choice(title: String, detail: String?, selected: Boolean, order: Int, onClick: () -> Unit) {
    val c = Study.colors
    val border by animateDpAsState(if (selected) 2.dp else 1.dp, StudyMotion.settle(), label = "choiceBorder")
    val edge by animateColorAsState(if (selected) c.ink else c.line, StudyMotion.fade(), label = "choiceEdge")
    Row(Modifier.fillMaxWidth().rise(order).heightIn(min = 68.dp)
        .tapSurface(RoundedCornerShape(20.dp), c.raised, border = BorderStroke(border, edge), role = Role.RadioButton, onClick = onClick)
        .semantics { this.selected = selected }
        .padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = StudyType.Title, color = c.ink)
            detail?.let { Text(it, style = StudyType.Small, color = c.inkSoft) }
        }
        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
            if (selected) Box(Modifier.popIn(from = 0.3f).fillMaxSize().clip(CircleShape).background(c.marker), contentAlignment = Alignment.Center) {
                GlyphIcon(Glyph.Check, tint = c.onMarker, size = 16.dp)
            } else GlyphIcon(Glyph.ArrowRight, tint = c.inkFaint, size = 20.dp)
        }
    }
}
