package com.tomilov.stylishsat.curriculum

import com.tomilov.stylishsat.domain.*
import com.tomilov.stylishsat.curriculum.RoamKind.*

enum class RoamFocus(val label: LocalizedText, vararg val kinds: RoamKind) {
    WORDS(LocalizedText("Words in context", "Слова в контексте"), CHOOSE, REPLY, TRANSFER),
    GRAMMAR(LocalizedText("Grammar", "Грамматика"), GAP, REPAIR, RECALL),
    READING(LocalizedText("Reading", "Чтение"), READ),
    LISTENING(LocalizedText("Listening", "Аудирование"), LISTEN),
    WRITING(LocalizedText("Writing", "Письмо"), WRITE),
    SPEAKING(LocalizedText("Speaking", "Устная речь"), SPEAK),
}

/**
 * Small independent rounds. First visits move from noticing to production. Delayed visits
 * reserve opportunities to retrieve and transfer. A learner can override the route at any time.
 */
class RoamPlanner(
    private val book: RoamBook,
    private val journal: LearningJournal,
    private val today: Long,
) {
    init { require(journal.mode == LearningMode.FREE_ROAM) }

    private val visits = journal.events.groupBy { it.attempt.exerciseId }
    private val last = journal.events.lastOrNull()
    private val due = journal.due(today)
    private val introductions = journal.bySkill.mapValues { (_, events) -> events.first().day }
    private val recent = journal.events.filter { it.attempt.correct != null }.takeLast(5)
    private val stretch = recent.count { it.independentWin } >= 4 && recent.last().independentWin

    private fun lastTime(scene: Scene) = journal.bySkill[scene.skillId]?.lastOrNull()?.attempt?.timestampEpochMillis ?: Long.MIN_VALUE

    private fun closedCount(scene: Scene) = journal.bySkill[scene.skillId].orEmpty()
        .filter { it.attempt.correct != null }.map { it.attempt.exerciseId }.distinct().size

    private fun used(item: Exercise) = visits[item.id].orEmpty().size

    private fun ordered(scene: Scene, preference: List<RoamKind>): List<Exercise> =
        preference.map { scene.tasks.getValue(it) }.sortedWith(compareBy(
            { used(it) > 0 }, { used(it) }, { visits[it.id]?.lastOrNull()?.attempt?.timestampEpochMillis ?: Long.MIN_VALUE },
        ))

    fun next(): PracticeRound {
        // With just one round a day a growing review queue used to consume every future visit.
        // Give a new scene a turn after a review day, and never require a second review round today.
        val lastDay = last?.day
        val reviewedToday = journal.events.any { it.day == today && introductions.getValue(it.attempt.skillId) < today }
        val previousDayWasReviewOnly = lastDay != null && lastDay < today && lastDay !in introductions.values
        if (due.isNotEmpty() && !reviewedToday && !previousDayWasReviewOnly) return review(due, PracticeReason.DUE)
        val previous = last?.attempt?.skillId?.let(book.bySkill::get)
        if (previous != null) {
            val count = closedCount(previous)
            val misses = journal.bySkill[previous.skillId].orEmpty().takeLast(4).count { it.attempt.correct == false }
            if (previous.skillId in journal.unresolved && count < 5 && misses > 0)
                return repair(previous)
            if (count in 1..2 && previous.skillId !in journal.earned) return visit(previous)
        }

        // Follow an explored district, then offer an unvisited one. No locks or exam placement.
        val latestNew = journal.bySkill.values.maxByOrNull { it.first().attempt.timestampEpochMillis }
            ?.first()?.attempt?.skillId?.let(book.bySkill::get)
        val order = latestNew?.let { book.byDistrict.getValue(it.district) }.orEmpty() + book.scenes
        order.firstOrNull { it.skillId !in journal.bySkill }?.let { return visit(it) }
        // Every scene has been offered. Skipped ones come back below, the oldest first, and are still introduced as new.
        // An exhausted scene cannot earn fresh evidence from endless repeats. Prefer unused
        // activities, then rotate by last visit even if a phrase is still uncollected.
        val available = book.scenes.filter { scene -> scene.tasks.values.any { used(it) == 0 } }
        if (available.isEmpty()) return visit(book.scenes.minBy(::lastTime))
        return visit(available.minWith(compareBy<Scene>(
            { closedCount(it) == 8 }, { it.skillId in journal.earned },
            { it.tasks.values.count { item -> used(item) > 0 } }, { lastTime(it) },
        )))
    }

    fun visit(scene: Scene): PracticeRound {
        val first = scene.skillId !in journal.explored
        val familiar = scene.skillId in journal.earned
        val challenge = familiar || stretch && scene.skillId !in journal.unresolved
        val listen = (scene.number + scene.district.ordinal) % 2 == 0
        val input = if (listen) LISTEN else READ
        val preference = when {
            familiar -> listOf(RECALL, TRANSFER, REPLY, LISTEN, REPAIR, READ, GAP, CHOOSE)
            challenge -> listOf(input, REPAIR, REPLY, GAP, CHOOSE, READ, LISTEN, TRANSFER, RECALL)
            else -> listOf(CHOOSE, GAP, input, REPLY, REPAIR, READ, LISTEN, TRANSFER, RECALL)
        }
        val output = ordered(scene, if (listen) listOf(SPEAK, WRITE) else listOf(WRITE, SPEAK)).first()
        val reason = when {
            familiar -> PracticeReason.STRETCH
            first -> PracticeReason.NEW
            else -> PracticeReason.CONTINUE
        }
        return PracticeRound(reason, ordered(scene, preference.distinct()).take(3) + output,
            teach = if (first) setOf(scene.skillId) else emptySet())
    }

    private fun repair(scene: Scene): PracticeRound {
        val missed = journal.unresolved[scene.skillId]?.exerciseId?.let(book.kinds::get)
        val practice = when (missed) {
            GAP, RECALL, REPAIR -> listOf(CHOOSE, GAP, REPAIR, RECALL, REPLY)
            LISTEN, READ -> listOf(READ, LISTEN, REPLY, CHOOSE, GAP)
            else -> listOf(REPLY, CHOOSE, READ, GAP, REPAIR)
        }
        return PracticeRound(PracticeReason.REPAIR,
            ordered(scene, practice).filterNot { it.id == journal.unresolved[scene.skillId]?.exerciseId }.take(2) +
                ordered(scene, listOf(WRITE, SPEAK)).first(), teach = setOf(scene.skillId))
    }

    /** Mix across scenes. If there is no due work, prioritize mistakes then recently learned phrases. */
    fun mix(): PracticeRound {
        val learned = book.scenes.filter { it.skillId in journal.explored }.sortedBy(::lastTime)
        val ids = (due + journal.unresolved.keys.reversed() + learned.map { it.skillId }).distinct()
        return if (ids.isEmpty()) visit(book.scenes.first())
        else review(ids, if (due.isEmpty()) PracticeReason.MIX else PracticeReason.DUE)
    }

    private fun review(ids: List<String>, reason: PracticeReason): PracticeRound {
        val scenes = ids.mapNotNull(book.bySkill::get).take(3)
        val pools = scenes.map { scene ->
            val preferred = if (scene.skillId in journal.unresolved) listOf(REPLY, GAP, REPAIR, CHOOSE, READ, LISTEN, TRANSFER, RECALL)
                else listOf(RECALL, TRANSFER, REPAIR, REPLY, LISTEN, READ, GAP, CHOOSE)
            ordered(scene, preferred)
        }
        // One recall per topic before a second try, so the next answer isn't primed by the same example.
        val items = (0..1).flatMap { index -> pools.map { it[index] } }.take(3)
        return PracticeRound(reason, items)
    }

    /** Focused practice can be confined to a district. Open work is one small response at a time. */
    fun focus(focus: RoamFocus, district: District? = null): PracticeRound {
        val scenes = district?.let { book.byDistrict.getValue(it) } ?: book.scenes
        val kinds = focus.kinds.toList()
        val ranked = scenes.map { scene -> ordered(scene, kinds).first() }
            .sortedWith(compareBy({ used(it) > 0 }, { it.skillId !in due }, { it.skillId !in journal.unresolved },
                { used(it) }, { visits[it.id]?.lastOrNull()?.attempt?.timestampEpochMillis ?: Long.MIN_VALUE }))
        val chosen = ranked.take(if (kinds.first().open) 1 else 3)
        val first = chosen.first()
        return PracticeRound(PracticeReason.FOCUS, chosen,
            if (first.skillId !in journal.explored) setOf(first.skillId) else emptySet())
    }
}
