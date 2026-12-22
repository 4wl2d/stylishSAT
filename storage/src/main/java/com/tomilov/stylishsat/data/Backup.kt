package com.tomilov.stylishsat.data

import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardOpenOption
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

class BackupException(val reason: Reason, cause: Throwable? = null) : Exception(reason.name, cause) {
    enum class Reason { NOT_A_BACKUP, UNSUPPORTED_FORMAT, WRONG_PASSPHRASE_OR_DAMAGED, TRUNCATED, UNSAFE_ENTRY }
}

/**
 * Passphrase-encrypted stream for local backups. No account, server or key escrow: without the passphrase the file cannot be opened.
 *
 * Layout: [MAGIC][u32 header length][header JSON][frames]. A frame is [u8 final][u32 ciphertext length][AES-256-GCM ciphertext + tag].
 * The key comes from PBKDF2-HMAC-SHA256. Each frame's nonce is a random 8-byte prefix plus a 4-byte counter, and its associated data is
 * the header plus the counter and final flag, so reordered, dropped, edited or truncated frames fail authentication.
 */
object BackupCrypto {
    private val MAGIC = "STYLISHSAT-BACKUP\n".toByteArray(Charsets.US_ASCII)
    const val FORMAT = 1
    /** OWASP's current PBKDF2-HMAC-SHA256 recommendation. */
    const val ITERATIONS = 600_000
    const val FRAME_BYTES = 64 * 1024
    private const val TAG_BITS = 128
    private const val MAX_HEADER_BYTES = 4 * 1024

