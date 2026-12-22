package com.tomilov.stylishsat.ai

import android.content.Context
import android.content.Intent
import com.tomilov.stylishsat.domain.Exercise
import com.tomilov.stylishsat.domain.Language
import com.tomilov.stylishsat.ui.components.copyText
import com.tomilov.stylishsat.ui.screens.label

/** Preview is returned before any outbound action. Copy/share are explicit user actions only. */
object ChatGptHandoff {
    /**
     * [exercise] adds the script of an answered Listening task. The local model's request leaves it out to fit its limits; a chat
     * has room for it, and without it the question can only be explained from one quoted line.
     */
    fun preview(request: TutorRequest, exercise: Exercise? = null): String = buildString {
        append(TutorPromptBuilder.system(request).removeSuffix("Stay concise (at most 512 tokens).").trimEnd())
        append(" Provide a detailed explanation, specific examples and a short next-practice checklist.")
        append("\n\nThis is practice feedback requested by the learner.\n\n")
        append(TutorPromptBuilder.core(request))
        request.excerpts.forEach { append("\n\nSOURCE ${it.sourceId}:\n${it.text}") }
        exercise?.transcript?.takeIf { script -> request.excerpts.none { it.text == script } }?.let { append("\n\nSOURCE ${exercise.sourceId}/transcript:\n$it") }
    }

    /** The text holds the learner's own answer. Returns true when the app has to confirm the copy itself. */
    fun copy(context: Context, text: String): Boolean = copyText(context, "StylishSAT: ChatGPT prompt", text, sensitive = true)

    fun share(context: Context, text: String, language: Language) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            putExtra(Intent.EXTRA_SUBJECT, language.label("StylishSAT practice feedback", "StylishSAT: разбор ответа"))
        }
        context.startActivity(Intent.createChooser(intent, language.label("Share your practice prompt", "Поделиться запросом")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
