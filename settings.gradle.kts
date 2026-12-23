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

rootProject.name = "OutlineSecure"

include(":app")
include(":core:common")
include(":core:crypto")
include(":core:network")
include(":core:security")
include(":data")
include(":domain")
include(":engine")
include(":engine:aar")
include(":vpn")
include(":feature:home")
include(":feature:servers")
include(":feature:security")
include(":feature:diagnostics")