    @Serializable
    data class Header(
        val format: Int = FORMAT,
        val kdf: String = "PBKDF2WithHmacSHA256",
        val iterations: Int = ITERATIONS,
        val salt: String,
        val cipher: String = "AES-256-GCM",
        val noncePrefix: String,
        val frameBytes: Int = FRAME_BYTES,
        val createdAtEpochMillis: Long,
    )

    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = false }

    private fun key(passphrase: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(passphrase, salt, iterations, 256)
        try {
            return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
        } finally { spec.clearPassword() }
    }

    private fun nonce(prefix: ByteArray, counter: Int) = ByteBuffer.allocate(12).put(prefix).putInt(counter).array()
    private fun aad(header: ByteArray, counter: Int, final: Boolean) = ByteBuffer.allocate(header.size + 5).put(header).putInt(counter).put(if (final) 1 else 0).array()

    /** Wraps [out]; closing the returned stream writes the final authenticated frame. [out] is not closed. */
    fun encrypt(out: OutputStream, passphrase: CharArray, createdAt: Long, random: SecureRandom = SecureRandom(), iterations: Int = ITERATIONS): OutputStream {
        val salt = ByteArray(16).also(random::nextBytes)
        val prefix = ByteArray(8).also(random::nextBytes)
        val header = Header(iterations = iterations, salt = Base64.getEncoder().encodeToString(salt), noncePrefix = Base64.getEncoder().encodeToString(prefix),
            createdAtEpochMillis = createdAt)
        val headerBytes = json.encodeToString(header).toByteArray(Charsets.UTF_8)
        val secret = key(passphrase, salt, iterations)
        out.write(MAGIC); out.write(ByteBuffer.allocate(4).putInt(headerBytes.size).array()); out.write(headerBytes)
        return object : FilterOutputStream(out) {
            private val buffer = ByteArray(FRAME_BYTES)
            private var filled = 0
            private var counter = 0
            private var closed = false

            private fun frame(final: Boolean) {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, secret, GCMParameterSpec(TAG_BITS, nonce(prefix, counter)))
                cipher.updateAAD(aad(headerBytes, counter, final))
                val sealed = cipher.doFinal(buffer, 0, filled)
                out.write(if (final) 1 else 0)
                out.write(ByteBuffer.allocate(4).putInt(sealed.size).array())
                out.write(sealed)
                counter++; filled = 0
                check(counter != Int.MAX_VALUE) { "Backup too large" }
            }

            override fun write(b: Int) { write(byteArrayOf(b.toByte()), 0, 1) }
            override fun write(b: ByteArray, off: Int, len: Int) {
                check(!closed)
                var offset = off; var left = len
                while (left > 0) {
                    if (filled == FRAME_BYTES) frame(false)
                    val take = minOf(left, FRAME_BYTES - filled)
                    System.arraycopy(b, offset, buffer, filled, take)
                    filled += take; offset += take; left -= take
                }
            }
            override fun flush() { out.flush() }
            override fun close() {
                if (closed) return
                closed = true
                frame(true)
                out.flush()
            }
        }
    }

    /** Reads and authenticates frames lazily; the stream fails before returning data from a damaged frame, and at the end if frames are missing. */
    fun decrypt(input: InputStream, passphrase: CharArray): InputStream {
        val data = DataInputStream(input)
        val magic = ByteArray(MAGIC.size)
        try { data.readFully(magic) } catch (_: EOFException) { throw BackupException(BackupException.Reason.NOT_A_BACKUP) }
        if (!magic.contentEquals(MAGIC)) throw BackupException(BackupException.Reason.NOT_A_BACKUP)
        val headerBytes = try {
            val length = data.readInt()
            if (length !in 1..MAX_HEADER_BYTES) throw BackupException(BackupException.Reason.NOT_A_BACKUP)
            ByteArray(length).also(data::readFully)
        } catch (_: EOFException) { throw BackupException(BackupException.Reason.TRUNCATED) }
        val header = try { json.decodeFromString<Header>(headerBytes.toString(Charsets.UTF_8)) }
            catch (error: IllegalArgumentException) { throw BackupException(BackupException.Reason.UNSUPPORTED_FORMAT, error) }
        if (header.format != FORMAT || header.kdf != "PBKDF2WithHmacSHA256" || header.cipher != "AES-256-GCM" ||
            header.iterations !in 100_000..10_000_000 || header.frameBytes != FRAME_BYTES) throw BackupException(BackupException.Reason.UNSUPPORTED_FORMAT)
        val (salt, prefix) = try { Base64.getDecoder().run { decode(header.salt) to decode(header.noncePrefix) } }
            catch (error: IllegalArgumentException) { throw BackupException(BackupException.Reason.UNSUPPORTED_FORMAT, error) }
        if (salt.size != 16 || prefix.size != 8) throw BackupException(BackupException.Reason.UNSUPPORTED_FORMAT)
        val secret = key(passphrase, salt, header.iterations)
        return object : InputStream() {
            private var plain = ByteArray(0)
            private var position = 0
            private var counter = 0
            private var finished = false

            private fun next(): Boolean {
                if (finished) return false
                val final = try {
                    when (data.readUnsignedByte()) { 0 -> false; 1 -> true; else -> throw BackupException(BackupException.Reason.WRONG_PASSPHRASE_OR_DAMAGED) }
                } catch (_: EOFException) { throw BackupException(BackupException.Reason.TRUNCATED) }
                val sealed = try {
                    val length = data.readInt()
                    if (length !in TAG_BITS / 8..FRAME_BYTES + TAG_BITS / 8) throw BackupException(BackupException.Reason.WRONG_PASSPHRASE_OR_DAMAGED)
                    ByteArray(length).also(data::readFully)
                } catch (_: EOFException) { throw BackupException(BackupException.Reason.TRUNCATED) }
                plain = try {
                    Cipher.getInstance("AES/GCM/NoPadding").run {
                        init(Cipher.DECRYPT_MODE, secret, GCMParameterSpec(TAG_BITS, nonce(prefix, counter)))
                        updateAAD(aad(headerBytes, counter, final))
                        doFinal(sealed)
                    }
                } catch (error: GeneralSecurityException) { throw BackupException(BackupException.Reason.WRONG_PASSPHRASE_OR_DAMAGED, error) }
                position = 0; counter++
                if (final) {
                    finished = true
                    if (data.read() != -1) throw BackupException(BackupException.Reason.WRONG_PASSPHRASE_OR_DAMAGED)
                }
                return true
            }

            override fun read(): Int {
                val one = ByteArray(1)
                return if (read(one, 0, 1) == -1) -1 else one[0].toInt() and 0xff
            }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (len == 0) return 0
                while (position == plain.size) if (!next()) return -1
                val take = minOf(len, plain.size - position)
                System.arraycopy(plain, position, b, off, take)
                position += take
                return take
            }
            /** Draining to the end authenticates the final frame even when the reader stopped early. */
            fun drain() { while (next()) position = plain.size }
            override fun close() { drain(); input.close() }
        }
    }
}

/** What a backup contains: the private tables and the learner's recordings. Models and bundled content are not copied. */
@Serializable
data class BackupManifest(
    val format: Int = 1,
    val createdAtEpochMillis: Long,
    val appVersion: String,
    val recordingsDirectory: String,
    val records: Int,
    val packs: Int,
    val recordings: Int,
)

