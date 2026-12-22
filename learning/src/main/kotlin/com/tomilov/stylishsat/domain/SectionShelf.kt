package com.tomilov.stylishsat.domain

/** A full section together with what the learner has already done in it. [results] are its closed sittings, latest first. */
data class ShelfSection(val section: SourceSection, val answered: Int, val results: List<PaperRun>) {
    val fresh: Boolean get() = answered == 0 && results.isEmpty()
}

/** Untouched sections first, so the next new one needs no search. Each group keeps the order of the package. */
fun sectionShelf(sections: List<SourceSection>, attempts: List<Attempt>, runs: Collection<PaperRun>): List<ShelfSection> {
    val answered = attempts.groupBy({ it.exam }, { it.exerciseId }).mapValues { it.value.toSet() }
    val closed = runs.filter { it.kind == PaperKind.SECTION && !it.active }.sortedByDescending { it.finishedAt ?: it.startedAt }
        .groupBy { Triple(it.exam, it.sourceSkillId, it.sourceId) }
    return sections.map { section ->
        ShelfSection(section, section.exercises.count { it.id in answered[section.exam].orEmpty() },
            closed[Triple(section.exam, section.skillId, section.sourceId)].orEmpty())
    }.sortedBy { !it.fresh }
}
