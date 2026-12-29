package com.tomilov.stylishsat.update

import com.tomilov.stylishsat.BuildConfig
import com.tomilov.stylishsat.ai.ModelSpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The project's public page. Updates come from its releases and from nowhere else. */
internal const val REPOSITORY = "https://github.com/4wl2d/stylishSAT"

/** A release with the APK of this edition. Its address is built from the version alone, so provenance.json cannot lead the download elsewhere. */
data class AppRelease(val versionName: String, val versionCode: Long, val minSdk: Int, internal val file: ModelSpec) {
    internal companion object {
        /** GitHub leaves drafts and prereleases out of "latest". */
        const val LATEST = "$REPOSITORY/releases/latest/download/provenance.json"
        private const val LARGEST = 1_000_000_000L
        private val version = Regex("""\d{1,6}\.\d{1,6}\.\d{1,6}(-[0-9A-Za-z.-]{1,40})?""")
        private val json = Json { ignoreUnknownKeys = true }

        @Serializable private class Apk(val apk: String, val bytes: Long, val sha256: String)
        /** The part of provenance.json that the app reads. Files published before [minSdk] and [fdroid] were added name neither. */
        @Serializable private class Provenance(val versionName: String, val versionCode: Long, val apk: String, val bytes: Long, val sha256: String,
            val minSdk: Int = 0, val fdroid: Apk? = null)

        /** Null for anything that does not describe a release of this project with an APK of this [edition]. */
        fun parse(text: String, edition: String = BuildConfig.EDITION): AppRelease? = runCatching {
            val found = json.decodeFromString<Provenance>(text)
            val name = found.versionName
            require(name.matches(version) && found.versionCode > 0)
            val file = if (edition == "fdroid") found.fdroid!! else Apk(found.apk, found.bytes, found.sha256)
            require(file.apk == (if (edition == "fdroid") "stylishsat-$name-fdroid.apk" else "stylishsat-$name.apk") && file.bytes <= LARGEST)
            AppRelease(name, found.versionCode, found.minSdk,
                ModelSpec("app", "StylishSAT $name", file.apk, "$REPOSITORY/releases/download/v$name/${file.apk}", file.bytes, file.sha256))
        }.getOrNull()
    }
}
