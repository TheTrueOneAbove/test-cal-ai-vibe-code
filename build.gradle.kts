// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
  alias(libs.plugins.android.application) apply false
  // Not applied anywhere: AGP 9 compiles Kotlin itself. Declaring it pins the Kotlin Gradle plugin
  // (and therefore the compiler) to the version in libs.versions.toml.
  alias(libs.plugins.kotlin.android) apply false
  alias(libs.plugins.kotlin.compose) apply false
  alias(libs.plugins.kotlin.serialization) apply false
}
