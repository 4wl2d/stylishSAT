package com.tomilov.stylishsat.data

import com.tomilov.stylishsat.domain.ContentPack
import com.tomilov.stylishsat.domain.ContentPackCodec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import java.io.IOException

/** Why a content package was refused. The message stays technical; the interface has its own text for each [reason]. */
class ImportException(val reason: Reason, detail: String, cause: Throwable? = null) : IllegalArgumentException(detail, cause) {
    enum class Reason {
        NOT_A_PACKAGE, NEWER_FORMAT, INVALID_CONTENT, WRONG_PACKAGE, NOT_NEWER, CHANGED_ITEM, MISSING_MEDIA, TOO_LARGE
    }
}

/** Every rule a content package must pass before it is stored next to the versions the learner has already answered. */
object ImportCheck {
    const val MAX_BYTES = 16 * 1024 * 1024

    private inline fun demand(condition: Boolean, reason: ImportException.Reason, detail: () -> String) {
        if (!condition) throw ImportException(reason, detail())
    }

    fun size(bytes: Int) = demand(bytes <= MAX_BYTES, ImportException.Reason.TOO_LARGE) { "Package exceeds 16 MB" }

    fun decode(raw: String): ContentPack {
        size(raw.toByteArray().size)
        val pack = try { ContentPackCodec.decode(raw) }
            catch (error: IllegalArgumentException) { throw ImportException(reason(raw), error.message.orEmpty(), error) }
        demand(pack.skills.all { it.exam.isExam } && pack.exercises.all { it.exam.isExam }, ImportException.Reason.WRONG_PACKAGE) {
            "The Free Roam book is installed separately from exam content."
        }
        return pack
    }

    /** The codec only says that decoding failed; the document itself tells a wrong file from a damaged or newer package. */
    private fun reason(raw: String): ImportException.Reason {
        val document = try { Json.parseToJsonElement(raw) as? JsonObject } catch (_: IllegalArgumentException) { null }
        val schema = (document?.get("schemaVersion") as? JsonPrimitive)?.intOrNull
        return when {
            schema == null || "exercises" !in document -> ImportException.Reason.NOT_A_PACKAGE
            schema > ContentPackCodec.SCHEMA_VERSION -> ImportException.Reason.NEWER_FORMAT
            else -> ImportException.Reason.INVALID_CONTENT
        }
    }

    fun media(path: String, open: () -> Unit) {
        demand(path.startsWith("audio/") && !path.contains(".."), ImportException.Reason.MISSING_MEDIA) { "Invalid media path" }
        try { open() } catch (error: IOException) { throw ImportException(ImportException.Reason.MISSING_MEDIA, path, error) }
    }

    /** [previousPacks] holds every installed version, including items absent from the active package. */
    fun compatible(pack: ContentPack, previousPacks: List<ContentPack>) {
        demand(previousPacks.all { it.id == pack.id }, ImportException.Reason.WRONG_PACKAGE) { "Use an update of the installed package" }
        demand(previousPacks.none { it.version >= pack.version }, ImportException.Reason.NOT_NEWER) { "Package version must increase" }
        val skillsById = pack.skills.associateBy { it.id }
        val exercisesById = pack.exercises.associateBy { it.id }
        // Conflicting historical ownership is rejected, never repaired by overwriting records.
        previousPacks.forEach { previousPack ->
            previousPack.skills.forEach { previousSkill ->
                skillsById[previousSkill.id]?.let { skill ->
                    demand(skill.exam == previousSkill.exam, ImportException.Reason.CHANGED_ITEM) { "Skill exam cannot change: ${skill.id}" }
                }
            }
            previousPack.exercises.forEach { previousExercise ->
                exercisesById[previousExercise.id]?.let { exercise ->
                    demand(exercise.exam == previousExercise.exam && exercise.skillId == previousExercise.skillId, ImportException.Reason.CHANGED_ITEM) {
                        "Exercise exam or skill cannot change: ${exercise.id}"
                    }
                }
            }
        }
        val previous = previousPacks.flatMap { it.exercises }
        val byVersion = previous.associateBy { it.id to it.version }
        val familySplits = previous.associate { it.familyId to it.split }
        val sourceSplits = previous.associate { it.sourceId to it.split }
        val signatureSplits = previous.flatMap { exercise -> ContentPackCodec.sourceSignatures(exercise).map { it to exercise.split } }.toMap()
        fun unchanged(condition: Boolean, detail: () -> String) = demand(condition, ImportException.Reason.CHANGED_ITEM, detail)
        pack.exercises.forEach { exercise ->
            byVersion[exercise.id to exercise.version]?.let { published ->
                unchanged(published == exercise) { "Changed exercise requires a new exercise version: ${exercise.id}" }
            }
            unchanged(familySplits[exercise.familyId]?.let { it == exercise.split } != false) { "Family split cannot change" }
            unchanged(sourceSplits[exercise.sourceId]?.let { it == exercise.split } != false) { "Source split cannot change" }
            unchanged(ContentPackCodec.sourceSignatures(exercise).all { signature -> signatureSplits[signature]?.let { it == exercise.split } != false }) {
                "Original text or audio cannot move to another split"
            }
        }
    }
}
