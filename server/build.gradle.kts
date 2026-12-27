import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// The meeting place for writing together (milestone 13): a program of its own, and part of the computers' app.
plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

application {
    applicationName = "noteapp-server"
    mainClass.set("com.example.noteapp.server.MainKt")
}

dependencies {
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.ktor.server.cio)
    implementation(libs.ktor.server.websockets)
    testImplementation(project(":core"))
    testImplementation(libs.ktor.client.okhttp)
    testImplementation(kotlin("test"))
    testImplementation(libs.kotlinx.coroutines.test)
}