@Serializable internal data class RecordLine(val key: String, val kind: String, val exam: String, val payload: String) {
    constructor(record: StoredRecord) : this(record.key, record.kind, record.exam, record.payload)
    fun record() = StoredRecord(key, kind, exam, payload)
}
@Serializable private data class PackLine(val id: String, val version: Int, val payload: String)

data class BackupContents(val manifest: BackupManifest, val records: List<StoredRecord>, val packs: List<StoredPack>, val recordings: Map<String, File>,
                          /** Rows the exporting app could not read, carried as they were and never counted as restored. */
                          val unreadable: List<StoredRecord> = emptyList())

/** ZIP layout inside the encrypted stream. Recording names are flat file names; anything else is refused on restore. */
object BackupArchive {
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = false }
    private val safeName = Regex("[A-Za-z0-9._-]{1,128}")
    private const val RECORDINGS = "recordings/"
    // Present only when there is something in it, so ordinary backups keep the layout earlier versions read.
    private const val UNREADABLE = "unreadable.jsonl"

    /** Files [write] will include; the manifest must count exactly these. */
    fun accepts(file: File) = file.isFile && safeName.matches(file.name)

    /** [wrote] receives the size of each part as it goes in, before compression. It may throw to stop. */
    fun write(out: OutputStream, manifest: BackupManifest, records: List<StoredRecord>, packs: List<StoredPack>, recordings: List<File>,
              unreadable: List<StoredRecord> = emptyList(), wrote: (Long) -> Unit = {}) {
        val zip = ZipOutputStream(out)
        fun entry(name: String, body: () -> Unit) { zip.putNextEntry(ZipEntry(name)); body(); zip.closeEntry() }
        fun line(text: String) { val bytes = (text + "\n").toByteArray(); zip.write(bytes); wrote(bytes.size.toLong()) }
        entry("backup.json") { zip.write(json.encodeToString(manifest).toByteArray()) }
        entry("records.jsonl") { records.forEach { line(json.encodeToString(RecordLine(it))) } }
        entry("packs.jsonl") { packs.forEach { line(json.encodeToString(PackLine(it.id, it.version, it.payload))) } }
        if (unreadable.isNotEmpty()) entry(UNREADABLE) { unreadable.forEach { line(json.encodeToString(RecordLine(it))) } }
        val buffer = ByteArray(64 * 1024)
        recordings.filter(::accepts).forEach { file -> entry(RECORDINGS + file.name) {
            file.inputStream().use { stream ->
                while (true) {
                    val size = stream.read(buffer)
                    if (size < 0) break
                    zip.write(buffer, 0, size)
                    wrote(size.toLong())
                }
            }
        } }
        zip.finish()
    }

    /** Recordings are streamed into [scratch]; the caller moves them only after the whole stream has authenticated. */
    fun read(input: InputStream, scratch: File): BackupContents {
        scratch.mkdirs()
        val baseDir = scratch.canonicalFile
        return scan(input) { name, recording ->
            val target = File(baseDir, name).canonicalFile
            val targetPath = target.toPath()
            // Canonicalization can leave a dangling symlink unresolved.
            if (target == baseDir || !targetPath.startsWith(baseDir.toPath()) || Files.isSymbolicLink(targetPath))
                throw BackupException(BackupException.Reason.UNSAFE_ENTRY)
            Files.newOutputStream(targetPath, StandardOpenOption.WRITE, StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING, LinkOption.NOFOLLOW_LINKS).use { recording.copyTo(it) }
            target
        }
    }

    /** Reads a finished archive to its end and compares it with its own manifest, without writing anything. */
    fun check(input: InputStream): BackupManifest {
        val buffer = ByteArray(64 * 1024)
        return scan(input) { name, recording -> while (recording.read(buffer) >= 0) Unit; File(name) }.manifest
    }

    private fun scan(input: InputStream, recording: (String, InputStream) -> File): BackupContents = try {
        contents(ZipInputStream(input), recording)
    } catch (error: IllegalArgumentException) { throw BackupException(BackupException.Reason.UNSUPPORTED_FORMAT, error)
    } catch (error: ZipException) { throw BackupException(BackupException.Reason.UNSUPPORTED_FORMAT, error)
    } catch (error: EOFException) { throw BackupException(BackupException.Reason.UNSUPPORTED_FORMAT, error) }

    private fun contents(zip: ZipInputStream, recording: (String, InputStream) -> File): BackupContents {
        var manifest: BackupManifest? = null
        val records = mutableListOf<StoredRecord>()
        val packs = mutableListOf<StoredPack>()
        val unreadable = mutableListOf<StoredRecord>()
        val recordings = linkedMapOf<String, File>()
        fun lines(body: (String) -> Unit) = zip.bufferedReader().lineSequence().filter { it.isNotBlank() }.forEach(body)
        while (true) {
            val entry = zip.nextEntry ?: break
            val name = entry.name
            when {
                name == "backup.json" -> manifest = json.decodeFromString(zip.readBytes().toString(Charsets.UTF_8))
                name == "records.jsonl" -> lines { records += json.decodeFromString<RecordLine>(it).record() }
                name == "packs.jsonl" -> lines { line -> json.decodeFromString<PackLine>(line).let { packs += StoredPack(it.id, it.version, it.payload) } }
                name == UNREADABLE -> lines { unreadable += json.decodeFromString<RecordLine>(it).record() }
                name.startsWith(RECORDINGS) && safeName.matches(name.removePrefix(RECORDINGS)) && !entry.isDirectory -> {
                    val fileName = name.removePrefix(RECORDINGS)
                    if (fileName == "." || fileName == "..") throw BackupException(BackupException.Reason.UNSAFE_ENTRY)
                    recordings[fileName] = recording(fileName, zip)
                }
                else -> throw BackupException(BackupException.Reason.UNSAFE_ENTRY)
            }
        }
        val found = manifest ?: throw BackupException(BackupException.Reason.UNSUPPORTED_FORMAT)
        if (found.format != 1 || found.records != records.size || found.packs != packs.size || found.recordings != recordings.size)
            throw BackupException(BackupException.Reason.UNSUPPORTED_FORMAT)
        return BackupContents(found, records, packs, recordings, unreadable)
    }
}

