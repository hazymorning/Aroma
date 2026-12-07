pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        maven(providers.gradleProperty("aroma.mavenCentralMirror").get())
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        maven(providers.gradleProperty("aroma.mavenCentralMirror").get())
        mavenCentral()
    }
}

rootProject.name = "Aroma"
include(":app")
