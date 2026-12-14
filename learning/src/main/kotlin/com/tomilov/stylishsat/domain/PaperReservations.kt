package com.tomilov.stylishsat.domain

/** Until a sitting is closed, no guided activity may reveal a reserved question or its siblings. */
class PaperReservations(runs: Collection<PaperRun>, mode: LearningMode) {
    private val reserved = runs.filter { it.exam == mode && it.active }.flatMap { it.exercises }
    private val ids = reserved.mapTo(hashSetOf()) { it.id }
    private val families = reserved.mapTo(hashSetOf()) { it.familyId }
    private val sources = reserved.mapTo(hashSetOf()) { it.sourceId }
    private val contents = reserved.flatMap(ContentPackCodec::sourceSignatures).toSet()

    operator fun contains(item: Exercise): Boolean = reserved.isNotEmpty() && (
        item.id in ids || item.familyId in families || item.sourceId in sources ||
            contents.isNotEmpty() && ContentPackCodec.sourceSignatures(item).any { it in contents }
        )

    fun exclude(pack: ContentPack): ContentPack = if (reserved.isEmpty()) pack
        else pack.copy(exercises = pack.exercises.filterNot { it in this })
}
