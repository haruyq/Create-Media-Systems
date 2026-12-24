pluginManagement {
    repositories {
        maven("https://maven.fabricmc.net/") { name = "Fabric" }
        maven("https://maven.neoforged.net/releases/") { name = "NeoForged" }
        maven("https://maven.kikugie.dev/releases") { name = "KikuGie" }
        gradlePluginPortal()
        mavenCentral()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
    id("dev.kikugie.stonecutter") version "0.9.8"
}

rootProject.name = "MediaSystems"

stonecutter {
    create(rootProject) {
        version("1.21.1-neoforge", "1.21.1").buildscript("build-neoforge.gradle")
        version("1.21.1-fabric", "1.21.1").buildscript("build-fabric.gradle")
        version("1.20.1-forge", "1.20.1").buildscript("build-forge.gradle")
        version("1.20.1-fabric", "1.20.1").buildscript("build-fabric.gradle")
        vcsVersion = "1.21.1-neoforge"
    }
}
