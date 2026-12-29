import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// What the phone and the watch have to agree on (milestone 14c), and nothing else: no library, no Android.
plugins { alias(libs.plugins.kotlin.jvm) }

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

dependencies { testImplementation(kotlin("test")) }
