// AGP 9 has built-in Kotlin: do NOT apply org.jetbrains.kotlin.android.
// Declaring the Compose compiler plugin here also aligns the Kotlin version.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ktlint) apply false
    alias(libs.plugins.detekt) apply false
}

// detekt picks up config/detekt/detekt.yml by itself; it holds only the
// differences, so the default rules have to stay on underneath it.
subprojects {
    plugins.withId("io.gitlab.arturbosch.detekt") {
        extensions.configure<io.gitlab.arturbosch.detekt.extensions.DetektExtension> {
            buildUponDefaultConfig = true
        }
    }
}
