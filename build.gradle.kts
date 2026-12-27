// Every plugin any module uses is declared here with `apply false`, so the whole build resolves
// one version of each from a single classpath entry. The Kotlin Android and Kotlin Multiplatform
// plugins ship in the same artifact, so omitting either one here makes the other fail to resolve.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.compose.compiler) apply false
    alias(libs.plugins.compose.multiplatform) apply false
    alias(libs.plugins.sqldelight) apply false
}
