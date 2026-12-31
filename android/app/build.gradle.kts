import com.android.build.api.variant.FilterConfiguration.FilterType
import com.android.build.gradle.internal.api.ApkVariantOutputImpl
import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
    // The Flutter Gradle Plugin must be applied after the Android plugin.
    id("dev.flutter.flutter-gradle-plugin")
}

// A release build passes -PrequireTagVersion=true so it can never ship with
// the version that happens to be in the tree.
if (providers.gradleProperty("requireTagVersion").orNull == "true") {
    listOf("VERSION_NAME", "VERSION_CODE").forEach { name ->
        require(!System.getenv(name).isNullOrBlank()) { "$name must be set when requireTagVersion is true" }
    }
}

val keystoreProperties = Properties()
val keystorePropertiesFile = rootProject.file("key.properties")
if (keystorePropertiesFile.exists()) {
    keystoreProperties.load(FileInputStream(keystorePropertiesFile))
}

android {
    namespace = "com.jsquared.zaudio"
    compileSdk = 37
    ndkVersion = flutter.ndkVersion

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    defaultConfig {
        applicationId = "com.jsquared.zaudio"
        minSdk = 24
        targetSdk = 37
        versionCode = flutter.versionCode
        versionName = flutter.versionName
        multiDexEnabled = true
    }

    signingConfigs {
        create("release") {
            keyAlias = keystoreProperties["keyAlias"] as String?
            keyPassword = keystoreProperties["keyPassword"] as String?
            storePassword = keystoreProperties["storePassword"] as String?
            val keystorePath = keystoreProperties["storeFile"] as String?
            storeFile = keystorePath?.let { file(it) }
        }
    }

    buildTypes {
        release {
            optimization {
                enable = true
            }
            signingConfig = when {
                System.getenv("KEY_ALIAS") != null -> signingConfigs.getByName("release")
                keystorePropertiesFile.exists() -> signingConfigs.getByName("release")
                else -> {
                    println("WARNING: No signing credentials found. Building unsigned apk")
                    null
                }
            }
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = " (Debug)"
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    val abiCodes = mapOf("armeabi-v7a" to 1, "arm64-v8a" to 2, "x86_64" to 3)
    applicationVariants.configureEach {
        val variant = this
        variant.outputs.forEach { output ->
            val abiVersionCode =
                abiCodes[output.filters.find { it.filterType == FilterType.ABI.name }?.identifier]
            if (abiVersionCode != null) {
                (output as ApkVariantOutputImpl).versionCodeOverride =
                    variant.versionCode * 10 + abiVersionCode
            }
        }
    }
}

// Flutter only leaves out its own libraries for other processors. Those of
// plugins would let the app install on a phone where it cannot start.
androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        listOf("armeabi-v7a", "x86", "x86_64").forEach {
            variant.packaging.jniLibs.excludes.add("lib/$it/**")
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21
    }
}

flutter {
    source = "../.."
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    implementation("androidx.media:media:1.8.0")
    // Runs a small language model on the phone: https://ai.google.dev/edge/litert-lm/android
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.20.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
}
