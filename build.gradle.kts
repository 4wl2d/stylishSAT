buildscript {
    dependencies {
        // AGP pulls in older transitive versions with published advisories.
        libs.bundles.build.security.get().forEach { constraints.add("classpath", it) }
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
}

// Android Lint and KSP resolve their own tool classpaths, outside the plugin classpath above.
subprojects {
    configurations.matching { it.name == "androidLintTool" || it.name.endsWith("kspClasspath") || it.name.endsWith("KotlinProcessorClasspath") }.configureEach {
        val tool = name
        rootProject.libs.bundles.build.security.get().forEach { project.dependencies.constraints.add(tool, it) }
    }
}
