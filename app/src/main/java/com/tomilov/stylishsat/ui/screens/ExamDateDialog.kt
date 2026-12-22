package com.tomilov.stylishsat.ui.screens

import android.content.res.Configuration
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import com.tomilov.stylishsat.domain.Language
import com.tomilov.stylishsat.ui.theme.Study
import com.tomilov.stylishsat.ui.theme.StudyType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** The calendar for the exam date. Days before [today] cannot be chosen; month names and labels follow the app language. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExamDateDialog(l: Language, selected: Long?, today: Long, dismiss: () -> Unit, choose: (Long) -> Unit) {
    val c = Study.colors
    val context = LocalContext.current
    val system = LocalConfiguration.current
    val configuration = remember(system, l) { Configuration(system).apply { setLocale(l.locale()) } }
    val resources = remember(context, configuration) { context.createConfigurationContext(configuration).resources }
    CompositionLocalProvider(LocalConfiguration provides configuration, LocalResources provides resources) {
        val year = LocalDate.ofEpochDay(today).year
        val initial = selected?.takeIf { it >= today }
        val state = rememberDatePickerState(
            initialSelectedDateMillis = initial?.let(::utcMillis), initialDisplayedMonthMillis = utcMillis(initial ?: today),
            yearRange = year..maxOf(year + 3, initial?.let { LocalDate.ofEpochDay(it).year } ?: year),
            selectableDates = remember(today) { object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = epochDay(utcTimeMillis) >= today
            } })
        val colors = DatePickerDefaults.colors(containerColor = c.paper, selectedDayContainerColor = c.ink, selectedDayContentColor = c.paper,
            todayDateBorderColor = c.ink, todayContentColor = c.ink, headlineContentColor = c.ink, titleContentColor = c.inkSoft)
        DatePickerDialog(onDismissRequest = dismiss, colors = colors, confirmButton = {
            val chosen = state.selectedDateMillis?.let(::epochDay)?.takeIf { it >= today }
            TextButton(onClick = { chosen?.let(choose); dismiss() }, enabled = chosen != null) {
                Text("OK", style = StudyType.Button, color = if (chosen != null) c.ink else c.inkFaint)
            }
        }, dismissButton = { TextButton(onClick = dismiss) { Text(l.label("Cancel", "Отмена"), style = StudyType.Button, color = c.inkSoft) } }) {
            // A short window cannot show a whole month at once.
            DatePicker(state, Modifier.verticalScroll(rememberScrollState()), colors = colors)
        }
    }
}

private fun utcMillis(epochDay: Long) = LocalDate.ofEpochDay(epochDay).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
private fun epochDay(utcMillis: Long) = Instant.ofEpochMilli(utcMillis).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay()
