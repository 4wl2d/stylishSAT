package com.tomilov.stylishsat.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.StudyViewModel
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.LocalReducedMotion
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyMotion
import com.tomilov.stylishsat.ui.theme.StudyType
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/** An open library page. A closing page keeps drawing its own target until it has left. */
private data class LibraryPage(val skillId: String?, val lessonId: String?) {
    val depth get() = when { lessonId != null -> 2; skillId != null -> 1; else -> 0 }
    val key get() = "${skillId.orEmpty()}/${lessonId.orEmpty()}"
}

@Composable
fun LibraryScreen(s: StudyUiState, vm: StudyViewModel, begin: (ContentSplit, String?) -> Unit, startSection: (String, String, Boolean) -> Unit, openPaper: (String) -> Unit) {
    val pack = s.pack ?: return
    var skillIdValue by rememberSaveable(s.exam) { mutableStateOf<String?>(null) }
    // A lesson opened from the search has no skill page under it, so closing it returns to the results.
    var lessonIdValue by rememberSaveable(s.exam) { mutableStateOf<String?>(null) }
    var searchValue by rememberSaveable(s.exam) { mutableStateOf("") }
    val skills = remember(pack, s.exam) { pack.skills.filter { it.exam == s.exam }.associateBy { it.id } }
    val lessons = remember(pack) { pack.lessons.groupBy { it.skillId } }
    fun lesson(id: String?) = pack.lessons.firstOrNull { it.id == id && it.skillId in skills }
    val page = LibraryPage(skillIdValue?.takeIf { it in skills }, lesson(lessonIdValue)?.id)
    val list = rememberLazyListState()
    val pages = rememberSaveableStateHolder()
    /** A page the learner closed starts at its top next time; pages under it keep their place. */
    fun close() {
        pages.removeState(page.key)
        if (page.lessonId != null) lessonIdValue = null else skillIdValue = null
    }
    val back = rememberBackGesture()
    PredictiveBack(back, page, page.depth > 0) { close() }
    val reduced = LocalReducedMotion.current
    OnTabReselect {
        if (page.depth == 0) list.toTop(reduced) else {
            pages.removeState(page.key)
            pages.removeState(LibraryPage(page.skillId, null).key)
            lessonIdValue = null
            skillIdValue = null
        }
    }
    val states = remember(pack, s.attempts) { s.skillStates.associateBy { it.skillId } }
    val c = Study.colors
    val side = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    Box(Modifier.fillMaxSize().drawBehind { drawRect(lerp(c.paper, c.sunken, back.depth)) }) {
        // Deeper pages stack on top: they slide in over the list and slide off it again. The next lesson follows the same way.
        AnimatedContent(page, transitionSpec = {
            val deeper = targetState.depth >= initialState.depth
            when {
                reduced -> fadeIn(StudyMotion.fade(160)) togetherWith fadeOut(StudyMotion.fade(90))
                deeper -> (slideInHorizontally(StudyMotion.page) { side * it / 3 } + fadeIn(StudyMotion.fade(160))) togetherWith
                    (slideOutHorizontally(StudyMotion.page) { -side * it / 8 } + fadeOut(StudyMotion.fade(160)))
                else -> ((slideInHorizontally(StudyMotion.page) { -side * it / 8 } + fadeIn(StudyMotion.fade(160, 40))) togetherWith
                    (slideOutHorizontally(StudyMotion.page) { side * it / 3 } + fadeOut(StudyMotion.fade(160)))).apply { targetContentZIndex = -1f }
            }
        }, label = "library") { shown ->
            Box(Modifier.fillMaxSize().followBack(back, shown).background(c.paper)) {
                pages.SaveableStateProvider(shown.key) {
                    val lesson = lesson(shown.lessonId)
                    val skill = skills[lesson?.skillId ?: shown.skillId]
                    when {
                        lesson != null && skill != null -> StudyText(s.settings.textSize) {
                            LessonReader(s, skill, lessons[skill.id].orEmpty(), lesson, ::close, { pages.removeState(page.key); lessonIdValue = it },
                                { if (lesson.id !in s.settings.readLessons) vm.changeSettings { it.copy(readLessons = it.readLessons + lesson.id) } }) { begin(ContentSplit.PRACTICE, skill.id) }
                        }
                        skill != null -> SkillPage(s, skill, lessons[skill.id].orEmpty(), states[skill.id], ::close, { lessonIdValue = it }, startSection, openPaper) { begin(ContentSplit.PRACTICE, skill.id) }
                        else -> SkillList(s, list, skills.values.toList(), lessons, states, searchValue, { searchValue = it },
                            { skillIdValue = it }, { lessonIdValue = it }, startSection, openPaper)
                    }
                }
            }
        }
    }
}

