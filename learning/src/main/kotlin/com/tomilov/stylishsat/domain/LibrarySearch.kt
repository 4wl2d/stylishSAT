package com.tomilov.stylishsat.domain

/** What a library search found: topics by name, lessons by their text, full sections by title. */
data class LibraryResults(val skills: List<Skill>, val lessons: List<Lesson>, val sections: List<SourceSection>) {
    val empty: Boolean get() = skills.isEmpty() && lessons.isEmpty() && sections.isEmpty()
}

fun librarySearch(pack: ContentPack, exam: Exam, query: TextQuery): LibraryResults {
    val skills = pack.skills.filter { it.exam == exam }
    val byId = skills.associateBy { it.id }
    fun names(skillId: String) = byId[skillId]?.title ?: LocalizedText()
    return LibraryResults(
        skills.filter { query.matches(it.title.en, it.title.ru, it.section, it.description.en, it.description.ru) },
        pack.lessons.filter { lesson ->
            lesson.skillId in byId && query.matches(lesson.title.en, lesson.title.ru, lesson.body.en, lesson.body.ru,
                lesson.workedExample.en, lesson.workedExample.ru, names(lesson.skillId).en, names(lesson.skillId).ru)
        }.sortedBy { !query.matches(it.title.en, it.title.ru) },
        Sections.of(pack, exam, ContentSplit.PRACTICE).filter { query.matches(it.title, names(it.skillId).en, names(it.skillId).ru) },
    )
}
