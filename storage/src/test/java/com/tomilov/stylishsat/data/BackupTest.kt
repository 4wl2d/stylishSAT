package com.tomilov.stylishsat.data

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.security.SecureRandom
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class BackupTest {
    // Fewer iterations keep the suite fast; the app always uses BackupCrypto.ITERATIONS.
    private val iterations = 100_000

    private fun seal(plain: ByteArray, passphrase: String = "correct horse battery"): ByteArray = ByteArrayOutputStream().also { out ->
        BackupCrypto.encrypt(out, passphrase.toCharArray(), 1_000, SecureRandom(), iterations).use { it.write(plain) }
    }.toByteArray()

    private fun open(sealed: ByteArray, passphrase: String = "correct horse battery"): ByteArray =
        BackupCrypto.decrypt(ByteArrayInputStream(sealed), passphrase.toCharArray()).use { it.readBytes() }

    private fun reason(block: () -> Unit): BackupException.Reason = try { block(); fail("expected failure"); error("unreachable") } catch (e: BackupException) { e.reason }

    private fun archiveWithRecording(name: String, bytes: ByteArray): ByteArray = ByteArrayOutputStream().also { out ->
        val manifest = BackupManifest(createdAtEpochMillis = 5, appVersion = "test", recordingsDirectory = "/old/recordings",
            records = 0, packs = 0, recordings = 1)
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("backup.json")); zip.write(Json.encodeToString(manifest).toByteArray()); zip.closeEntry()
            zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry()
        }
    }.toByteArray()

    @Test fun roundTripsAcrossFrameBoundariesAndEmptyInput() {
        val random = java.util.Random(7)
        listOf(0, 1, BackupCrypto.FRAME_BYTES - 1, BackupCrypto.FRAME_BYTES, BackupCrypto.FRAME_BYTES * 3 + 17).forEach { size ->
            val plain = ByteArray(size).also(random::nextBytes)
            assertArrayEquals("size $size", plain, open(seal(plain)))
        }
    }

    @Test fun theFileHoldsNoReadableLearnerText() {
        val plain = "My essay about urban gardens. Моё эссе.".repeat(50).toByteArray()
        val sealed = seal(plain)
        assertFalse(String(sealed, Charsets.ISO_8859_1).contains("urban gardens"))
        assertFalse(sealed.toList().windowed(plain.size.coerceAtMost(32)).any { it == plain.take(32) })
    }

    @Test fun wrongPassphraseTamperingTruncationAndForeignFilesAreRefused() {
        val plain = ByteArray(BackupCrypto.FRAME_BYTES * 2 + 5) { (it % 251).toByte() }
        val sealed = seal(plain)
        assertEquals(BackupException.Reason.WRONG_PASSPHRASE_OR_DAMAGED, reason { open(sealed, "wrong passphrase!!") })
        val flipped = sealed.copyOf().also { it[it.size - 40] = (it[it.size - 40].toInt() xor 1).toByte() }
        assertEquals(BackupException.Reason.WRONG_PASSPHRASE_OR_DAMAGED, reason { open(flipped) })
        // Dropping the final frame must not look like a shorter, valid backup.
        val finalFrame = 1 + 4 + (5 + 16)
        assertEquals(BackupException.Reason.TRUNCATED, reason { open(sealed.copyOf(sealed.size - finalFrame)) })
        assertEquals(BackupException.Reason.TRUNCATED, reason { open(sealed.copyOf(sealed.size - 3)) })
        assertEquals(BackupException.Reason.WRONG_PASSPHRASE_OR_DAMAGED, reason { open(sealed + byteArrayOf(0)) })
        assertEquals(BackupException.Reason.NOT_A_BACKUP, reason { open("PK\u0003\u0004 zip".toByteArray()) })
    }

    @Test fun archiveCarriesRecordsPacksAndRecordingsAndRefusesUnsafeNames() {
        val dir = Files.createTempDirectory("backup").toFile()
        try {
            val recording = File(dir, "speaking-1-a.wav").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val records = listOf(StoredRecord("attempt:1", "attempt", "IELTS", "{\"recordingPath\":\"/old/recordings/speaking-1-a.wav\",\"text\":\"line\\nbreak\"}"))
            val packs = listOf(StoredPack("pack", 3, "{\"big\":true}"))
            val manifest = BackupManifest(createdAtEpochMillis = 5, appVersion = "test", recordingsDirectory = "/old/recordings", records = 1, packs = 1, recordings = 1)
            val sealed = ByteArrayOutputStream().also { out ->
                BackupCrypto.encrypt(out, "passphrase-123".toCharArray(), 5, SecureRandom(), iterations).use { BackupArchive.write(it, manifest, records, packs, listOf(recording)) }
            }.toByteArray()
            val restored = BackupCrypto.decrypt(ByteArrayInputStream(sealed), "passphrase-123".toCharArray()).use { BackupArchive.read(it, File(dir, "scratch")) }
            assertEquals(manifest, restored.manifest); assertEquals(records, restored.records); assertEquals(packs, restored.packs)
            assertArrayEquals(byteArrayOf(1, 2, 3), restored.recordings.getValue("speaking-1-a.wav").readBytes())

            val evil = ByteArrayOutputStream().also { out ->
                java.util.zip.ZipOutputStream(out).use { zip -> zip.putNextEntry(java.util.zip.ZipEntry("recordings/../../escape.wav")); zip.write(1); zip.closeEntry() }
            }.toByteArray()
            assertEquals(BackupException.Reason.UNSAFE_ENTRY, reason { BackupArchive.read(ByteArrayInputStream(evil), File(dir, "scratch2")) })
            assertFalse(File(dir.parentFile, "escape.wav").exists())
        } finally { dir.deleteRecursively() }
    }

    @Test fun archiveRefusesTraversalAndDotEntriesWithoutChangingOutsideFiles() {
        val dir = Files.createTempDirectory("backup-unsafe").toFile()
        try {
            val extraction = File(dir, "extract").apply { mkdirs() }
            val original = byteArrayOf(7, 8, 9)
            val outside = File(dir, "outside.wav").apply { writeBytes(original) }
            val parent = File(extraction, "outside.wav").apply { writeBytes(original) }
            val names = listOf("../outside.wav", "../../outside.wav", outside.absolutePath, "..\\outside.wav",
                "%2e%2e%2foutside.wav", "nested/outside.wav", "a".repeat(129), ".", "..")
            names.forEachIndexed { index, name ->
                val archive = archiveWithRecording("recordings/$name", byteArrayOf(1, 2, 3))
                assertEquals(name, BackupException.Reason.UNSAFE_ENTRY, reason {
                    BackupArchive.read(ByteArrayInputStream(archive), File(extraction, "scratch-$index"))
                })
                assertArrayEquals(original, outside.readBytes())
                assertArrayEquals(original, parent.readBytes())
            }
        } finally { dir.deleteRecursively() }
    }

    @Test fun archiveRefusesRecordingSymlinkIntoSiblingDirectory() {
        val dir = Files.createTempDirectory("backup-symlink").toFile()
        try {
            for (alreadyExists in listOf(true, false)) {
                val scratch = File(dir, "scratch-$alreadyExists").apply { mkdirs() }
                val sibling = File(dir, "scratch-$alreadyExists-other").apply { mkdirs() }
                val original = byteArrayOf(7, 8, 9)
                val outside = File(sibling, "speaking-1.wav")
                if (alreadyExists) outside.writeBytes(original)
                Files.createSymbolicLink(File(scratch, "speaking-1.wav").toPath(), outside.toPath())
                val archive = archiveWithRecording("recordings/speaking-1.wav", byteArrayOf(1, 2, 3))
                val failure = runCatching { BackupArchive.read(ByteArrayInputStream(archive), scratch) }.exceptionOrNull()
                if (alreadyExists) assertArrayEquals("An unsafe entry must not overwrite the outside file", original, outside.readBytes())
                else assertFalse("An unsafe entry must not create an outside file", outside.exists())
                assertEquals(BackupException.Reason.UNSAFE_ENTRY, (failure as? BackupException)?.reason)
            }
        } finally { dir.deleteRecursively() }
    }

    @Test fun archiveRefusesRecordingAliasToScratchDirectory() {
        val dir = Files.createTempDirectory("backup-self-alias").toFile()
        try {
            val scratch = File(dir, "scratch").apply { mkdirs() }
            Files.createSymbolicLink(File(scratch, "self.wav").toPath(), scratch.toPath())
            val archive = archiveWithRecording("recordings/self.wav", byteArrayOf(1, 2, 3))
            assertEquals(BackupException.Reason.UNSAFE_ENTRY, reason { BackupArchive.read(ByteArrayInputStream(archive), scratch) })
        } finally { dir.deleteRecursively() }
    }

    @Test fun archiveRestoresValidNamesThroughAliasedScratchDirectory() {
        val dir = Files.createTempDirectory("backup-root-alias").toFile()
        try {
            val actual = File(dir, "actual").apply { mkdirs() }
            val scratch = File(dir, "scratch")
            Files.createSymbolicLink(scratch.toPath(), actual.toPath())
            val name = "speaking..-1_a.wav"
            val bytes = byteArrayOf(1, 2, 3)
            val restored = BackupArchive.read(ByteArrayInputStream(archiveWithRecording("recordings/$name", bytes)), scratch)
            assertEquals(setOf(name), restored.recordings.keys)
            assertArrayEquals(bytes, restored.recordings.getValue(name).readBytes())
            assertEquals(File(actual, name).canonicalFile, restored.recordings.getValue(name).canonicalFile)
        } finally { dir.deleteRecursively() }
    }

    @Test fun archivePreservesEntryNameForAliasInsideScratch() {
        val dir = Files.createTempDirectory("backup-child-alias").toFile()
        try {
            val scratch = File(dir, "scratch").apply { mkdirs() }
            val actual = File(scratch, "actual.wav").apply { writeBytes(byteArrayOf(7, 8, 9)) }
            Files.createSymbolicLink(File(scratch, "alias.wav").toPath(), actual.toPath())
            val bytes = byteArrayOf(1, 2, 3)
            val restored = BackupArchive.read(ByteArrayInputStream(archiveWithRecording("recordings/alias.wav", bytes)), scratch)
            assertEquals(setOf("alias.wav"), restored.recordings.keys)
            assertArrayEquals(bytes, restored.recordings.getValue("alias.wav").readBytes())
        } finally { dir.deleteRecursively() }
    }

    @Test fun restoreAddsMissingWorkKeepsLocalWorkAndFillsAFreshExam() {
        val local = listOf(
            StoredRecord("attempt:a", "attempt", "SAT", "{\"id\":\"a\"}"),
            StoredRecord("draft:SAT:x", "draft", "SAT", "{\"text\":\"newer local\"}"),
            StoredRecord("profile:SAT", "profile", "SAT", "{\"local\":1}"),
            StoredRecord("profile:IELTS", "profile", "IELTS", "{\"default\":1}"),
        )
        val backup = listOf(
            StoredRecord("attempt:a", "attempt", "SAT", "{\"id\":\"a\"}"),
            StoredRecord("attempt:b", "attempt", "IELTS", "{\"recordingPath\":\"/old/rec/speaking-1.wav\"}"),
            StoredRecord("draft:SAT:x", "draft", "SAT", "{\"text\":\"older backup\"}"),
            StoredRecord("profile:SAT", "profile", "SAT", "{\"backup\":1}"),
            StoredRecord("profile:IELTS", "profile", "IELTS", "{\"examDate\":1}"),
        )
        val result = BackupMerge.plan(local, backup, setOf("pack" to 7), listOf(StoredPack("pack", 7, "x"), StoredPack("pack", 3, "y")), "/old/rec", "/new/rec")
        assertEquals(1, result.added); assertEquals(1, result.replacedFresh); assertEquals(2, result.keptLocal); assertEquals(1, result.unchanged)
        val put = result.put.associateBy { it.key }
        assertEquals("{\"recordingPath\":\"/new/rec/speaking-1.wav\"}", put.getValue("attempt:b").payload)
        // SAT already has answers here, so its profile and the newer draft stay; IELTS had none, so its profile comes back.
        assertNull(put["profile:SAT"]); assertNull(put["draft:SAT:x"])
        assertEquals("{\"examDate\":1}", put.getValue("profile:IELTS").payload)
        assertEquals(listOf(3), result.packs.map { it.version })
        assertEquals(setOf("IELTS"), result.replacedExams)
    }

    @Test fun restoreCannotReplaceAnActiveSessionJustBecauseNoAnswerWasSubmittedYet() {
        val session = StoredRecord("session:FREE_ROAM", "session", "FREE_ROAM", """{"draft":"newer text"}""")
        val draft = StoredRecord("draft:FREE_ROAM:scene", "draft", "FREE_ROAM", """{"text":"newer text"}""")
        val older = session.copy(payload = """{"draft":"old"}""")
        val incoming = StoredRecord("attempt:imported", "attempt", "SAT", """{"answer":"2"}""")
        val result = BackupMerge.plan(listOf(session, draft), listOf(older, incoming),
            emptySet(), emptyList(), "/old", "/new")
        assertEquals(listOf(incoming), result.put)
        assertEquals(1, result.keptLocal)
        assertEquals(0, result.replacedFresh)
    }

    private fun sealed(manifest: String, vararg entries: Pair<String, String>): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip -> (listOf("backup.json" to manifest) + entries).forEach { (name, body) ->
            zip.putNextEntry(ZipEntry(name)); zip.write(body.toByteArray()); zip.closeEntry()
        } }
    }.toByteArray()

    @Test fun unexpectedFieldsBrokenLinesAndABadSaltAreTypedReasonsNotParserMessages() {
        val dir = Files.createTempDirectory("backup-typed").toFile()
        try {
            val manifest = Json { encodeDefaults = true }.encodeToString(BackupManifest(createdAtEpochMillis = 5, appVersion = "9.0", recordingsDirectory = "/r",
                records = 0, packs = 0, recordings = 0))
            val extraField = manifest.dropLast(1) + ",\"later\":true}"
            listOf(sealed(extraField), sealed("not json"), sealed(manifest, "records.jsonl" to "{\"key\":1"),
                sealed(manifest, "records.jsonl" to """{"key":"a","kind":"attempt","exam":"SAT","payload":"{}"}""")).forEachIndexed { index, archive ->
                assertEquals("archive $index", BackupException.Reason.UNSUPPORTED_FORMAT,
                    reason { BackupArchive.read(ByteArrayInputStream(archive), File(dir, "scratch-$index")) })
            }
            val header = """{"format":1,"kdf":"PBKDF2WithHmacSHA256","iterations":100000,"salt":"!not base64!","cipher":"AES-256-GCM","noncePrefix":"AAAAAAAAAAA=","frameBytes":65536,"createdAtEpochMillis":1}""".toByteArray()
            val file = "STYLISHSAT-BACKUP\n".toByteArray() + java.nio.ByteBuffer.allocate(4).putInt(header.size).array() + header
            assertEquals(BackupException.Reason.UNSUPPORTED_FORMAT, reason { open(file) })
        } finally { dir.deleteRecursively() }
    }

    @Test fun rowsTheAppCouldNotReadTravelSeparatelyAndTheFinishedArchiveIsCheckedAgainstItsManifest() {
        val dir = Files.createTempDirectory("backup-unreadable").toFile()
        try {
            val good = StoredRecord("attempt:1", "attempt", "SAT", "{}")
            val bad = StoredRecord("feedback:1", "feedback", "SAT", "{broken \"text\"\n")
            val recording = File(dir, "speaking-1.wav").apply { writeBytes(ByteArray(200_000) { it.toByte() }) }
            val manifest = BackupManifest(createdAtEpochMillis = 5, appVersion = "test", recordingsDirectory = "/r", records = 1, packs = 0, recordings = 1)
            var written = 0L
            val archive = ByteArrayOutputStream().also { BackupArchive.write(it, manifest, listOf(good), emptyList(), listOf(recording), listOf(bad)) { size -> written += size } }.toByteArray()
            assertTrue("$written", written > recording.length())
            val contents = BackupArchive.read(ByteArrayInputStream(archive), File(dir, "scratch"))
            assertEquals(listOf(good), contents.records)
            assertEquals(listOf(bad), contents.unreadable)
            assertEquals(manifest, BackupArchive.check(ByteArrayInputStream(archive)))
            // A recording that disappeared while the archive was written must not pass as a complete backup.
            val short = ByteArrayOutputStream().also { BackupArchive.write(it, manifest, listOf(good), emptyList(), emptyList()) }.toByteArray()
            assertEquals(BackupException.Reason.UNSUPPORTED_FORMAT, reason { BackupArchive.check(ByteArrayInputStream(short)) })
            // Ordinary exports keep the layout earlier versions accept.
            assertFalse(String(short, Charsets.ISO_8859_1).contains("unreadable"))
        } finally { dir.deleteRecursively() }
    }

    private fun merge(local: List<StoredRecord>, backup: List<StoredRecord>, unreadable: Set<String> = emptySet()) =
        BackupMerge.plan(local, backup, emptySet(), emptyList(), "/r", "/r", unreadable)
    private fun row(kind: String, id: String, payload: String, exam: String = "SAT") = StoredRecord("$kind:$id", kind, exam, payload)

    private val oldCourse = listOf(
        row("profile", "SAT", """{"exam":"SAT","target":"1500","examDateEpochDay":20900,"knownResult":"1320","dailyMinutes":30}"""),
        row("plan", "SAT", """{"id":"course-SAT-20780","mode":"COURSE"}"""),
        row("course_plan", "SAT", """{"id":"course-SAT-20780","mode":"COURSE"}"""),
        row("course_progress", "SAT", """{"exam":"SAT","planId":"course-SAT-20780","completedDays":[1,2,3]}"""),
        row("attempt", "old", """{"id":"old"}"""),
    )
    private val afterDiagnostic = listOf(
        row("attempt", "new", """{"id":"new"}"""),
        row("session", "SAT", """{"id":"s","finished":true,"courseDay":null}"""),
        row("profile", "SAT", """{"exam":"SAT","target":"","examDateEpochDay":null,"knownResult":"","dailyMinutes":45}"""),
        row("plan", "SAT", """{"id":"course-SAT-20800","mode":"COURSE"}"""),
        row("course_plan", "SAT", """{"id":"course-SAT-20800","mode":"COURSE"}"""),
    )

    @Test fun aNewPhoneThatFinishedADiagnosticGetsTheWholeCourseBackAndOnlyBlankProfileFields() {
        val result = merge(afterDiagnostic, oldCourse)
        val put = result.put.associateBy { it.key }
        assertEquals(oldCourse.filter { "plan" in it.kind || it.kind == "course_progress" }.toSet(), put.values.filter { "plan" in it.kind || it.kind == "course_progress" }.toSet())
        assertEquals("""{"exam":"SAT","target":"1500","examDateEpochDay":20900,"knownResult":"1320","dailyMinutes":45}""", put.getValue("profile:SAT").payload)
        assertEquals(2, result.added); assertEquals(3, result.updated); assertEquals(0, result.keptLocal)
    }

    @Test fun aCourseNeverMovesInPiecesOrOverStartedDays() {
        val groups = listOf(
            // Days are already finished here.
            afterDiagnostic + row("course_progress", "SAT", """{"exam":"SAT","planId":"course-SAT-20800","completedDays":[1]}"""),
            // Another route was started here after a finished one, or a day was closed on a date the backup does not know.
            afterDiagnostic + row("course_progress", "SAT", """{"exam":"SAT","planId":"course-SAT-20800","studiedOn":[20790,20799]}"""),
            // A course day is open here.
            afterDiagnostic.filter { it.kind != "session" } + row("session", "SAT", """{"id":"s","finished":false,"courseDay":1}"""),
        )
        groups.forEach { local ->
            val result = merge(local, oldCourse)
            assertTrue(result.put.none { it.kind in setOf("plan", "course_plan", "course_progress") })
            assertEquals(3, result.keptLocal)
        }
        // Completed days of a plan the backup does not hold would be meaningless.
        val torn = merge(afterDiagnostic, oldCourse.filter { it.kind != "course_plan" })
        assertTrue(torn.put.none { it.kind in setOf("plan", "course_progress") })
        // Nothing finished in the backup: the local course stays.
        val unstarted = merge(afterDiagnostic, oldCourse.filter { it.kind != "course_progress" })
        assertTrue(unstarted.put.none { it.kind in setOf("plan", "course_plan") })
    }

    @Test fun anIntensivePlanChosenHereStaysBesideARestoredCourse() {
        val intensive = row("plan", "SAT", """{"id":"intensive-1","mode":"INTENSIVE"}""")
        val result = merge(afterDiagnostic.filter { it.kind != "plan" } + intensive, oldCourse)
        assertEquals(setOf("course_plan:SAT", "course_progress:SAT"), result.put.filter { it.kind.startsWith("course") }.map { it.key }.toSet())
        assertTrue(result.put.none { it.key == "plan:SAT" })
    }

    @Test fun datedWorkTakesTheStrictlyNewerSideAndEverythingElseStays() {
        for (kind in listOf("draft", "revision", "notebook", "mark")) {
            val old = row(kind, "x", """{"text":"old","updatedAt":10}""")
            val new = row(kind, "x", """{"text":"new","updatedAt":20}""")
            assertEquals(kind, listOf(new), merge(listOf(old), listOf(new)).put)
            assertEquals(1, merge(listOf(old), listOf(new)).updated)
            assertEquals(emptyList<StoredRecord>(), merge(listOf(new), listOf(old)).put)
            assertEquals(1, merge(listOf(new), listOf(old)).keptLocal)
            assertEquals(emptyList<StoredRecord>(), merge(listOf(old), listOf(row(kind, "x", """{"text":"other","updatedAt":10}"""))).put)
            assertEquals(emptyList<StoredRecord>(), merge(listOf(old), listOf(row(kind, "x", """{"text":"undated"}"""))).put)
        }
        // Answers and feedback are history: a different copy never replaces them, whatever it claims.
        for (kind in listOf("attempt", "feedback", "paper")) {
            assertEquals(1, merge(listOf(row(kind, "x", """{"updatedAt":1}""")), listOf(row(kind, "x", """{"updatedAt":9}"""))).keptLocal)
        }
    }

    @Test fun workSubmittedOnTheOtherDeviceIsNoLongerUnfinishedHere() {
        fun draft(text: String, submitted: Boolean, at: Long, recording: String = "") = row("draft", "SAT:e:1:w",
            """{"text":"$text","workId":"w","submitted":$submitted,"updatedAt":$at,"recordingPaths":[${if (recording.isEmpty()) "" else "\"/r/$recording\""}]}""")
        val attempt = row("attempt", "a", """{"id":"a","workId":"w"}""")
        // Reopening the draft here bumped its time, but its text is only the start of the submitted answer.
        val reopened = draft("My essay", false, 30)
        val submitted = draft("My essay is finished.", true, 20)
        assertEquals(listOf(attempt, submitted), merge(listOf(reopened), listOf(attempt, submitted)).put)
        // Without the answer itself, or with other text or another take here, the newer local draft stays.
        assertEquals(emptyList<StoredRecord>(), merge(listOf(reopened), listOf(submitted)).put)
        assertEquals(listOf(attempt), merge(listOf(draft("Another idea", false, 30)), listOf(attempt, submitted)).put)
        assertEquals(listOf(attempt), merge(listOf(draft("My essay", false, 30, "take-2.wav")), listOf(attempt, submitted)).put)
        // The other way round, a later draft in the backup cannot reopen an answer already given here.
        assertEquals(emptyList<StoredRecord>(), merge(listOf(attempt, submitted), listOf(draft("My essay", false, 40))).put)
    }

    @Test fun theDraftOfAnOpenSessionStaysWithItsSession() {
        val session = row("session", "SAT", """{"id":"s","index":1,"finished":false,"activities":[]}""")
        val here = row("draft", "SAT:e:1:s:1", """{"text":"on screen","workId":"s:1","updatedAt":5}""")
        val there = here.copy(payload = """{"text":"later elsewhere","workId":"s:1","updatedAt":50}""")
        assertEquals(emptyList<StoredRecord>(), merge(listOf(session, here), listOf(there)).put)
        val closed = session.copy(payload = session.payload.replace("false", "true"))
        assertEquals(listOf(there), merge(listOf(closed, here), listOf(there)).put)
    }

    @Test fun aReadableCopyFromTheBackupRepairsARowThatCannotBeRead() {
        val broken = row("attempt", "a", "{broken")
        val whole = row("attempt", "a", """{"id":"a"}""")
        assertEquals(1, merge(listOf(broken), listOf(whole)).keptLocal)
        val repaired = merge(listOf(broken), listOf(whole), unreadable = setOf(broken.key))
        assertEquals(listOf(whole), repaired.put); assertEquals(1, repaired.added)
    }
}
