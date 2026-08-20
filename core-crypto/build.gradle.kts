plugins {
    kotlin("jvm")
}

// Bytecode 17 (compatible Android) compilé avec le JDK local,
// plutôt qu'un toolchain 17 qu'il faudrait télécharger.
kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    api(project(":core-model"))

    // Étape 2 de la feuille de route : implémentation via le Signal Protocol officiel.
    // implementation("org.signal:libsignal-android:<version>")

    testImplementation(kotlin("test"))
}
