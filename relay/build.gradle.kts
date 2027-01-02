import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// The meeting place for writing together, for every app that can be one. Module `server` is the program around it.
plugins { alias(libs.plugins.kotlin.multiplatform) }

kotlin {
    jvm { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }
    val isForApple = providers.gradleProperty("noteapp.enableIosTargets").orNull.toBoolean()
    if (isForApple) { iosArm64(); iosSimulatorArm64() }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.ktor.server.cio)
            implementation(libs.ktor.server.websockets)
            implementation(libs.okio)
        }
        if (isForApple) {
            val iosMain by creating { dependsOn(commonMain.get()) }
            val iosTest by creating { dependsOn(commonTest.get()) }
            for (target in listOf("iosArm64", "iosSimulatorArm64")) {
                getByName("${target}Main").dependsOn(iosMain)
                getByName("${target}Test").dependsOn(iosTest)
            }
            iosTest.dependencies {
                implementation(kotlin("test"))
                implementation(libs.ktor.client.darwin)
            }
        }
    }
}

// On GitHub's Mac the log is all there is to see: why a test failed belongs in it.
tasks.withType<org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeTest>().configureEach {
    testLogging {
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showStandardStreams = true
    }
}