/**
 * Restore adds what is missing and never overwrites newer local work. Work that carries a time takes the strictly newer side. A
 * mode with no local work takes its state (profile, plan, course progress, open session) from the backup; a paused first response
 * already counts as work. In a mode that is in use, a course moves only as a whole, and a profile only fills its blanks.
 */
object BackupMerge {
    private val examState = setOf("profile", "plan", "course_plan", "course_progress", "session")
    /** Days are numbered inside one plan, so completed days mean nothing beside another plan. */
    private val course = setOf("plan", "course_plan", "course_progress")
    private val dated = setOf("draft", "revision", "notebook", "mark")
    private val profileBlanks = listOf("target", "examDateEpochDay", "knownResult")

    data class Result(val put: List<StoredRecord>, val packs: List<StoredPack>, val added: Int, val replacedFresh: Int, val keptLocal: Int, val unchanged: Int,
                      /** Modes whose defaults were replaced because there was no local study work. */
                      val replacedExams: Set<String> = emptySet(),
                      /** Local items the backup had a newer or more complete version of. */
                      val updated: Int = 0)

    /** [unreadable] names local rows whose text cannot be read; a readable copy from the backup takes their place. */
    fun plan(local: List<StoredRecord>, backup: List<StoredRecord>, localPacks: Set<Pair<String, Int>>, backupPacks: List<StoredPack>,
             fromRecordings: String, toRecordings: String, unreadable: Set<String> = emptySet()): Result {
        val existing = local.filter { it.key !in unreadable }.associateBy { it.key }
        val incomingByKey = backup.associateBy { it.key }
        val inUse = local.filter { it.kind != "profile" && it.kind != "plan" && it.kind != "course_plan" }
            .mapTo(mutableSetOf()) { it.exam }
        val withCourse = existing.values.filter { it.kind in course }.mapTo(mutableSetOf()) { it.exam }
        val restoredCourses = inUse.filterTo(mutableSetOf()) { takesCourse(it, existing, incomingByKey) }
        val answered by lazy { (existing.values + backup).filter { it.kind == "attempt" }.mapNotNullTo(mutableSetOf()) { fields(it)?.text("workId") } }
        val open = existing.values.filter { it.kind == "session" }.mapNotNullTo(mutableSetOf(), ::openWork)
        val put = mutableListOf<StoredRecord>()
        var added = 0; var replaced = 0; var kept = 0; var same = 0; var updated = 0
        val replacedExams = mutableSetOf<String>()
        fun relocated(record: StoredRecord) = if (fromRecordings == toRecordings) record
            else record.copy(payload = record.payload.replace("\"$fromRecordings/", "\"$toRecordings/"))
        backup.forEach { incoming ->
            val moved = relocated(incoming)
            val current = existing[incoming.key]
            val mode = incoming.exam
            when {
                current != null && current.payload == moved.payload -> same++
                incoming.kind in course && mode in inUse && mode in withCourse -> when {
                    mode !in restoredCourses || incoming.kind == "plan" && current != null && activeIntensive(current) -> kept++
                    else -> { put += moved; if (current == null) added++ else updated++ }
                }
                current == null -> { put += moved; added++ }
                incoming.kind in examState && mode !in inUse -> { put += moved; replaced++; replacedExams += mode }
                incoming.kind == "profile" -> filled(current, moved)?.let { put += it; updated++ } ?: kept++
                incoming.kind in dated && newer(current, moved, open) { it in answered } -> { put += moved; updated++ }
                else -> kept++
            }
        }
        val packs = backupPacks.filter { (it.id to it.version) !in localPacks }.distinctBy { it.id to it.version }
        return Result(put, packs, added, replaced, kept, same, replacedExams, updated)
    }

