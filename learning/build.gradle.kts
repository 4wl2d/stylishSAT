plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
}

dependencies {
    implementation(libs.serialization.json)
    testImplementation(libs.junit)
}

// Exercise the exact bundled content and preserved fixtures without packaging them in this JVM library.
tasks.test {
    workingDir = rootDir
    inputs.dir(rootProject.file("app/src/main/assets/content"))
    inputs.file(rootProject.file("app/src/main/assets/curriculum-v1.json"))
    inputs.dir(rootProject.file("app/src/main/assets/roam"))
    inputs.dir(rootProject.file("app/src/main/assets/audio/roam"))
    inputs.dir(rootProject.file("app/src/main/assets/lesson_checks"))
    inputs.dir(rootProject.file("docs/content"))
}
