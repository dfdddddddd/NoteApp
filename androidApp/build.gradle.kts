import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.compose.multiplatform)
}

/**
 * The key releases are signed with. It is nobody's but the publisher's, so it is not in the repository:
 * `config/signing.properties` says where it is, see docs/RELEASE.md. Without it a release comes out unsigned.
 */
val signing = Properties().apply { rootProject.file("config/signing.properties").takeIf { it.exists() }?.inputStream()?.use(::load) }

android {
    namespace = "com.example.noteapp"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.example.noteapp"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 36
        // Must equal AppInfo.VERSION; VersionTest asserts it.
        versionName = "0.13.0-m14"
        // What it is called under its icon. Not a test build's name, which can be beside the real one.
        manifestPlaceholders["appLabel"] = "@string/app_name"
        // Each variant puts its own over this, below; the tests' manifest is merged from here.
        manifestPlaceholders["appAuthRedirectScheme"] = "com.example.noteapp"

        // What Microsoft knows the app by. Not in the repository; without it OneDrive is not offered.
        // `onedrive.clientId=...` in config/app-config.properties; see docs/SYNC-SETUP.md.
        val local = Properties().apply { rootProject.file("config/app-config.properties").takeIf { it.exists() }?.inputStream()?.use(::load) }
        buildConfigField("String", "ONEDRIVE_CLIENT_ID", "\"${local.getProperty("onedrive.clientId", "").trim()}\"")
    }

    buildFeatures {
        // For VersionTest, which checks versionName against AppInfo.VERSION.
        buildConfig = true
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

    // The language is chosen in the app too, so every one has to be there: Play would leave out the ones
    // the device is not set to.
    bundle { language { enableSplit = false } }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            manifestPlaceholders["appLabel"] = "NoteApp test"
            isMinifyEnabled = false
        }
        /**
         * What goes on a tablet to be used: the debug app without the debugger.
         *
         * Android runs a debuggable app mostly interpreted and ignores its compiled code, and
         * Compose is several times slower that way - which the pen feels. Same application id and
         * same signature as `debug`, so either installs over the other and keeps the notes.
         */
        create("tablet") {
            initWith(getByName("release"))
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-tablet"
            manifestPlaceholders["appLabel"] = "NoteApp test"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.findByName("release")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}")
    }

    testOptions {
        unitTests {
            // Robolectric needs the merged resources and manifest to stand up an Android runtime
            // on the JVM. Without this the tests compile and then fail at startup.
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
        }
    }
}

// The address the browser comes back to after signing in to OneDrive: the application id's own.
androidComponents.onVariants { variant ->
    variant.manifestPlaceholders.put("appAuthRedirectScheme", variant.applicationId)
}

/** Puts the runtime jar where Robolectric's offline mode looks for it. */
val stageAndroidRuntimeForTests by tasks.registering(Sync::class) {
    from(androidRuntimeForTests)
    into(layout.buildDirectory.dir("robolectric-runtime"))
}

// The desktop's tests have no Android in them.
tasks.withType<Test>().matching { it.name != "desktopTest" }.configureEach {
    dependsOn(stageAndroidRuntimeForTests)
    systemProperty("robolectric.offline", "true")
    systemProperty(
        "robolectric.dependency.dir",
        layout.buildDirectory.dir("robolectric-runtime").get().asFile.absolutePath,
    )
}

/**
 * Holds Robolectric's instrumented Android runtime jar.
 *
 * Robolectric normally downloads this itself, from inside the test JVM, the first time a test
 * runs. That needs network access at test time and silently defeats an offline or sandboxed
 * build, so the jar is resolved by Gradle like any other dependency and handed to Robolectric
 * through its offline mode instead.
 */
val androidRuntimeForTests: Configuration by configurations.creating

dependencies { androidRuntimeForTests(libs.robolectric.android.all) }

/** `-Pnoteapp.forWindows=true` puts together what runs on Windows, on any system. For scripts/windows-zip.sh. */
val forWindows = providers.gradleProperty("noteapp.forWindows").orNull.toBoolean()

/**
 * What Google and Microsoft know the computer app by, from config/app-config.properties. Without it the person
 * can still put it beside the app's settings: see docs/SYNC-SETUP.md. Nothing else of that file goes along.
 */
