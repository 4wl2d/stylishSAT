package com.tomilov.stylishsat.curriculum

import com.tomilov.stylishsat.domain.*
import java.security.MessageDigest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()

@Serializable
private data class Manifest(val version: Int, val files: Map<String, String>, val lessons: Map<String, String>)

@Serializable
internal data class VoiceNote(
    val id: String, val sha256: String, val textSha256: String, val voice: String, val durationMs: Long,
) {
    val path get() = "audio/roam/v1/$id.ogg"
}

@Serializable
data class LessonChoice(val text: String, val feedback: LocalizedText)

/** A short reflection inside a lesson. Never passed to the scorer or assessment pools. */
@Serializable
data class LessonCheck(
    val lessonId: String,
    val prompt: String,
    val choices: List<LessonChoice>,
    val correct: Int,
)

/** Versioned separately from the importable exam bank. Old exercises keep their snapshot and clip paths. */
class Curriculum private constructor(
    val book: RoamBook,
    private val checks: Map<String, LessonCheck>,
    private val lessonHashes: Map<String, String>,
) {
    /** An import may keep an ID while replacing its lesson. An unrelated check would be misleading. */
    fun checkFor(lesson: Lesson): LessonCheck? {
        val check = checks[lesson.id] ?: return null
        val text = with(lesson) { listOf(id, skillId, title.en, title.ru, body.en, body.ru, workedExample.en, workedExample.ru) }
        return check.takeIf { sha256(text.joinToString("\u0000").encodeToByteArray()) == lessonHashes[lesson.id] }
    }

    companion object {
        fun load(read: (String) -> ByteArray): Curriculum {
            val manifest = Json.decodeFromString<Manifest>(read("curriculum-v1.json").decodeToString())
            require(manifest.version == 1)
            fun verified(path: String): String {
                val bytes = read(path)
                require(sha256(bytes) == manifest.files[path]) { "Content integrity check failed for $path" }
                return bytes.decodeToString()
            }

            val clips = Json.decodeFromString<List<VoiceNote>>(verified("roam/v1/audio.json"))
            val byId = clips.associateBy { it.id }
            val scenes = District.entries.flatMap { district ->
                val sources = Json.decodeFromString<List<SceneSource>>(verified("roam/v1/${district.key}.json"))
                require(sources.size == 6)
                sources.mapIndexed { index, scene ->
                    val clip = byId.getValue(scene.id)
                    val result = scene.toScene(district, index + 1, clip)
                    require(sha256(read(clip.path)) == clip.sha256) { "Voice note is missing or damaged: ${scene.id}" }
                    result
                }
            }
            require(scenes.size == clips.size)
            val checks = listOf("sat", "ielts").flatMap { key ->
                Json.decodeFromString<List<LessonCheck>>(verified("lesson_checks/$key-v1.json"))
            }
            val index = checks.associateBy { it.lessonId }
            require(index.size == checks.size && index.keys == manifest.lessons.keys)
            require(checks.all { it.choices.size == 3 && it.correct in it.choices.indices })
            return Curriculum(RoamBook(scenes), index, manifest.lessons)
        }
    }
}
