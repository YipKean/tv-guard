plugins {
    base
    alias(libs.plugins.android.application) apply false
}

val ktlint = configurations.register("ktlint")

dependencies {
    ktlint(libs.ktlint.cli) {
        attributes {
            attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.EXTERNAL))
        }
    }
}

val kotlinFiles = listOf("**/*.kt", "**/*.kts", "!**/build/**")

val ktlintCheck = tasks.register<JavaExec>("ktlintCheck") {
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    description = "Checks Kotlin code style against .editorconfig."
    classpath(ktlint)
    mainClass = "com.pinterest.ktlint.Main"
    args(kotlinFiles)
}

tasks.register<JavaExec>("ktlintFormat") {
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    description = "Fixes Kotlin code style where ktlint can."
    classpath(ktlint)
    mainClass = "com.pinterest.ktlint.Main"
    args(listOf("--format") + kotlinFiles)
}

tasks.check {
    dependsOn(ktlintCheck)
}