@Composable
private fun SkillList(
    s: StudyUiState, list: LazyListState, skills: List<Skill>, lessons: Map<String, List<Lesson>>, states: Map<String, SkillState>, search: String, onSearch: (String) -> Unit,
    openSkill: (String) -> Unit, openLesson: (String) -> Unit, startSection: (String, String, Boolean) -> Unit, openPaper: (String) -> Unit,
) {
    val l = s.language
    val c = Study.colors
    val pack = s.pack ?: return
    val query = remember(search) { TextQuery(search) }
    val found = remember(pack, s.exam, query) { if (query.blank) null else librarySearch(pack, s.exam, query) }
    val shelf = remember(found, s.attempts, s.papers) { sectionShelf(found?.sections.orEmpty(), s.attempts, s.papers.values) }
    val focus = LocalFocusManager.current
    val open: (() -> Unit) -> Unit = { action -> focus.clearFocus(); action() }
    // Only the first screenful makes an entrance; rows scrolled to later simply appear.
    var entering by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { delay(600); entering = false }
    val order = remember(skills) { skills.groupBy { it.section }.values.flatten().withIndex().associate { (index, skill) -> skill.id to index } }
    PageList(list, spacing = 10.dp) {
        item(key = "title") { ScreenTitle(l.label("Library", "Библиотека"), Modifier.rise(0)) }
        item(key = "search") {
            SearchField(search, onSearch, l.label("Find a skill, rule or section", "Найти навык, правило или секцию"), l, Modifier.padding(bottom = 8.dp).rise(1))
        }
        if (found == null) skills.groupBy { it.section }.forEach { (section, group) ->
            item(key = "group:$section") {
                SectionLabel(section, modifier = Modifier.animateItem().padding(top = 10.dp, bottom = 2.dp).rise((order[group.first().id] ?: 0) + 2, enabled = entering))
            }
            items(group, key = { it.id }) { skill ->
                SkillRow(skill, lessons[skill.id].orEmpty().size, states[skill.id], l, Modifier.animateItem().rise((order[skill.id] ?: 0) + 2, enabled = entering)) { openSkill(skill.id) }
            }
        } else {
            if (found.empty) item(key = "empty") { Text(l.label("Nothing matches “$search”.", "Ничего не найдено по запросу «$search»."), Modifier.animateItem(), style = StudyType.Body, color = c.inkSoft) }
            if (found.skills.isNotEmpty()) item(key = "group:skills") { SectionLabel(l.label("Skills", "Навыки"), Modifier.animateItem().padding(top = 10.dp), "${found.skills.size}") }
            items(found.skills, key = { it.id }) { skill ->
                SkillRow(skill, lessons[skill.id].orEmpty().size, states[skill.id], l, Modifier.animateItem()) { open { openSkill(skill.id) } }
            }
            if (found.lessons.isNotEmpty()) item(key = "group:lessons") { SectionLabel(l.label("Lessons", "Уроки"), Modifier.animateItem().padding(top = 10.dp), "${found.lessons.size}") }
            items(found.lessons, key = { it.id }) { lesson ->
                LessonResult(lesson, skills.firstOrNull { it.id == lesson.skillId }?.title?.text(l).orEmpty(), query, l, Modifier.animateItem()) { open { openLesson(lesson.id) } }
            }
            if (shelf.isNotEmpty()) item(key = "group:sections") { SectionLabel(l.label("Full sections", "Целые секции"), Modifier.animateItem().padding(top = 10.dp), "${shelf.size}") }
            items(shelf, key = { "section:${it.section.skillId}:${it.section.sourceId}" }) { item ->
                SectionCard(s, item, startSection, openPaper, Modifier.animateItem())
            }
        }
    }
}

