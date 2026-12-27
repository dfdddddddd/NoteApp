import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.sqldelight)
}

/**
 * The shared core. Everything in `commonMain` is pure Kotlin: the document model,
 * the .inknote file format, the library index, autosave and settings.
 *
 * There are deliberately **no** `expect`/`actual` declarations for platform services.
 * Clocks, filesystems and compression are injected as interfaces instead, which keeps
 * this module trivially testable (Okio's FakeFileSystem, a fake clock) and means the
 * iOS and Windows targets added in milestones 11-12 need no new core source sets.
 */
kotlin {
    androidTarget {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
    jvm {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }

    // Compiles anywhere, runs only on a Mac: see gradle.properties. Milestone 11.
    if (providers.gradleProperty("noteapp.enableIosTargets").orNull.toBoolean()) {
        iosArm64()
        iosSimulatorArm64()
        iosX64()
    }

    sourceSets {
        // Android and the JVM share a `java.util.zip` DEFLATE backend and a system clock. One
        // intermediate source set beats duplicating them, and milestone 12's desktop target
        // inherits both for free.
        val jvmSharedMain = create("jvmSharedMain") { dependsOn(commonMain.get()) }
        androidMain.get().dependsOn(jvmSharedMain)
        jvmMain.get().dependsOn(jvmSharedMain)

        if (providers.gradleProperty("noteapp.enableIosTargets").orNull.toBoolean()) {
            val iosMain by creating { dependsOn(commonMain.get()) }
            for (target in listOf("iosArm64", "iosSimulatorArm64", "iosX64")) getByName("${target}Main").dependsOn(iosMain)
            val iosTest by creating { dependsOn(commonTest.get()) }
            for (target in listOf("iosArm64", "iosSimulatorArm64", "iosX64")) getByName("${target}Test").dependsOn(iosTest)
        }

        commonMain.dependencies {
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.kotlinx.coroutines.core)
            api(libs.okio)
            api(libs.sqldelight.runtime)
            implementation(libs.sqldelight.coroutines)
            api(libs.koin.core)
            api(libs.ktor.client.core)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.okio.fakefilesystem)
            implementation(libs.kotlinx.coroutines.test)
        }
        androidMain.dependencies {
            implementation(libs.sqldelight.android.driver)
        }
        jvmMain.dependencies {
            implementation(libs.sqldelight.sqlite.driver)
        }
        jvmTest.dependencies {
            implementation(libs.sqldelight.sqlite.driver)
            implementation(libs.ktor.client.mock)
        }
    }
}

android {
    namespace = "com.example.noteapp.core"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

sqldelight {
    databases {
        create("LibraryDatabase") {
            packageName.set("com.example.noteapp.core.library.db")
        }
    }
}

/** What a trained network for handwritten maths is worth. See tools/maths-model/README.md. */
tasks.register<JavaExec>("mathReport") {
    group = "verification"
    description = "Tries out a network for handwritten maths: -Pmodel=, and -Pcheck= and -Psamples= if there are any"
    val tests = kotlin.jvm().compilations.getByName("test")
    classpath(tests.output.allOutputs, tests.runtimeDependencyFiles)
    mainClass.set("com.example.noteapp.core.math.reading.MathReportKt")
    // As the person gave them: from where they stand, not from this module.
    args(listOf("model", "check", "samples").map { name -> providers.gradleProperty(name).orNull?.let { rootProject.file(it).path }.orEmpty() })
}

// On GitHub's Mac the log is all there is to see: why a test failed belongs in it.
tasks.withType<org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeTest>().configureEach {
    testLogging {
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showStandardStreams = true
    }
}
