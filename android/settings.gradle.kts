pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "TwiztedStudio"
include(":app", ":coreai-sdk")
project(":coreai-sdk").projectDir = file("../third_party/CoreAI/platforms/jvm/coreai-sdk")
