package com.tomilov.stylishsat.data

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class KeptFilesTest {
    private fun inFolder(block: (File) -> Unit) {
        val dir = Files.createTempDirectory("kept").toFile()
        try { block(dir) } finally { dir.deleteRecursively() }
    }

    @Test fun unreadableRowsAreCopiedOnceAndExactly() = inFolder { dir ->
        val store = UnreadableRecords(File(dir, "unreadable"))
        assertTrue(store.all().isEmpty())
        val first = StoredRecord("feedback:1", "feedback", "SAT", "{\"broken\": \"текст\n")
        val second = StoredRecord("session:SAT", "session", "SAT", "")
        assertEquals(2, store.keep(listOf(first, second)))
        assertEquals(0, store.keep(listOf(first, second)))
        // The same key with other text is another row to keep, not a replacement.
        assertEquals(1, store.keep(listOf(second.copy(payload = "{"))))
        assertEquals(setOf(first, second, second.copy(payload = "{")), store.all().toSet())
    }

    @Test fun rowsThatCannotBeCopiedAreReportedInsteadOfLost() = inFolder { dir ->
        val blocked = File(dir, "unreadable").apply { writeText("a file where the folder should be") }
        assertThrows(java.io.IOException::class.java) { UnreadableRecords(blocked).keep(listOf(StoredRecord("a", "attempt", "SAT", "{"))) }
    }

    @Test fun onlyTheNewestDamagedDatabaseIsKeptAndItIsAnnouncedOnce() = inFolder { dir ->
        val database = File(dir, "databases/study.db").apply { parentFile!!.mkdirs() }
        val folder = File(dir, "private").apply { mkdirs() }
        val damaged = DamagedDatabase(folder)
        fun write(text: String) { database.writeText(text); File(database.path + "-wal").writeText("$text journal") }
        damaged.keep(database, 1)
        assertFalse("Nothing was damaged", damaged.found)
        write("first"); damaged.keep(database, 1_000)
        assertTrue(damaged.found); assertFalse(database.exists())
        assertEquals("first", File(folder, "damaged-1000/study.db").readText())
        damaged.told()
        assertFalse(damaged.found)
        write("second"); damaged.keep(database, 2_000)
        assertTrue(damaged.found)
        assertFalse(File(folder, "damaged-1000").exists())
        assertEquals("second", File(folder, "damaged-2000/study.db").readText())
        assertEquals("second journal", File(folder, "damaged-2000/study.db-wal").readText())
    }
}
