package com.tomilov.stylishsat.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.tomilov.stylishsat.StudyUiState
import com.tomilov.stylishsat.curriculum.*
import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.ui.components.*
import com.tomilov.stylishsat.ui.theme.LocalReducedMotion
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyMotion
import com.tomilov.stylishsat.ui.theme.StudyType

@Composable
internal fun ExplorePage(s: StudyUiState, visit: (RoamTarget) -> Unit) {
    val c = Study.colors
    val l = s.language
    val book = s.history.curriculum?.book ?: return
    val journal = s.journal ?: return
    var selectedValue by rememberSaveable { mutableStateOf<District?>(null) }
    var searchValue by rememberSaveable { mutableStateOf("") }
    val list = rememberLazyListState()
    val pages = rememberSaveableStateHolder()
    /** The list of neighbourhoods keeps its place; a closed neighbourhood starts at its top next time. */
    fun close() { selectedValue?.let { pages.removeState(it.key) }; selectedValue = null }
    BackHandler(selectedValue != null) { close() }
    val reduced = LocalReducedMotion.current
    OnTabReselect { if (selectedValue != null) close() else list.toTop(reduced) }
    val query = remember(searchValue) { TextQuery(searchValue) }
    val found = remember(book, query, journal) { if (query.blank) null else book.search(query, journal.earned) }
    val focus = LocalFocusManager.current
    AnimatedContent(selectedValue, transitionSpec = {
        fadeIn(StudyMotion.fade(160)) togetherWith fadeOut(StudyMotion.fade(90))
    }, label = "district") { district -> pages.SaveableStateProvider(district?.key ?: "all") {
        if (district != null) DistrictPage(l, district, book.byDistrict.getValue(district), journal, visit, ::close)
        else PageList(list, top = 6.dp, bottom = 28.dp, spacing = 14.dp) {
            item {
                ScreenTitle(book.pack.title.text(l))
                Text(l.label("Six neighbourhoods. Choose any story or follow the route from the pier.",
                    "Шесть районов. Выбирайте любую историю или начните путешествие с пирса."),
                    Modifier.padding(top = 8.dp), style = StudyType.Body, color = c.inkSoft)
            }
            item(key = "search") { SearchField(searchValue, { searchValue = it }, l.label("Find a scene or phrase", "Найти сцену или фразу"), l) }
            if (found != null) {
                if (found.isEmpty()) item(key = "empty") {
                    Text(l.label("Nothing found. A phrase appears here once you have collected it.", "Ничего не найдено. Фразу можно найти после того, как она попадёт в коллекцию."),
                        style = StudyType.Body, color = c.inkSoft)
                }
                items(found, key = { it.id }) { scene -> SceneRow(l, scene, journal, showPhrase = true) { focus.clearFocus(); visit(it) } }
            } else items(District.entries, key = { it.key }) { area ->
                val scenes = book.byDistrict.getValue(area)
                val earned = scenes.count { it.skillId in journal.earned }
                Row(Modifier.fillMaxWidth().heightIn(min = 118.dp).tapSurface(RoundedCornerShape(20.dp), c.raised, role = Role.Button) {
                    selectedValue = area
                }.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    PortPostcard(area, Modifier.size(88.dp).clip(RoundedCornerShape(14.dp)), animate = false)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(area.title.text(l), style = StudyType.Title, color = c.ink)
                        Text(area.invitation.text(l), style = StudyType.Small, color = c.inkSoft)
                        Meta(l.label("$earned of ${scenes.size} phrases", "Фраз собрано $earned из ${scenes.size}"))
                        Bar(earned.toFloat() / scenes.size, color = c.good, height = 4.dp)
                    }
                    GlyphIcon(Glyph.ChevronRight, tint = c.inkSoft, size = 16.dp)
                }
            }
        }
    } }
}

/** One scene and how far the learner has come in it. A phrase is shown only when it is already collected. */
@Composable
private fun SceneRow(l: Language, scene: Scene, journal: LearningJournal, showPhrase: Boolean, visit: (RoamTarget) -> Unit) {
    val c = Study.colors
    val earned = scene.skillId in journal.earned
    val visited = scene.skillId in journal.explored
    val status = when {
        earned -> l.label("Phrase collected", "Фраза в коллекции")
        visited -> l.label("In progress", "В процессе")
        else -> l.label("New scene", "Новая сцена")
    }
    Row(Modifier.fillMaxWidth().tapSurface(RoundedCornerShape(14.dp), c.paper, role = Role.Button) {
        visit(RoamTarget(scene.skillId))
    }.semantics { stateDescription = status }.padding(vertical = 17.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(39.dp).clip(RoundedCornerShape(50)).background(
            if (earned) c.marker else if (visited) c.ink else c.sunken), contentAlignment = Alignment.Center) {
            if (earned) GlyphIcon(Glyph.Check, tint = c.onMarker, size = 18.dp)
            else Text("${scene.number}", style = StudyType.Mono, color = if (visited) c.paper else c.ink)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(scene.title.text(l), color = c.ink, style = StudyType.Strong)
            Text(scene.goal.text(l), color = c.inkSoft, style = StudyType.Small)
            if (showPhrase && earned) Text(scene.phrase, color = c.ink, style = StudyType.Small)
        }
        GlyphIcon(Glyph.ArrowRight, size = 18.dp)
    }
}