/** One line of search text with a way to clear it. Searching only filters what is on screen, so the keyboard's search key just makes room. */
@Composable
internal fun SearchField(value: String, change: (String) -> Unit, hint: String, l: Language, modifier: Modifier = Modifier) {
    val c = Study.colors
    val focus = LocalFocusManager.current
    OutlinedTextField(value, change, modifier.fillMaxWidth(), singleLine = true,
        placeholder = { Text(hint, style = StudyType.Body, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { GlyphIcon(Glyph.Search, tint = c.inkSoft, size = 20.dp) },
        trailingIcon = if (value.isNotEmpty()) ({ GlyphButton(Glyph.Close, l.label("Clear", "Очистить"), { change("") }, tint = c.inkSoft) }) else null,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        shape = RoundedCornerShape(50), colors = studyFieldColors(), textStyle = StudyType.Body)
}

@Composable
private fun SkillRow(skill: Skill, lessons: Int, state: SkillState?, l: Language, modifier: Modifier, open: () -> Unit) {
    val c = Study.colors
    val mastered = state?.mastered == true
    Row(modifier.fillMaxWidth().tapSurface(RoundedCornerShape(20.dp), c.raised, onClick = open)
        .semantics { if (mastered) stateDescription = l.label("mastered", "освоено") }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(skill.title.text(l), style = StudyType.Title.copy(fontSize = 18.sp), color = c.ink)
            Text(l.plural(lessons, "lesson", "lessons", "урок", "урока", "уроков") + ", " + l.label("level ${state?.difficulty ?: 1}", "уровень ${state?.difficulty ?: 1}"),
                style = StudyType.Small.copy(fontSize = 13.sp), color = c.inkSoft)
            Bar(state?.let { if (it.independentCount == 0) 0f else it.independentCorrectCount.toFloat() / it.independentCount } ?: 0f, Modifier.padding(top = 2.dp),
                color = if (mastered) c.good else c.ink, height = 4.dp)
        }
        Spacer(Modifier.width(16.dp))
        if (mastered) Box(Modifier.popIn(300, 0.4f).size(30.dp).clip(CircleShape).background(c.marker), contentAlignment = Alignment.Center) { GlyphIcon(Glyph.Check, tint = c.onMarker, size = 16.dp) }
        else GlyphIcon(Glyph.ChevronRight, tint = c.inkSoft, size = 20.dp)
    }
}

@Composable
private fun LessonResult(lesson: Lesson, skill: String, query: TextQuery, l: Language, modifier: Modifier, open: () -> Unit) {
    val c = Study.colors
    val excerpt = remember(lesson, query, l) { query.excerpt(lesson.body.text(l)) ?: query.excerpt(lesson.workedExample.text(l)) }
    Row(modifier.fillMaxWidth().tapSurface(RoundedCornerShape(20.dp), c.raised, onClick = open).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Meta(skill)
            Text(lesson.title.text(l), style = StudyType.Strong, color = c.ink)
            excerpt?.let { Text(it, style = StudyType.Small, color = c.inkSoft, maxLines = 3, overflow = TextOverflow.Ellipsis) }
        }
        Spacer(Modifier.width(12.dp))
        GlyphIcon(Glyph.ChevronRight, tint = c.inkSoft, size = 20.dp)
    }
}

private enum class SectionFilter { All, New, Done }