    /**
     * The backup's course replaces a local one only when it has finished days, the local one was never worked on and no course day is
     * open. Progress is first saved when a day is finished or a new route follows a finished one, so its record alone means work.
     */
    private fun takesCourse(exam: String, local: Map<String, StoredRecord>, backup: Map<String, StoredRecord>): Boolean {
        val progress = backup["course_progress:$exam"]
        if (completedDays(progress) == 0 || "course_progress:$exam" in local) return false
        val planId = fields(progress)?.text("planId")
        if (planId == null || fields(backup["course_plan:$exam"])?.text("id") != planId) return false
        if ("plan:$exam" !in backup && local["plan:$exam"]?.let(::activeIntensive) == false) return false
        val session = fields(local["session:$exam"]) ?: return true
        return session.flag("finished") || session["courseDay"].let { it == null || it is JsonNull }
    }

    private fun completedDays(progress: StoredRecord?) = (fields(progress)?.get("completedDays") as? JsonArray)?.size ?: 0

    /** An intensive plan is a separate choice with its own blocks; it can stay beside a restored course. */
    private fun activeIntensive(plan: StoredRecord) = fields(plan)?.text("mode") == "INTENSIVE"

    /** The answer an unfinished session is writing. Its next save would put the older text back, so its draft stays with it. */
    private fun openWork(session: StoredRecord): String? {
        val fields = fields(session)?.takeIf { !it.flag("finished") } ?: return null
        val index = (fields["index"] as? JsonPrimitive)?.intOrNull ?: 0
        val planned = ((fields["activities"] as? JsonArray)?.getOrNull(index) as? JsonObject)?.text("workId")
        return planned ?: fields.text("manualWorkId") ?: "${fields.text("id")}:$index"
    }

    private fun newer(current: StoredRecord, incoming: StoredRecord, open: Set<String>, answered: (String?) -> Boolean): Boolean {
        val here = fields(current) ?: return false
        val there = fields(incoming) ?: return false
        if (current.kind == "draft") {
            val work = there.text("workId")
            if (work != null && work in open) return false
            val submittedHere = here.flag("submitted")
            val submittedThere = there.flag("submitted")
            if (submittedHere != submittedThere && answered(work)) {
                // The answer is already in the history. A draft that only repeats the start of it is not unfinished work.
                if (submittedHere) return false
                if (there.text("text").orEmpty().trim().startsWith(here.text("text").orEmpty().trim()) &&
                    there.recordings().containsAll(here.recordings())) return true
            }
        }
        return (there.time() ?: return false) > (here.time() ?: return false)
    }

    /** Values set on this device always stay. */
    private fun filled(current: StoredRecord, incoming: StoredRecord): StoredRecord? {
        val here = fields(current) ?: return null
        val there = fields(incoming) ?: return null
        val found = profileBlanks.filter { here[it].blank() && !there[it].blank() }
        return if (found.isEmpty()) null else current.copy(payload = JsonObject(here + found.associateWith { there.getValue(it) }).toString())
    }

    private fun fields(record: StoredRecord?): JsonObject? =
        record?.let { try { Json.parseToJsonElement(it.payload) as? JsonObject } catch (_: IllegalArgumentException) { null } }
    private fun JsonObject.text(name: String) = (get(name) as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.flag(name: String) = (get(name) as? JsonPrimitive)?.booleanOrNull == true
    private fun JsonObject.recordings() = ((get("recordingPaths") as? JsonArray).orEmpty() + listOfNotNull(get("recordingPath")))
        .mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.substringAfterLast('/') }.toSet()
    private fun JsonObject.time() = (get("updatedAt") as? JsonPrimitive)?.longOrNull
    private fun JsonElement?.blank() = this == null || this is JsonPrimitive && contentOrNull.isNullOrBlank()
}
