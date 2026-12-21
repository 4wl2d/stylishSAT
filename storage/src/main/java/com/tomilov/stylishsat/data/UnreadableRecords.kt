package com.tomilov.stylishsat.data

import kotlinx.serialization.encodeToString
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Exact copies of saved rows this version cannot read. The rows themselves stay in the database; a copy exists before the app
 * could write anything under the same key, so a later version, or a backup opened elsewhere, may still read them.
 */
class UnreadableRecords(private val directory: File) {
    /** Returns how many of [records] had no copy yet. Fails rather than leave one without a copy. */
    fun keep(records: List<StoredRecord>): Int = records.count { record ->
        val line = storageJson.encodeToString(RecordLine(record))
        val target = File(directory, "${hash(line)}.json")
        if (target.isFile) return@count false
        if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) throw IOException("No folder for unreadable records")
        val partial = File(directory, "${target.name}.part")
        partial.writeText(line)
        if (!partial.renameTo(target)) throw IOException("An unreadable record could not be kept")
        true
    }

    fun all(): List<StoredRecord> = directory.listFiles { file -> file.isFile && file.name.endsWith(".json") }.orEmpty()
        .sortedBy { it.name }.mapNotNull { file ->
            try { storageJson.decodeFromString<RecordLine>(file.readText()).record() } catch (_: IllegalArgumentException) { null }
        }

    private fun hash(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
}