@Composable
private fun SkillPage(
    s: StudyUiState, skill: Skill, lessons: List<Lesson>, state: SkillState?, back: () -> Unit, openLesson: (String) -> Unit,
    startSection: (String, String, Boolean) -> Unit, openPaper: (String) -> Unit, practise: () -> Unit,
) {
    val l = s.language
    val c = Study.colors
    val active = s.paper
    val sections = remember(s.pack, skill.id) { s.pack?.let { Sections.of(it, skill.exam, ContentSplit.PRACTICE, skill.id) }.orEmpty() }
    // The section in progress leads, then the ones not opened yet.
    val shelf = remember(sections, s.attempts, s.papers) { sectionShelf(sections, s.attempts, s.papers.values).sortedBy { it.section.sourceId != active?.sourceId } }
    val fresh = shelf.count { it.fresh }
    var filterValue by rememberSaveable { mutableStateOf(SectionFilter.All) }
    val filter = if (fresh in 1 until shelf.size) filterValue else SectionFilter.All
    Column(Modifier.fillMaxSize()) {
        GlyphButton(Glyph.ArrowLeft, l.label("Back", "Назад"), back, Modifier.padding(start = 8.dp))
        PageList(rememberLazyListState(), Modifier.weight(1f), top = 0.dp, bottom = 24.dp, spacing = 16.dp) {
            item(key = "about") {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Meta(skill.section, Modifier.rise(0))
                    MarkedText(skill.title.text(l), StudyType.Headline, Modifier.semantics { heading() }.rise(1), delayMillis = 240)
                    skill.description.text(l).takeIf { it.isNotBlank() }?.let { Text(it, Modifier.rise(2), style = StudyType.Body, color = c.inkSoft) }
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).rise(3)) {
                        Stat("${state?.difficulty ?: 1}/3", l.label("level", "уровень"))
                        Stat(state?.takeIf { it.independentCount > 0 }?.let { "${it.independentCorrectCount}/${it.independentCount}" } ?: "—", l.label("independent", "самостоятельно"))
                    }
                    state?.nextReviewEpochDay?.let { Text(l.label("Next review: ", "Следующее повторение: ") + shortDate(it, l), Modifier.rise(3), style = StudyType.Small, color = c.inkSoft) }
                }
            }
            item(key = "lessons") {
                val read = lessons.count { it.id in s.settings.readLessons }
                SectionLabel(l.label("Lessons", "Уроки"), Modifier.padding(bottom = 16.dp).rise(4),
                    trailing = if (read > 0) l.label("$read of ${lessons.size} read", "прочитано $read из ${lessons.size}") else "${lessons.size}")
                lessons.forEachIndexed { index, lesson ->
                    Hairline(Modifier.rise(index + 5))
                    LessonRow(index + 1, lesson, lesson.id in s.settings.readLessons, l, Modifier.rise(index + 5)) { openLesson(lesson.id) }
                }
                Hairline(Modifier.rise(lessons.size + 5))
            }
            if (shelf.isNotEmpty()) {
                item(key = "sections") {
                    Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SectionLabel(l.label("Full sections", "Целые секции"), trailing = "${shelf.size}")
                        Text(l.label("Every question for one passage or recording on one page. Exam conditions add the clock and play a recording once.",
                            "Все вопросы к одному тексту или записи на одной странице. В экзаменационном режиме идёт таймер, а запись звучит один раз."),
                            style = StudyType.Small, color = c.inkSoft)
                        if (fresh in 1 until shelf.size) ChipRow {
                            ChoiceChip(l.label("All ${shelf.size}", "Все ${shelf.size}"), filter == SectionFilter.All) { filterValue = SectionFilter.All }
                            ChoiceChip(l.label("New $fresh", "Новые $fresh"), filter == SectionFilter.New) { filterValue = SectionFilter.New }
                            ChoiceChip(l.label("Started ${shelf.size - fresh}", "Начатые ${shelf.size - fresh}"), filter == SectionFilter.Done) { filterValue = SectionFilter.Done }
                        }
                    }
                }
                items(shelf.filter { filter == SectionFilter.All || it.fresh == (filter == SectionFilter.New) }, key = { "section:${it.section.sourceId}" }) { item ->
                    SectionCard(s, item, startSection, openPaper, Modifier.animateItem())
                }
                if (active != null && sections.none { it.sourceId == active.sourceId }) item(key = "busy") {
                    Text(l.label("Finish the open section or exam before starting another.", "Завершите открытую секцию или экзамен, прежде чем начинать новую."),
                        style = StudyType.Small, color = c.inkSoft)
                }
            }
        }
        StudyButton(if (sections.isEmpty()) l.label("Practise this skill", "Отработать навык") else l.label("Short drills", "Короткие упражнения"), practise,
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).contentWidth().rise(2, 24.dp), arrow = true)
    }
}

