pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        exclusiveContent {
            forRepository {
                maven {
                    name = "androidCommonPublic"
                    url = uri("https://everyonesoftware.github.io/android-common-maven/maven2/")
                }
            }
            filter {
                includeModule("net.everyonesoftware.android", "updates-ui")
                includeModule("net.everyonesoftware.android", "apk-transfer")
            }
        }
        google()
        mavenCentral()
    }
}
rootProject.name = "Ping"
include(":app")