val registrationsForDesktop by tasks.registering {
    val source = rootProject.file("config/app-config.properties")
    val folder = layout.buildDirectory.dir("registrations")
    inputs.files(source).optional()
    outputs.dir(folder)
    doLast {
        val all = Properties().apply { if (source.exists()) source.inputStream().use(::load) }
        val lines = listOf("onedrive.clientId", "google.desktop.clientId", "google.desktop.clientSecret").mapNotNull { name -> all.getProperty(name)?.trim()?.takeIf { it.isNotEmpty() }?.let { "$name=$it" } }
        folder.get().file("registrations.properties").asFile.writeText(lines.joinToString("\n"))
    }
}

/**
 * One app for every platform. `commonMain` is what they share: the screens, the editor, the texts.
 * `androidMain` and `desktopMain` hold what each system does its own way - its windows, pens, files and PDFs.
 */
kotlin {
    androidTarget { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }
    jvm("desktop") { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

    // Compiles anywhere; what is made of it for Xcode, and the app, only on a Mac: see gradle.properties and iosApp.
    if (providers.gradleProperty("noteapp.enableIosTargets").orNull.toBoolean()) {
        for (target in listOf(iosArm64(), iosSimulatorArm64())) target.binaries.framework {
            baseName = "NoteAppKit"
            // Part of the app itself, so there is nothing to sign apart from it, and it starts faster.
            isStatic = true
            binaryOption("bundleId", "com.example.noteapp.kit")
            // GitHub's Mac has 7 GB: working out for the whole app at once which function each call ends in did not
            // finish on it in 45 minutes. Without that the app is the same and calls through interfaces are a little slower.
            if (providers.gradleProperty("noteapp.smallMac").orNull.toBoolean()) freeCompilerArgs += "-Xdisable-phases=DevirtualizationAnalysis"
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(project(":core"))
            implementation(libs.compose.multiplatform.runtime)
            implementation(libs.compose.multiplatform.foundation)
            implementation(libs.compose.multiplatform.ui)
            implementation(libs.compose.multiplatform.material3)
            implementation(libs.compose.multiplatform.resources)
            implementation(libs.jetbrains.lifecycle.viewmodel.compose)
            implementation(libs.jetbrains.lifecycle.runtime.compose)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.koin.core)
        }
        // What Android and the desktop have alike, for both run on Java.
        val jvmSharedMain by creating {
            dependsOn(commonMain.get())
            dependencies {
                implementation(libs.ktor.client.okhttp)
                // Makes the QR code of an invitation.
                implementation(libs.zxing.core)
            }
        }
        androidMain.get().dependsOn(jvmSharedMain)
        androidMain.dependencies {
            implementation(libs.androidx.core.ktx)
            implementation(libs.androidx.activity.compose)
            implementation(libs.androidx.lifecycle.runtime.ktx)
            implementation(libs.androidx.lifecycle.viewmodel.compose)
            implementation(libs.androidx.graphics.core)
            implementation(libs.mlkit.digital.ink)
            implementation(libs.ktor.client.okhttp)
            implementation(libs.androidx.work)
            implementation(libs.play.services.auth)
            implementation(libs.kotlinx.coroutines.play.services)
            implementation(libs.appauth)
            implementation(project(":watchLink"))
            // The meeting place for writing together, on this device.
            implementation(project(":server"))
            implementation(libs.play.services.wearable)
            implementation(libs.play.services.code.scanner)
            // Only to lay a note's marks over the original pages of an annotated PDF it was made from. Its
            // BouncyCastle dependency (about 11 MB) exists to open *encrypted* PDFs, which this app cannot
            // open to begin with - Android's PdfRenderer refuses them, so one never reaches a note.
            implementation(libs.pdfbox.android.get().toString()) { exclude(group = "org.bouncycastle") }

            implementation(project.dependencies.platform(libs.compose.bom))
            implementation(libs.compose.ui)
            implementation(libs.compose.ui.graphics)
            implementation(libs.compose.ui.tooling.preview)
            implementation(libs.compose.material3)

            implementation(libs.koin.android)
            implementation(libs.koin.androidx.compose)
            implementation(libs.sqldelight.android.driver)
        }
        // Robolectric provides real android.* classes on the JVM, and the Compose tests run the real
        // screens on it: there is no device here.
        androidUnitTest.dependencies {
            implementation(libs.junit)
            implementation(kotlin("test"))
            implementation(libs.robolectric)
            implementation(libs.accessibility.test.framework)
            implementation(project.dependencies.platform(libs.compose.bom))
            implementation(libs.compose.ui.test.junit4)
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.okio.fakefilesystem)
            implementation(libs.androidx.work.testing)
        }
        // Skia draws everywhere but on Android, so the desktop and the iPad share all of that.
        val skikoMain by creating {
            dependsOn(commonMain.get())
            dependencies { implementation(libs.kotlinx.serialization.json) }
        }
        val desktopMain by getting {
            // The maths model, which Android keeps among its assets.
            resources.srcDir("src/androidMain/assets")
            resources.srcDir(registrationsForDesktop)
            dependsOn(skikoMain)
            dependsOn(jvmSharedMain)
            dependencies {
                // Drawing is done by a library of its own for each system: see `stageDesktopJars`.
                implementation(if (forWindows) compose.desktop.windows_x64 else compose.desktop.currentOs)
                implementation(libs.kotlinx.coroutines.swing)
                implementation(libs.ktor.client.okhttp)
                // The meeting place for writing together, for whoever wants this computer to be it.
                implementation(project(":server"))
                implementation(libs.sqldelight.sqlite.driver)
                implementation(libs.kotlinx.serialization.json)
                // Windows keeps what lets the app into the person's cloud.
                implementation(libs.jna.platform)
                implementation(libs.pdfbox)
                // Scanned PDFs are often kept in this format.
                implementation(libs.pdfbox.jbig2)
            }
        }
        if (providers.gradleProperty("noteapp.enableIosTargets").orNull.toBoolean()) {
            val iosMain by creating {
                dependsOn(skikoMain)
                dependencies {
                    implementation(libs.ktor.client.darwin)
                    implementation(libs.sqldelight.native.driver)
                    implementation(libs.kotlinx.serialization.json)
                }
            }
            getByName("iosArm64Main").dependsOn(iosMain)
            getByName("iosSimulatorArm64Main").dependsOn(iosMain)
            val iosTest by creating { dependencies { implementation(kotlin("test")) } }
            getByName("iosArm64Test").dependsOn(iosTest)
            getByName("iosSimulatorArm64Test").dependsOn(iosTest)
        }
        val desktopTest by getting {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.kotlinx.coroutines.test)
                implementation(libs.ktor.client.mock)
            }
        }
    }
}

