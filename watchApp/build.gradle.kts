import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Notes on a watch (milestone 14c): Wear OS 3 and later, which is Galaxy Watch 4 and newer.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose.compiler)
}

/** The same key as the phone app's: see docs/RELEASE.md. Without it the watch would get nothing from the phone. */
val signing = Properties().apply { rootProject.file("config/signing.properties").takeIf { it.exists() }?.inputStream()?.use(::load) }

android {
    namespace = "com.example.noteapp.watch"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        // The phone app's, to the letter: the system passes notes only between two apps of one id. SameAppTest asserts it.
        applicationId = "com.example.noteapp"
        minSdk = 30
        // From 36 on the system does the swipe back by itself, over a page that is being dragged. Not tried yet.
        targetSdk = 35
        // Google Play takes no number twice for one id, so the watch counts from a million.
        versionCode = 1_000_004
        versionName = "0.15.0-m14"
        manifestPlaceholders["appLabel"] = "@string/app_name"
    }

    signingConfigs {
        if (signing.isNotEmpty()) create("release") {
            fun of(name: String) = requireNotNull(signing.getProperty(name)?.takeIf { it.isNotBlank() }) { "config/signing.properties has no $name" }
            storeFile = rootProject.file(of("storeFile"))
            storePassword = of("storePassword")
            keyAlias = of("keyAlias")
            keyPassword = of("keyPassword")
        }
    }

    // As in the phone app: each goes with the phone's of the same name.
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            manifestPlaceholders["appLabel"] = "NoteApp test"
        }
        create("tablet") {
            initWith(getByName("release"))
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-tablet"
            manifestPlaceholders["appLabel"] = "NoteApp test"
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            matchingFallbacks += "release"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.findByName("release")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging { resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}") }

    testOptions { unitTests { isIncludeAndroidResources = true; isReturnDefaultValues = true } }
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

/** Robolectric's Android, resolved by Gradle: see androidApp/build.gradle.kts. */
val androidRuntimeForTests: Configuration by configurations.creating

val stageAndroidRuntimeForTests by tasks.registering(Sync::class) {
    from(androidRuntimeForTests)
    into(layout.buildDirectory.dir("robolectric-runtime"))
}

tasks.withType<Test>().configureEach {
    dependsOn(stageAndroidRuntimeForTests)
    systemProperty("robolectric.offline", "true")
    systemProperty("robolectric.dependency.dir", layout.buildDirectory.dir("robolectric-runtime").get().asFile.absolutePath)
}

dependencies {
    androidRuntimeForTests(libs.robolectric.android.all)

    implementation(project(":watchLink"))
    implementation(libs.play.services.wearable)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.wear.compose.foundation)
    implementation(libs.wear.compose.material3)

    testImplementation(kotlin("test"))
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.kotlinx.coroutines.test)
    debugImplementation(platform(libs.compose.bom))
    debugImplementation(libs.compose.ui.test.manifest)
}
