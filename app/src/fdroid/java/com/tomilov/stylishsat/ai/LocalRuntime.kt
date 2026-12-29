package com.tomilov.stylishsat.ai

import android.content.Context
import kotlinx.coroutines.flow.flowOf
import java.io.File

/** LiteRT-LM is published with parts that have no public source, so the F-Droid edition leaves the local tutor out. */
internal object LocalRuntime {
    const val INCLUDED = false

    @Suppress("UNUSED_PARAMETER")
    fun tutor(context: Context, downloads: ModelDownloadManager, acceleration: LocalAcceleration) = object : TutorEngine {
        override fun explain(request: TutorRequest) = flowOf(TutorEvent.Unavailable("This edition has no local tutor.", LocalProblem.NOT_INCLUDED))
    }

    @Suppress("UNUSED_PARAMETER")
    fun warmUpGpu(model: File, cache: File): Unit = error("This edition has no local tutor.")
}
