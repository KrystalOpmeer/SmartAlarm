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
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "SmartAlarm"

// Module paths follow D11 exactly. Modules for later phases are added by the task that needs them.
include(":app")
include(":core:domain")
include(":core:database")
include(":core:data")
include(":core:alarm")
include(":core:designsystem")
include(":core:testing")
include(":feature:alarms")
include(":feature:ringing")
include(":feature:settings")
