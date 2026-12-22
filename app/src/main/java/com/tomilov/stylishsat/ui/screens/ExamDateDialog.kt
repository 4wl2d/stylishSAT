package com.tomilov.stylishsat.ui.screens

import android.annotation.SuppressLint
import android.content.res.Configuration
import android.view.ContextThemeWrapper
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.dp
import com.tomilov.stylishsat.domain.Language
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType
import java.time.LocalDate

private const val DAY_MILLIS = 86_400_000L

/** Asks for the day of the exam in the app's own language. Days before [today] cannot be chosen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExamDateDialog(l: Language, selected: Long?, today: Long, dismiss: () -> Unit, choose: (Long) -> Unit) {
    val c = Study.colors
    val years = LocalDate.ofEpochDay(today).year.let { it..it + 5 }
    val state = rememberExamDateState(l, selected?.takeIf { it >= today && LocalDate.ofEpochDay(it).year in years }, today, years)
    val day = state.selectedDateMillis?.let { it / DAY_MILLIS }?.takeIf { it >= today }
    val colors = DatePickerDefaults.colors(containerColor = c.paper, selectedDayContainerColor = c.ink, selectedDayContentColor = c.paper,
        todayDateBorderColor = c.ink, todayContentColor = c.ink, headlineContentColor = c.ink, titleContentColor = c.inkSoft)
    DatePickerDialog(onDismissRequest = dismiss, colors = colors, confirmButton = {
        TextButton(onClick = { day?.let(choose) }, enabled = day != null) {
            Text(l.label("Choose", "Выбрать"), style = StudyType.Button, color = if (day != null) c.ink else c.inkFaint)
        }
    }, dismissButton = { TextButton(onClick = dismiss) { Text(l.label("Cancel", "Отмена"), style = StudyType.Button, color = c.inkSoft) } }) {
        InLanguage(l) {
            // A phone on its side is shorter than the calendar.
            Column(Modifier.verticalScroll(rememberScrollState())) {
                DatePicker(state, colors = colors,
                    title = { Text(l.label("Exam date", "Дата экзамена"), Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp), style = StudyType.Small) },
                    headline = {
                        Text(day?.let { fullDate(it, l) } ?: l.label("No date yet", "Дата не выбрана"), Modifier.padding(start = 24.dp, end = 12.dp, bottom = 12.dp), style = StudyType.Title)
                    })
            }
        }
    }
}

internal fun fullDate(epochDay: Long, l: Language) = "${shortDate(epochDay, l)} ${LocalDate.ofEpochDay(epochDay).year}"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun rememberExamDateState(l: Language, selected: Long?, today: Long, years: IntRange): DatePickerState {
    val open = remember(today) { object : SelectableDates {
        override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis / DAY_MILLIS >= today
        override fun isSelectableYear(year: Int) = year in years
    } }
    fun state(chosen: Long?, month: Long, input: Boolean) = DatePickerState(l.locale(), chosen, month, years,
        if (input) DisplayMode.Input else DisplayMode.Picker, open)
    // The library's own saver restores its state in the phone's language.
    val saver: Saver<DatePickerState, Any> = listSaver(
        { listOf(it.selectedDateMillis, it.displayedMonthMillis, it.displayMode == DisplayMode.Input) },
        { (chosen, month, input) -> state(chosen as Long?, month as Long, input as Boolean) })
    return rememberSaveable(l, today, saver = saver) { state(selected?.times(DAY_MILLIS), (selected ?: today) * DAY_MILLIS, false) }
}

/** Built-in Compose texts follow the phone's language. Inside [content] they follow the app's. */
@SuppressLint("AppBundleLocaleChanges") // Released as one APK that holds both languages.
@Composable
private fun InLanguage(l: Language, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val current = LocalConfiguration.current
    val translated = remember(context, current, l) {
        ContextThemeWrapper(context, 0).apply { applyOverrideConfiguration(Configuration(current).apply { setLocale(l.locale()) }) }
    }
    CompositionLocalProvider(LocalContext provides translated, LocalConfiguration provides translated.resources.configuration,
        LocalResources provides translated.resources, content = content)
}