@Composable
private fun DistrictPage(
    l: Language, district: District, scenes: List<Scene>, journal: LearningJournal,
    visit: (RoamTarget) -> Unit, back: () -> Unit,
) {
    val c = Study.colors
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            GlyphButton(Glyph.ArrowLeft, l.label("All neighbourhoods", "Все районы"), back)
            Text(district.title.text(l), Modifier.semantics { heading() }, style = StudyType.Title, color = c.ink)
        }
        PageList(rememberLazyListState(), top = 8.dp, bottom = 28.dp) {
            item { PortPostcard(district, Modifier.fillMaxWidth().aspectRatio(2.57f).clip(RoundedCornerShape(22.dp))) }
            items(scenes, key = { it.id }) { scene ->
                SceneRow(l, scene, journal, showPhrase = false, visit)
                Hairline()
            }
            item { Spacer(Modifier.height(20.dp)); FocusShelf(l, district, visit) }
        }
    }
}

@Composable
internal fun PhrasebookPage(s: StudyUiState, visit: (RoamTarget) -> Unit, explore: () -> Unit) {
    val l = s.language
    val c = Study.colors
    val journal = s.journal ?: return
    val book = s.history.curriculum?.book ?: return
    val collected = book.scenes.filter { it.skillId in journal.earned }
    val rhythm = rememberRhythm(s)
    val due = journal.due(rhythm.today)
    PageList(rememberTabList(), spacing = 14.dp) {
        item {
            ScreenTitle(l.label("My phrases", "Мои фразы"))
            Text(l.label("Solve two different questions in a scene without hints to keep its phrase here.",
                "Чтобы добавить фразу, верно ответьте на два разных вопроса сцены без подсказок."),
                Modifier.padding(vertical = 10.dp), style = StudyType.Body, color = c.inkSoft)
            Bar(collected.size.toFloat() / book.scenes.size, color = c.good)
            Meta(l.label("${collected.size} of ${book.scenes.size} collected", "Собрано ${collected.size} из ${book.scenes.size}"), Modifier.padding(top = 8.dp))
        }
        if (journal.explored.isNotEmpty()) item {
            StudyButton(if (due.isNotEmpty()) l.label("Review: ${due.size} due", "Пора повторить: ${due.size}") else l.label("Mix my scenes", "Смешать сцены"),
                { visit(RoamTarget(mix = true)) }, Modifier.fillMaxWidth(), Tone.Ink, glyph = Glyph.Loop)
        }
        if (collected.isEmpty()) item {
            val first = book.scenes.firstOrNull { it.skillId in journal.explored } ?: book.scenes.first()
            Block {
                Meta(l.label("Your first phrase", "Первая фраза"))
                Text(first.goal.text(l), style = StudyType.Question, color = c.ink)
                StudyButton(first.title.text(l), { visit(RoamTarget(first.skillId)) }, Modifier.fillMaxWidth(), tone = Tone.Marker, arrow = true)
                StudyButton(l.label("Choose another scene", "Выбрать другую сцену"), explore, Modifier.fillMaxWidth(), tone = Tone.Line)
            }
        }
        items(collected.sortedBy { it.skillId !in due }, key = { it.id }) { scene ->
            Block {
                val date = journal.states[scene.skillId]?.nextReviewEpochDay
                Meta(listOfNotNull(scene.district.title.text(l), when {
                    scene.skillId in due -> l.label("Ready to revisit", "Пора повторить")
                    date != null -> l.label("Review ", "Повторить ") + shortDate(date, l)
                    else -> null
                }).joinToString(", "))
                Text(scene.goal.text(l), style = StudyType.Question, color = c.ink)
                Disclosure(l.label("Say it, then reveal", "Скажите и проверьте"), null) {
                    MarkedText(scene.phrase, StudyType.Title)
                    Text(scene.lesson.workedExample.text(l), style = StudyType.Body, color = c.ink)
                    CopyButton(scene.phrase, l)
                    StudyButton(l.label("Use it again", "Ещё раз в деле"), { visit(RoamTarget(scene.skillId)) },
                        Modifier.fillMaxWidth(), tone = Tone.Quiet, arrow = true, compact = true)
                }
            }
        }
    }
}
