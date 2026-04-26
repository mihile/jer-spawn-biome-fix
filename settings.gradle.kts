pluginManagement {
    repositories {
        maven("https://maven.architectury.dev/")
        maven("https://maven.fabricmc.net/")
        maven("https://maven.neoforged.net/releases/")
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_PROJECT)
    repositories {
        maven("https://maven.neoforged.net/releases/")
        maven("https://maven.parchmentmc.org/")
        mavenCentral()
    }
}

rootProject.name = "jer-spawn-biome-fix"
