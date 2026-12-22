package com.tomilov.stylishsat

import com.tomilov.stylishsat.domain.Language
import com.tomilov.stylishsat.domain.Exam
import com.tomilov.stylishsat.data.*
import kotlinx.serialization.encodeToString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * One main-thread owner preserves command order. Only adjacent, not-yet-started snapshots for
 * the exact same editor can replace one another. Submission, navigation, export and restore are
 * unconditional barriers. A failing operation stays at the head until it commits or the owner dies.
 */
internal class StudyWriter(
    private val scope: CoroutineScope,
    private val database: StudyDatabase,
    private val state: MutableStateFlow<StudyUiState>,
    private val databaseDamaged: () -> Boolean = { false },
) {
    /** [tries] is set for preferences only: answers are repeated until they are saved. */
    private class Pending(val editor: String?, var save: suspend () -> Unit, val tries: Int? = null)
    private val queue = ArrayDeque<Pending>()
    private val signal = Channel<Unit>(Channel.CONFLATED)
    private var lastError: String? = null

    init {
        scope.launch {
            for (wake in signal) {
                while (queue.isNotEmpty()) {
                    val operation = queue.removeFirst()
                    commit(operation)
                    state.update { current ->
                        current.copy(pendingWrites = current.pendingWrites - 1,
                            error = current.error.takeUnless { it == lastError })
                    }
                    lastError = null
                }
            }
        }
    }

    inline fun <reified T> persist(key: String, kind: String, exam: Exam, value: T, editor: String? = null) {
        enqueue(editor) {
            val json = withContext(Dispatchers.Default) { storageJson.encodeToString(value) }
            database.dao().put(StoredRecord(key, kind, exam.name, json))
        }
    }

    fun enqueue(editor: String? = null, save: suspend () -> Unit) {
        if (!scope.isActive) {
            state.update { it.copy(error = if (it.language == Language.RU)
                "Сессия закрыта. Откройте приложение снова." else "Session closed. Reopen the app.") }
            return
        }
        val tail = queue.lastOrNull()
        if (editor != null && tail?.editor == editor) {
            tail.save = save
            return
        }
        add(Pending(editor, save))
    }

    /** Preferences keep their place among the commands, but a settings file that cannot be written must not hold answers back. */
    fun setting(save: suspend () -> Unit) { if (scope.isActive) add(Pending(null, save, tries = SETTING_TRIES)) }

    private fun add(operation: Pending) {
        queue.addLast(operation)
        state.update { it.copy(pendingWrites = it.pendingWrites + 1) }
        signal.trySend(Unit)
    }

    private suspend fun commit(operation: Pending) {
        var retryDelay = if (operation.tries == null) 1_000L else 200L
        var failures = 0
        while (true) {
            try {
                operation.save()
                return
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                failures++
                val l = state.value.language
                if (operation.tries == null) {
                    val message = StorageTrouble.of(error, databaseDamaged()).saving(l) + l.technical(error.message.orEmpty())
                    lastError = message
                    state.update { it.copy(error = message) }
                } else if (failures == operation.tries) {
                    state.update { it.copy(notice = Notice(settingNotSaved(l))) }
                    return
                }
                delay(retryDelay)
                retryDelay = (retryDelay * 2).coerceAtMost(30_000)
            }
        }
    }

    private companion object { const val SETTING_TRIES = 3 }
}
