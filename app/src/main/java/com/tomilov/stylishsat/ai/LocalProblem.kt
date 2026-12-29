package com.tomilov.stylishsat.ai

import com.tomilov.stylishsat.domain.LocalizedText

/** Why optional on-device processing did not finish. Screens show [text]; technical messages stay in logs and test reports. */
enum class LocalProblem(val text: LocalizedText) {
    UNSUPPORTED_DEVICE(LocalizedText("Local AI needs a device with ARM64 and 8 GB+ RAM. Everything else works here.",
        "Для локального ИИ нужно устройство с ARM64 и 8+ ГБ RAM. Всё остальное здесь работает.")),
    NOT_INCLUDED(LocalizedText("The F-Droid version has no local AI feedback. Use the prepared explanation or ChatGPT.",
        "В версии из F-Droid нет разбора с локальным ИИ. Используйте готовый разбор или ChatGPT.")),
    MODEL_MISSING(LocalizedText("The model is not downloaded yet. You can get it in Settings.",
        "Модель ещё не скачана. Её можно загрузить в настройках.")),
    LOW_MEMORY(LocalizedText("Not enough free memory. Close other apps and try again.",
        "Не хватает свободной памяти. Закройте другие приложения и попробуйте ещё раз.")),
    TOO_LONG(LocalizedText("Your complete answer exceeds the local context budget. Edit it or use the ChatGPT preview; nothing was silently cut.",
        "Полный ответ превышает локальный контекст. Сократите его сами или откройте запрос для ChatGPT. Скрытой обрезки нет.")),
    NO_OUTPUT(LocalizedText("The model returned no text. Your answer is saved. Try again.",
        "Модель не вернула текст. Ваш ответ сохранён. Попробуйте ещё раз.")),
    NO_SPEECH(LocalizedText("No speech recognised. Replay the take or record again.",
        "Речь не распознана. Прослушайте запись или запишите ещё раз.")),
    FAILED(LocalizedText("Local processing did not finish. Your answer is saved. Try again.",
        "Локальная обработка не завершилась. Ваш ответ сохранён. Попробуйте ещё раз.")),
}

class LocalRuntimeException(val problem: LocalProblem, message: String) : IllegalStateException(message)

internal val Throwable.localProblem: LocalProblem get() = (this as? LocalRuntimeException)?.problem ?: LocalProblem.FAILED