@Composable
private fun LessonRow(number: Int, lesson: Lesson, read: Boolean, l: Language, modifier: Modifier, open: () -> Unit) {
    val c = Study.colors
    Row(modifier.fillMaxWidth().tapSurface(RoundedCornerShape(12.dp), c.paper, onClick = open)
        .semantics { if (read) stateDescription = l.label("Read", "Прочитано") }.padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(40.dp)) {
            if (read) GlyphIcon(Glyph.Check, tint = c.good, size = 18.dp) else Text("$number".padStart(2, '0'), style = StudyType.Mono, color = c.inkSoft)
        }
        Text(lesson.title.text(l), Modifier.weight(1f), style = StudyType.Strong, color = c.ink)
        Text(minutes(lesson.estimatedMinutes, l), Modifier.padding(start = 10.dp), style = StudyType.Mono.copy(fontSize = 12.sp), color = c.inkSoft)
    }
}

/** A whole passage or recording: how to start it, and every result it already has. */
@Composable
private fun SectionCard(s: StudyUiState, item: ShelfSection, startSection: (String, String, Boolean) -> Unit, openPaper: (String) -> Unit, modifier: Modifier = Modifier) {
    val l = s.language
    val c = Study.colors
    val section = item.section
    val active = s.paper
    val open = active?.takeIf { it.sourceId == section.sourceId && it.sourceSkillId == section.skillId }
    val formats = section.exercises.mapNotNull { it.format }.distinct()
    var earlierValue by rememberSaveable { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.raised).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(section.title, style = StudyType.Title.copy(fontSize = 18.sp), color = c.ink)
        Meta(listOf(
            l.questions(section.exercises.size),
            if (section.listening) l.label("recording", "запись") else l.words(section.words),
            if (item.answered > 0) l.label("${item.answered} answered before", "ранее отвечено: ${item.answered}") else if (item.fresh) l.label("new", "новая") else l.label("opened before", "уже открывали"),
        ).joinToString(", "))
        if (formats.isNotEmpty()) Text(formats.joinToString(", ") { formatLabel(it, l) }, style = StudyType.Small.copy(fontSize = 13.sp), color = c.inkSoft)
        (if (earlierValue) item.results else item.results.take(1)).forEach { run -> SectionResult(run, latest = run == item.results.first(), l) { openPaper(run.id) } }
        if (item.results.size > 1) StudyButton(if (earlierValue) l.label("Hide earlier results", "Скрыть прошлые результаты") else l.label("Earlier results: ${item.results.size - 1}", "Прошлые результаты: ${item.results.size - 1}"),
            { earlierValue = !earlierValue }, tone = Tone.Quiet, compact = true)
        if (open != null) StudyButton(l.label("Continue", "Продолжить"), { openPaper(open.id) }, Modifier.fillMaxWidth(), compact = true, arrow = true)
        else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StudyButton(l.label("Practise", "Практика"), { startSection(section.skillId, section.sourceId, false) }, Modifier.weight(1f), compact = true, enabled = active == null)
            StudyButton(l.label("Exam conditions", "Как на экзамене"), { startSection(section.skillId, section.sourceId, true) }, Modifier.weight(1f), tone = Tone.Quiet, compact = true, enabled = active == null)
        }
    }
}

