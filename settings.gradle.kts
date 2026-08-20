pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "asn"

// Modules de la fondation (Kotlin pur, testables sans SDK Android).
include(":core-model")
include(":core-crypto")
include(":transport-api")
include(":transport-lora")

// UI Android (Jetpack Compose).
include(":app")

// À venir (étape 4 de la feuille de route, cf. ARCHITECTURE.md) :
// include(":transport-data")   // client relais WebSocket
