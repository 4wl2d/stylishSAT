package com.tomilov.stylishsat.domain

/** Named practice intentions. These never borrow papers, placement questions or timed checks. */
enum class ExamFocus(val mode: LearningMode, val title: LocalizedText, val tactic: LocalizedText) {
    SAT_TEXT(Exam.SAT, LocalizedText("Reading and Writing", "Чтение и письмо"),
        LocalizedText("Name what the question asks for. Find a line or rule that rules out the closest alternative.",
            "Определите, что нужно найти. Какая строка или какое правило исключает ближайший другой вариант?")),
    SAT_MATH(Exam.SAT, LocalizedText("Math", "Математика"),
        LocalizedText("Name the unknown and its units first. Check your answer against the original conditions.",
            "Сначала назовите неизвестную величину и единицы измерения. Сверьте ответ с исходными условиями.")),
    READING(Exam.IELTS, LocalizedText("Academic Reading", "Академическое чтение"),
        LocalizedText("Find the paraphrase. Check which part of the text supports each word in your answer.",
            "Найдите перефразированную мысль. Проверьте, где в тексте подтверждается каждое слово ответа.")),
    LISTENING(Exam.IELTS, LocalizedText("Listening", "Аудирование"),
        LocalizedText("Predict the missing detail before you play the clip. Listen for corrections and changes of mind.",
            "Предположите, какую деталь нужно услышать. Следите за поправками и изменениями решения.")),
    VISUAL(Exam.IELTS, LocalizedText("Writing · Task 1", "Письмо · задание 1"),
        LocalizedText("Describe the main pattern before choosing the figures or stages that show it.",
            "Выделите главную закономерность, затем подберите цифры или этапы, которые её показывают.")),
    ESSAY(Exam.IELTS, LocalizedText("Writing · Task 2", "Письмо · задание 2"),
        LocalizedText("Map every part of the question. Support each point with a reason and a concrete example.",
            "Разберите все части вопроса. Подкрепите каждую мысль доводом и конкретным примером.")),
    SPEAKING(Exam.IELTS, LocalizedText("Speaking", "Устная речь"),
        LocalizedText("Start with a direct answer, then add a specific detail. Replay your take and listen for clear links.",
            "Сначала ответьте прямо, затем добавьте подробность. Прослушайте запись и проверьте связь мыслей."));

    fun matches(item: Exercise, skill: Skill?): Boolean = mode == item.exam && when (this) {
        SAT_TEXT -> skill?.section == "Reading and Writing"
        SAT_MATH -> skill?.section == "Math"
        READING -> item.skillId == "ielts_reading"
        LISTENING -> item.skillId == "ielts_listening"
        VISUAL -> item.type == ExerciseType.WRITING && StudyPlanner.writingFormat(item) == 0
        ESSAY -> item.type == ExerciseType.WRITING && StudyPlanner.writingFormat(item) == 1
        SPEAKING -> item.type == ExerciseType.SPEAKING
    }

    fun round(pack: ContentPack, journal: LearningJournal, today: Long, priorities: Set<String>?): PracticeRound? {
        if (journal.mode != mode) return null
        val skills = pack.skills.associateBy { it.id }
        val items = pack.exercises.filter {
            it.split == ContentSplit.PRACTICE && matches(it, skills[it.skillId]) &&
                (priorities == null || it.skillId in priorities)
        }
        if (items.isEmpty()) return null
        if (!StudyPlanner.openResponse(items.first())) {
            return ExamPractice.short(pack.copy(exercises = items), journal, today, priorities)?.copy(focus = this)
        }
        val history = StudyPlanner.PracticeHistory(pack, journal.events.map { it.attempt })
        val lastUse = journal.events.associate { it.attempt.exerciseId to it.attempt.timestampEpochMillis }
        val next = items.minWith(compareBy({ history.familiar(it, false) }, { lastUse[it.id] ?: Long.MIN_VALUE },
            { it.expectedSeconds }, { it.id }))
        return PracticeRound(PracticeReason.FOCUS, listOf(next), focus = this)
    }
}
