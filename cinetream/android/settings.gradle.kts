pluginManagement {
    repositories {
        google()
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
rootProject.name = "Cinetream"
// app: celular (muestra la plataforma web) · tv: app nativa para Android TV / Google TV (Kotlin + Compose)
include(":app", ":tv")
