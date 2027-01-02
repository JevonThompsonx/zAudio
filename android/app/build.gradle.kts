import java.io.File
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.detekt)
}

// CI passes -PrequireTagVersion=true so a release can never ship as the default
// version: the phone would refuse it as a downgrade, or never see an update.
if (providers.gradleProperty("requireTagVersion").orNull == "true") {
    listOf("VERSION_NAME", "VERSION_CODE").forEach { name ->
        require(!System.getenv(name).isNullOrBlank()) { "$name must be set when requireTagVersion is true" }
    }
    require(System.getenv("VERSION_CODE").toIntOrNull() != null) {
        "VERSION_CODE must be an integer"
    }
}

// Release signing comes from environment variables or a properties file named
// by ANDROID_KEYSTORE_PROPS, or key.properties beside the Gradle wrapper.
// Secrets never belong in this file or in version control. Debug builds need no keystore.
val keystoreEnvPath: String? = System.getenv("ANDROID_KEYSTORE_PATH")
val keystoreFilename: String? = System.getenv("ANDROID_KEYSTORE_PROPS")
val keystorePropsFile: File? =
    when {
        keystoreFilename != null -> rootProject.file(keystoreFilename)
        rootProject.file("key.properties").exists() -> rootProject.file("key.properties")
        else -> null
    }
val keystoreProps =
    Properties().apply {
        if (keystorePropsFile?.isFile == true) {
            keystorePropsFile.inputStream().use { load(it) }
        }
    }
val keystorePath: String? =
    keystoreEnvPath
        ?: keystoreProps.getProperty("storeFile")?.takeIf { it.isNotBlank() }?.let { raw ->
            val file = File(raw)
            if (file.isAbsolute) file.absolutePath else rootProject.file(raw).absolutePath
        }

android {
    namespace = "com.jsquared.zaudio"
    compileSdk = 37
    // Compose 1.13 (BOM 2026.12.00) requires the API 37.1 minor release.
    compileSdkMinor = 1

    defaultConfig {
        applicationId = "com.jsquared.zaudio"
        minSdk = 33
        targetSdk = 37
        versionCode = System.getenv("VERSION_CODE")?.toIntOrNull() ?: 400
        versionName = System.getenv("VERSION_NAME") ?: "0.4.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword =
                    System.getenv("ANDROID_KEYSTORE_PASSWORD")
                        ?: keystoreProps.getProperty("storePassword")
                keyAlias =
                    System.getenv("ANDROID_KEY_ALIAS")
                        ?: keystoreProps.getProperty("keyAlias")
                keyPassword =
                    System.getenv("ANDROID_KEY_PASSWORD")
                        ?: keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.findByName("release")
            ndk {
                abiFilters += "arm64-v8a"
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        // Robolectric draws the real icons and themes: https://robolectric.org/getting-started/
        unitTests.isIncludeAndroidResources = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

// Robolectric fetches its Android jar with its own downloader, outside Gradle's
// cache. Gradle fetches the jar instead, caches it, and Robolectric runs offline.
// A new @Config(sdk = ...) or Robolectric version needs its jar added here.
// https://robolectric.org/configuring/
val robolectricAndroid = configurations.create("robolectricAndroid") { isTransitive = false }
dependencies {
    "robolectricAndroid"("org.robolectric:android-all-instrumented:16-robolectric-13921718-2-i7")
}
val robolectricDir = file("build/robolectric")
val robolectricJars =
    tasks.register<Sync>("robolectricJars") {
        from(robolectricAndroid)
        into(robolectricDir)
    }
tasks.withType<Test>().configureEach {
    dependsOn(robolectricJars)
    systemProperty("robolectric.offline", "true")
    systemProperty("robolectric.dependency.dir", robolectricDir.path)
}

dependencies {
    constraints {
        implementation("androidx.fragment:fragment:1.8.9") {
            because("a library brings an old version that breaks permission answers")
        }
    }
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.media3.datasource.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.litertlm.android)
    implementation(libs.okhttp)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.espresso.core)
}
