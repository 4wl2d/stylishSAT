package com.tomilov.stylishsat.curriculum

import com.tomilov.stylishsat.domain.*
import kotlinx.serialization.Serializable

/** A district is a context, not a level gate. All six are available from the first visit. */
enum class District(val key: String, val title: LocalizedText, val invitation: LocalizedText) {
    HARBOUR("harbour", LocalizedText("The harbour", "Гавань"),
        LocalizedText("Meet neighbours and make plans", "Знакомьтесь и договаривайтесь о встречах")),
    MARKET("market", LocalizedText("Market day", "Рынок"),
        LocalizedText("Order, compare and sort out a mix-up", "Заказывайте, сравнивайте и решайте недоразумения")),
    STREETS("streets", LocalizedText("City streets", "Улицы города"),
        LocalizedText("Ask the way and catch the last ferry", "Узнайте дорогу и успейте на последний паром")),
    STUDIO("studio", LocalizedText("The print studio", "Мастерская"),
        LocalizedText("Make a request and negotiate deadlines", "Формулируйте просьбы и согласовывайте сроки")),
    RADIO("radio", LocalizedText("Local radio", "Радиостанция"),
        LocalizedText("Tell the story of a mysterious piano", "Расскажите историю загадочного пианино")),
    SQUARE("square", LocalizedText("Town square", "Площадь"),
        LocalizedText("Question a claim and find common ground", "Проверяйте доводы и ищите общий язык")),
}

@Serializable
enum class RoamKind(val type: ExerciseType, val level: Int, val seconds: Int, val label: LocalizedText) {
    CHOOSE(ExerciseType.MULTIPLE_CHOICE, 1, 20, LocalizedText("Meaning", "Значение")),
    GAP(ExerciseType.SHORT_ANSWER, 1, 30, LocalizedText("Grammar", "Грамматика")),
    READ(ExerciseType.MULTIPLE_CHOICE, 1, 50, LocalizedText("Read", "Чтение")),
    LISTEN(ExerciseType.MULTIPLE_CHOICE, 2, 50, LocalizedText("Listen", "Аудирование")),
    REPAIR(ExerciseType.SHORT_ANSWER, 2, 35, LocalizedText("Edit", "Исправление")),
    REPLY(ExerciseType.MULTIPLE_CHOICE, 2, 25, LocalizedText("Conversation", "Разговор")),
    TRANSFER(ExerciseType.MULTIPLE_CHOICE, 3, 35, LocalizedText("New situation", "Новая ситуация")),
    RECALL(ExerciseType.SHORT_ANSWER, 3, 45, LocalizedText("From memory", "По памяти")),
    WRITE(ExerciseType.WRITING, 2, 80, LocalizedText("Write", "Письмо")),
    SPEAK(ExerciseType.SPEAKING, 2, 70, LocalizedText("Speak", "Устная речь"));

    val open get() = this == WRITE || this == SPEAK
    val key get() = name.lowercase()
}

@Serializable
internal data class RoamTask(
    val kind: String,
    val prompt: String,
    val why: LocalizedText,
    val hint: LocalizedText,
    val text: String? = null,
    val options: List<String> = emptyList(),
    val key: String? = null,
    val also: List<String> = emptyList(),
    val sample: String? = null,
    val checks: List<LocalizedText> = emptyList(),
)

@Serializable
internal data class SceneSource(
    val id: String,
    val title: LocalizedText,
    val goal: LocalizedText,
    val phrase: String,
    val notice: LocalizedText,
    val example: String,
    val insight: LocalizedText,
    val tasks: List<RoamTask>,
)

data class Scene(
    val id: String,
    val district: District,
    val number: Int,
    val phrase: String,
    val skill: Skill,
    val lesson: Lesson,
    val tasks: Map<RoamKind, Exercise>,
) {
    val skillId get() = skill.id
    val title get() = skill.title
    val goal get() = skill.description
}

/** The book has its own immutable version and namespace. Exam package imports cannot replace it. */
class RoamBook internal constructor(val scenes: List<Scene>) {
    val bySkill = scenes.associateBy { it.skillId }
    val byDistrict = scenes.groupBy { it.district }
    val kinds = scenes.flatMap { scene -> scene.tasks.map { (kind, item) -> item.id to kind } }.toMap()
    val pack = ContentPack(
        schemaVersion = ContentPackCodec.SCHEMA_VERSION, id = "port-linden", version = 1,
        title = LocalizedText("Port Linden", "Порт-Линден"),
        skills = scenes.map { it.skill }, lessons = scenes.map { it.lesson },
        exercises = scenes.flatMap { it.tasks.values },
    ).also(ContentPackCodec::validate)
}

internal fun SceneSource.toScene(district: District, number: Int, clip: VoiceNote): Scene {
    require(id.startsWith("${district.key}-") && id.matches(Regex("[a-z]+(?:-[a-z0-9]+)+")))
    require(tasks.map { it.kind } == RoamKind.entries.map { it.key }) { "Unexpected activities in $id" }
    val skillId = "roam.$id"
    val skill = Skill(skillId, LearningMode.FREE_ROAM, title, district.key, goal)
    val lesson = Lesson("lesson.$skillId", skillId, title, notice,
        LocalizedText("$example\n\n${insight.en}", "$example\n\n${insight.ru}"), estimatedMinutes = 1)
    val items = tasks.associate { task ->
        val kind = RoamKind.valueOf(task.kind.uppercase())
        val identity = "$skillId.${task.kind}"
        val audio = kind == RoamKind.LISTEN
        if (audio) {
            require(clip.id == id && clip.durationMs > 0)
            require(sha256(requireNotNull(task.text).encodeToByteArray()) == clip.textSha256) { "Outdated voice note for $id" }
        }
        // Each prompt is a different situation with its own evidence. Open work has no answer key.
        kind to Exercise(
            id = identity, version = 1, exam = skill.exam, skillId = skillId, difficulty = kind.level,
            split = ContentSplit.PRACTICE, familyId = identity, type = kind.type,
            prompt = task.prompt, passage = task.text?.takeIf { !audio }, options = task.options,
            acceptedAnswers = listOfNotNull(task.key) + task.also, hints = listOf(task.hint),
            explanation = task.why, expectedSeconds = kind.seconds,
            author = "StylishSAT · Port Linden · v1", sampleAnswer = task.sample, criteria = task.checks,
            taskChecklist = if (kind == RoamKind.WRITE) task.checks.mapIndexed { index, text ->
                TaskCheck("$identity.$index", CheckKind.TASK_PART, text)
            } else emptyList(),
            audioAssetPath = if (audio) clip.path else null,
            transcript = if (audio) task.text else null,
            transcriptSegments = if (audio) listOf(TranscriptSegment(0, clip.durationMs, requireNotNull(task.text))) else emptyList(),
        )
    }
    return Scene(id, district, number, phrase, skill, lesson, items)
}