/** A closed sitting. It opens the saved result page with the answers, keys and transcript. */
@Composable
private fun SectionResult(run: PaperRun, latest: Boolean, l: Language, open: () -> Unit) {
    val c = Study.colors
    val raw = remember(run) { PaperScoring.raw(run.parts.filter { it.id in run.submittedParts }.flatMap { PaperScoring.score(it, run.answers) }) }
    val date = remember(run, l) { shortDate(java.time.Instant.ofEpochMilli(run.finishedAt ?: run.startedAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toEpochDay(), l) }
    Row(Modifier.fillMaxWidth().tapSurface(RoundedCornerShape(12.dp), c.sunken, onClick = open).heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(when {
            run.abandoned -> l.label("Left without marking", "Завершено без проверки")
            latest -> l.label("Last result: ${raw.correct} of ${raw.closed}", "Последний результат: ${raw.correct} из ${raw.closed}")
            else -> l.label("${raw.correct} of ${raw.closed}", "${raw.correct} из ${raw.closed}")
        } + ", $date", Modifier.weight(1f), style = StudyType.Small, color = c.ink)
        GlyphIcon(Glyph.ChevronRight, tint = c.inkSoft, size = 16.dp)
    }
}

@Composable
private fun LessonReader(
    s: StudyUiState, skill: Skill, lessons: List<Lesson>, lesson: Lesson, back: () -> Unit, open: (String) -> Unit, read: () -> Unit, practise: () -> Unit,
) {
    val l = s.language
    val c = Study.colors
    val scroll = rememberScrollState()
    val index = lessons.indexOf(lesson)
    val finished by rememberUpdatedState(read)
    // The end counts, not the opening tap. A lesson that fits on the screen shows its end at once, and the link to the
    // next lesson below it need not be scrolled through.
    val tail = with(LocalDensity.current) { 96.dp.roundToPx() }
    LaunchedEffect(lesson.id) {
        snapshotFlow { scroll.maxValue != Int.MAX_VALUE && scroll.maxValue - scroll.value <= tail }.first { it }
        finished()
    }
    Column(Modifier.fillMaxSize()) {
        GlyphButton(Glyph.ArrowLeft, l.label("Back", "Назад"), back, Modifier.padding(start = 8.dp))
        Column(Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = 22.dp).padding(bottom = 24.dp).contentWidth(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Meta(listOf(skill.title.text(l), l.label("lesson ${index + 1} of ${lessons.size}", "урок ${index + 1} из ${lessons.size}"), minutes(lesson.estimatedMinutes, l)).joinToString(", "), Modifier.rise(0))
            MarkedText(lesson.title.text(l), StudyType.Headline, Modifier.semantics { heading() }.rise(1), delayMillis = 240)
            SelectionContainer(Modifier.rise(2)) { Text(lesson.body.text(l), style = StudyType.Reading, color = c.ink) }
            MarginNote(Modifier.rise(3)) {
                Meta(l.label("Worked example", "Разобранный пример"))
                SelectionContainer { Text(lesson.workedExample.text(l), style = StudyType.Reading.copy(fontSize = 17.sp, lineHeight = 27.sp), color = c.ink) }
            }
            TryTheIdea(s, lesson)
            lessons.getOrNull(index + 1)?.let { next ->
                Row(Modifier.fillMaxWidth().tapSurface(RoundedCornerShape(20.dp), c.raised) { open(next.id) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Meta(l.label("Next lesson", "Следующий урок") + ", " + minutes(next.estimatedMinutes, l))
                        Text(next.title.text(l), style = StudyType.Strong, color = c.ink)
                    }
                    Spacer(Modifier.width(12.dp))
                    GlyphIcon(Glyph.ArrowRight, size = 20.dp)
                }
            }
        }
        StudyButton(l.label("Practise this skill", "Отработать навык"), practise, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).contentWidth().rise(2, 24.dp), arrow = true)
    }
}
