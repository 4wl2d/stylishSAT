import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val releaseVersion = Properties().apply {
    rootProject.file("version.properties").inputStream().use { load(it) }
}

// F-Droid accepts only libraries whose whole source is public. LiteRT-LM is published with parts that have none, so the
// F-Droid edition leaves the local tutor out: ./gradlew :app:assembleRelease -Pedition=fdroid
val edition = providers.gradleProperty("edition").getOrElse("github")
require(edition in setOf("github", "fdroid")) { "Unknown edition: $edition" }

android {
    ndkVersion = "28.2.13676358"
    namespace = "com.tomilov.stylishsat"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.tomilov.stylishsat"
        minSdk = 29
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        targetSdk = 37
        versionCode = releaseVersion.getProperty("versionCode").toInt()
        versionName = releaseVersion.getProperty("versionName")
        // Names the exact runtime in GPU readiness receipts and evaluation reports.
        buildConfigField("String", "LITERT_LM_VERSION", "\"${libs.versions.liteRtLm.get()}\"")
        // Signs the APKs on GitHub. A copy signed with another key is never offered an update from there.
        // The property lets a test build signed with a disposable key go through a whole update.
        val releaseCertificate = providers.gradleProperty("releaseCertificate").orElse("c51f1787d42609ce87844064db0dfd2fd4f7de21911b57510e841c8295e1f625")
        buildConfigField("String", "EDITION", "\"$edition\"")
        buildConfigField("String", "RELEASE_CERTIFICATE", "\"${releaseCertificate.get()}\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                enable = false
            }
            // provenance.json names the commit. In the APK it would make a build from an archive differ from one in a checkout.
            vcsInfo.include = false
        }
    }
    // The list of libraries is encrypted for Google Play, so nobody else could read or check it.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
    sourceSets {
        getByName("main").kotlin.directories += "src/$edition/java"
        // Benchmarks that call LiteRT-LM directly.
        if (edition == "github") getByName("androidTest").kotlin.directories += "src/androidTestGithub/java"
    }
    // Exercise the actual release binary with an independently signed test APK.
    testBuildType = providers.gradleProperty("testBuildType").orElse("debug").get()
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    androidResources {
        // Keep source WAV masters for reproducibility; package their compact Opus derivatives.
        ignoreAssetsPatterns += listOf("!.svn", "!.git", "!.ds_store", "!*.scc", ".*", "<dir>_*", "!CVS", "!thumbs.db", "!picasa.ini", "!*~", "<dir>expansion", "<dir>speaking_samples")
        noCompress += listOf("ogg", "wav")
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
}

dependencies {
    implementation(project(":learning"))
    implementation(project(":storage"))
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.serialization.json)
    implementation(libs.coroutines.android)
    if (edition == "github") implementation(libs.litert.lm) {
        // LiteRT-LM does not use this second LiteRT API, which would bring in proprietary Google Play libraries.
        exclude(group = "com.google.ai.edge.litert", module = "litert-api")
    }
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}

// Preserve the documented entry point, including tests now owned by the two libraries.
tasks.withType<Test>().configureEach {
    dependsOn(":learning:test", ":storage:$name")
    inputs.files(fileTree("src/main/assets") {
        include("content/**", "curriculum-v1.json", "lesson_checks/**", "roam/**", "audio/roam/**")
    })
}
