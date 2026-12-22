package com.tomilov.stylishsat.domain

/**
 * Short exam rounds are a way back in, even with only a few minutes available.
 * Full papers, diagnostics and study routes keep their distinct selection contracts.
 */
object ExamPractice {
    fun short(
        pack: ContentPack,
        journal: LearningJournal,
        today: Long,
        priorities: Set<String>? = null,
        focus: String? = null,
    ): PracticeRound? {
        val mode = journal.mode
        if (!mode.isExam) return null
        val due = journal.due(today)
        val misses = journal.unresolved.keys.reversed()
        val states = journal.states.values.toList()
        val candidates = pack.exercises.filter {
            it.exam == mode && it.split == ContentSplit.PRACTICE && !StudyPlanner.openResponse(it) &&
                (priorities == null || it.skillId in priorities) && (focus == null || it.skillId == focus)
        }
        if (candidates.isEmpty()) return null
        val history = StudyPlanner.PracticeHistory(pack, journal.events.map { it.attempt })
        val bySkill = candidates.groupBy { it.skillId }
        val ranked = StudyPlanner.rankedSkills(pack, mode, states, today)
        val leastPractised = ranked.sortedBy { journal.bySkill[it.id]?.size ?: 0 }
        val skillOrder = (due + misses + leastPractised.map { it.id }).distinct()
        val sections = ranked.associate { it.id to it.section }
        val lastUse = journal.events.associate { it.attempt.exerciseId to it.attempt.timestampEpochMillis }
        val pools = skillOrder.mapNotNull { skill ->
            val level = journal.states[skill]?.difficulty ?: 1
            val items = bySkill[skill] ?: return@mapNotNull null
            val available = StudyPlanner.practiceAtLevel(items, level)
            val fresh = available.filterNot { history.familiar(it, false) }
            // A new passage at a lower level is more useful than the same answer again.
            val pool = fresh.ifEmpty { items.filter { it.difficulty <= level && !history.familiar(it, false) } }
                .ifEmpty { available }
            pool.sortedWith(compareBy({ history.used(it, false) }, { history.remediationRank(it) },
                { lastUse[it.id] ?: Long.MIN_VALUE }, { it.expectedSeconds }, { it.id }))
        }.filter { it.isNotEmpty() }
        val chosen = mutableListOf<Exercise>()
        val limit = if (mode == LearningMode.SAT) 3 else 2
        while (chosen.size < limit) {
            val next = pools.mapNotNull { pool -> pool.firstOrNull { item ->
                chosen.none { it.id == item.id || it.sourceId == item.sourceId || it.familyId == item.familyId }
            } }.minWithOrNull(compareBy<Exercise>(
                { chosen.any { other -> other.skillId == it.skillId } },
                { sections[chosen.lastOrNull()?.skillId] == sections[it.skillId] },
                { history.familiar(it, false) },
                { skillOrder.indexOf(it.skillId) },
            )) ?: break
            chosen += next
        }
        val first = chosen.firstOrNull() ?: return null
        val reason = when (first.skillId) {
            in due -> PracticeReason.DUE
            in misses -> PracticeReason.REPAIR
            else -> PracticeReason.QUICK
        }
        return PracticeRound(reason, chosen)
    }

    /** A partial diagnostic never repeats an answered item, and never claims to be complete. */
    fun diagnosticSlice(pack: ContentPack, mode: LearningMode, attempts: List<Attempt>): List<Exercise> =
        StudyPlanner.remainingDiagnostic(pack, mode, attempts).take(if (mode == LearningMode.SAT) 4 else 1)

    /** A single IELTS open task can take 40 minutes. Never silently interleave several essays in a drill. */
    fun adaptive(
        pack: ContentPack, journal: LearningJournal, today: Long, skillId: String?, priorities: Set<String>?,
    ): List<Exercise> {
        val mode = journal.mode
        if (!mode.isExam) return emptyList()
        val available = pack.exercises.filter { it.exam == mode && it.split == ContentSplit.PRACTICE &&
            (skillId == null || it.skillId == skillId) && (priorities == null || it.skillId in priorities) }
        val items = if (mode == LearningMode.IELTS && skillId == null) {
            available.filterNot(StudyPlanner::openResponse).ifEmpty { available }
        } else available
        val open = items.isNotEmpty() && items.all(StudyPlanner::openResponse)
        val limit = when {
            open && priorities != null -> 2 // An intensive explicitly reserves time for a pair of extended tasks.
            open -> 1
            mode == LearningMode.SAT -> 6
            else -> 4
        }
        return StudyPlanner.nextPractice(pack.copy(exercises = items), mode, journal.states.values.toList(),
            journal.events.map { it.attempt }, today, limit = limit)
    }

    /**
     * Earlier occasions a skill was practised, whatever number of answers each had. A drill or paper shares the part of its work id
     * before the colon; planned course work and records without a work id count once a day.
     */
    fun visits(events: List<LearningEvent>): Int =
        events.map { it.attempt.workId?.takeUnless { id -> '/' in id }?.substringBefore(':') ?: it.day }.distinct().size

    /** Match IELTS form and SAT subtopic when possible, then rotate examples within the skill. */
    fun lessonFor(lessons: List<Lesson>, item: Exercise, visits: Int): Lesson? {
        val options = lessons.filter { it.skillId == item.skillId }
        val labels = item.labelChoices.ifEmpty { item.options }
        val suffix = when {
            item.chart != null -> "task1_grouping"
            item.figure != null && item.type == ExerciseType.WRITING -> "task1_process"
            item.type == ExerciseType.WRITING -> "task2_question_map"
            item.format == QuestionFormat.MATCHING_HEADINGS -> "heading_scope"
            item.format == QuestionFormat.YES_NO_NOT_GIVEN -> "writer_views"
            // The first reading lesson explains TRUE, FALSE and NOT GIVEN; its id ends with the skill itself.
            item.format == QuestionFormat.TRUE_FALSE_NOT_GIVEN || "NOT GIVEN" in labels && "TRUE" in labels -> item.skillId
            "NOT GIVEN" in labels && "YES" in labels -> "writer_views"
            item.format == QuestionFormat.MAP_LABEL -> "map_orientation"
            item.format == QuestionFormat.MATCHING_INFORMATION -> "information_locations"
            item.format == QuestionFormat.DIAGRAM_LABEL -> "process_links"
            item.wordLimit != null && item.audioAssetPath != null -> "preview_fields"
            item.wordLimit != null -> "completion_fit"
            else -> null
        }
        return suffix?.let { key -> options.firstOrNull { it.id.endsWith("_$key") } }
            ?: options.takeIf { it.isNotEmpty() }?.let { it[visits % it.size] }
    }
}
