// Root build file for Pocket IDE.
// All plugins are declared here (apply false) so that versions stay centralised in
// gradle/libs.versions.toml and every module resolves them through the version catalogue.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}
