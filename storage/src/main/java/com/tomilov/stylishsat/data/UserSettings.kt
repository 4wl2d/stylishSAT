package com.tomilov.stylishsat.data

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.tomilov.stylishsat.domain.Exam
import com.tomilov.stylishsat.domain.Language
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

// Preferences hold no learner work. An unreadable file must not block the app, so it starts again from defaults.
private val Context.studySettings by preferencesDataStore("study_settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() })

enum class ThemeChoice { SYSTEM, LIGHT, DARK }

/** Extra text scale for lessons, tasks and review pages, on top of the system font size. */
enum class TextSize(val scale: Float) { SMALL(0.9f), STANDARD(1f), LARGE(1.15f), LARGEST(1.3f) }

data class Settings(
    val exam: Exam = Exam.SAT,
    val language: Language = Language.RU,
    val onboarded: Boolean = false,
    val reduceMotion: Boolean = false,
    /** False until the learner or the first launch has saved a language. */
    val languageChosen: Boolean = true,
    /** Android's per-app language setting has had this choice at least once, so clearing it there means "follow the device". */
    val languageShared: Boolean = false,
    val theme: ThemeChoice = ThemeChoice.SYSTEM,
    val textSize: TextSize = TextSize.STANDARD,
    /** Minute of the day for the optional reminder; null keeps it off. */
    val reminderMinute: Int? = null,
    /** Latest epoch day with a saved answer, so the reminder can stay quiet without opening the study database. */
    val lastStudyDay: Long? = null,
    /** Practice playback speed carried from clip to clip. */
    val playbackSpeed: Float = 1f,
    /** Hides running clocks; the time is still recorded and limits still apply. */
    val hideClock: Boolean = false,
    val lastExportAt: Long? = null,
    /** Library lessons opened to the end. A reading mark, never progress or mastery. */
    val readLessons: Set<String> = emptySet(),
    /** Answers that export held, so the app can tell how many are newer than the copy. */
    val lastExportAnswers: Int = 0,
    /** When the learner last closed the reminder to keep a copy. */
    val exportHintClosedAt: Long? = null,
    /** Whether the app may look for updates on GitHub. Null until the learner has answered, which allows nothing. */
    val checkUpdates: Boolean? = null,
)

interface SettingsStore {
    val flow: kotlinx.coroutines.flow.Flow<Settings>
    suspend fun exam(value: Exam)
    suspend fun language(value: Language)
    /** First-run setup is a presentation preference; stores without it keep existing behavior. */
    suspend fun onboarded(value: Boolean) {}
    /** Calmer motion on top of the system animation scale; stores without it keep full motion. */
    suspend fun reduceMotion(value: Boolean) {}
    /** Presentation preferences. Mode and language have their own commands above. */
    suspend fun update(change: (Settings) -> Settings) {}
}

class UserSettings(private val context: Context) : SettingsStore {
    private val examKey = stringPreferencesKey("selected_exam")
    private val languageKey = stringPreferencesKey("language")
    private val onboardedKey = booleanPreferencesKey("onboarded")
    private val reduceMotionKey = booleanPreferencesKey("reduce_motion")
    private val themeKey = stringPreferencesKey("theme")
    private val textSizeKey = stringPreferencesKey("text_size")
    private val reminderKey = intPreferencesKey("reminder_minute")
    private val lastStudyDayKey = longPreferencesKey("last_study_day")
    private val languageSharedKey = booleanPreferencesKey("language_shared")
    private val speedKey = floatPreferencesKey("playback_speed")
    private val hideClockKey = booleanPreferencesKey("hide_clock")
    private val lastExportKey = longPreferencesKey("last_export_at")
    private val readLessonsKey = stringSetPreferencesKey("read_lessons")
    private val lastExportAnswersKey = intPreferencesKey("last_export_answers")
    private val exportHintKey = longPreferencesKey("export_hint_closed_at")
    private val checkUpdatesKey = booleanPreferencesKey("check_updates")

    // The study history does not depend on these preferences, so a file that cannot be read must not close the app either.
    override val flow = context.studySettings.data.catch { if (it is IOException) emit(emptyPreferences()) else throw it }.map(::read)
    override suspend fun exam(value: Exam) { context.studySettings.edit { it[examKey] = value.name } }
    override suspend fun language(value: Language) { context.studySettings.edit { it[languageKey] = value.name } }
    override suspend fun onboarded(value: Boolean) { context.studySettings.edit { it[onboardedKey] = value } }
    override suspend fun reduceMotion(value: Boolean) { context.studySettings.edit { it[reduceMotionKey] = value } }
    override suspend fun update(change: (Settings) -> Settings) {
        context.studySettings.edit { it.write(change(read(it))) }
    }

    private fun read(it: Preferences) = Settings(
        exam = Exam.entries.firstOrNull { exam -> exam.name == it[examKey] } ?: Exam.SAT,
        language = Language.entries.firstOrNull { lang -> lang.name == it[languageKey] } ?: Language.RU,
        onboarded = it[onboardedKey] ?: false,
        reduceMotion = it[reduceMotionKey] ?: false,
        languageChosen = it[languageKey] != null,
        languageShared = it[languageSharedKey] ?: false,
        theme = ThemeChoice.entries.firstOrNull { theme -> theme.name == it[themeKey] } ?: ThemeChoice.SYSTEM,
        textSize = TextSize.entries.firstOrNull { size -> size.name == it[textSizeKey] } ?: TextSize.STANDARD,
        reminderMinute = it[reminderKey]?.takeIf { minute -> minute in 0 until 24 * 60 },
        lastStudyDay = it[lastStudyDayKey],
        playbackSpeed = it[speedKey]?.takeIf { speed -> speed in 0.5f..2f } ?: 1f,
        hideClock = it[hideClockKey] ?: false,
        lastExportAt = it[lastExportKey],
        readLessons = it[readLessonsKey].orEmpty(),
        lastExportAnswers = it[lastExportAnswersKey] ?: 0,
        exportHintClosedAt = it[exportHintKey],
        checkUpdates = it[checkUpdatesKey],
    )

    private fun MutablePreferences.write(value: Settings) {
        this[reduceMotionKey] = value.reduceMotion
        this[themeKey] = value.theme.name
        this[textSizeKey] = value.textSize.name
        value.reminderMinute?.let { this[reminderKey] = it } ?: remove(reminderKey)
        value.lastStudyDay?.let { this[lastStudyDayKey] = it } ?: remove(lastStudyDayKey)
        this[languageSharedKey] = value.languageShared
        this[speedKey] = value.playbackSpeed
        this[hideClockKey] = value.hideClock
        value.lastExportAt?.let { this[lastExportKey] = it } ?: remove(lastExportKey)
        this[readLessonsKey] = value.readLessons
        this[lastExportAnswersKey] = value.lastExportAnswers
        value.exportHintClosedAt?.let { this[exportHintKey] = it } ?: remove(exportHintKey)
        value.checkUpdates?.let { this[checkUpdatesKey] = it } ?: remove(checkUpdatesKey)
    }
}
