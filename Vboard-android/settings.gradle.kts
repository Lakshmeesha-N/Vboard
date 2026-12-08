pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        // Local folder for artifacts Gradle cannot download on this machine
        // (TLS handshakes from Java keep getting killed). Untracked, never commit.
        maven { url = uri("local-m2") }
        google()
        mavenCentral()
    }
}

rootProject.name = "Vboard"
include(":app")