dependencies {
    debugImplementation(platform(libs.compose.bom))
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)
}

compose.resources { packageOfResClass = "com.example.noteapp.resources" }

compose.desktop {
    application {
        mainClass = "com.example.noteapp.MainKt"
        nativeDistributions {
            targetFormats(org.jetbrains.compose.desktop.application.dsl.TargetFormat.Deb, org.jetbrains.compose.desktop.application.dsl.TargetFormat.Msi)
            packageName = "NoteApp"
            packageVersion = "0.13.0"
            description = "Handwritten notes"
            vendor = "NoteApp"
            // The parts of Java it needs, by `suggestRuntimeModules`, and what that cannot see: secure
            // connections, and the dates and names of languages other than English.
            // One that is missing shows only when it is called: see docs/milestones/M12-desktop.md.
            modules("java.instrument", "java.sql", "jdk.management", "jdk.unsupported", "jdk.crypto.ec", "jdk.localedata", "jdk.httpserver")
            // Random numbers and certificates from Windows itself. Only a JDK for Windows has it.
            if (System.getProperty("os.name").startsWith("Windows")) modules("jdk.crypto.mscapi")
            linux { menuGroup = "Office" }
            windows {
                menu = true
                shortcut = true
                perUserInstall = true
                // By this Windows knows that a newer version replaces the older one. Never change it.
                upgradeUuid = "8cb4c323-125d-4f3b-a804-fa50863d8764"
            }
        }
        buildTypes.release.proguard.isEnabled = false
    }
}

/** Every jar the desktop app is made of, in one folder. */
tasks.register<Sync>("stageDesktopJars") {
    from(tasks.named("desktopJar"))
    from(configurations.named("desktopRuntimeClasspath")) {
        // Google's and JetBrains' Compose have jars of the same name. The folder is named by what is in the jar.
        eachFile { name = "${file.parentFile.name.take(8)}-$name" }
    }
    into(layout.buildDirectory.dir("desktop-jars"))
}

// On GitHub's Mac the log is all there is to see: why a test failed belongs in it.
tasks.withType<org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeTest>().configureEach {
    testLogging {
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showStandardStreams = true
    }
}
