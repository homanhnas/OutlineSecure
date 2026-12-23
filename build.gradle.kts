plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.detekt)
}

detekt {
    buildUponDefaultConfig = true
    allRules = false
    parallel = true
    config.setFrom(files("config/detekt/detekt.yml"))
    source.setFrom(
        files(
            "app/src/main/kotlin",
            "core/common/src/main/kotlin",
            "core/crypto/src/main/kotlin",
            "core/network/src/main/kotlin",
            "core/security/src/main/kotlin",
            "data/src/main/kotlin",
            "domain/src/main/kotlin",
            "engine/src/main/kotlin",
            "vpn/src/main/kotlin",
            "feature/home/src/main/kotlin",
            "feature/servers/src/main/kotlin",
            "feature/security/src/main/kotlin",
            "feature/diagnostics/src/main/kotlin"
        )
    )
}

tasks.register<Delete>("clean") {
    delete(rootProject.layout.buildDirectory)
}
