pluginManagement {
    repositories {
        gradlePluginPortal()
        google()
        mavenCentral()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven { setUrl("https://nexus-external.rustore.ru/repository/maven-rustore-exposed") }
        maven { setUrl("https://www.jitpack.io") }
        mavenLocal()
    }
}
include(":app")
