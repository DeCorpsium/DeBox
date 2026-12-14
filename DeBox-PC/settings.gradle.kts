pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        google()
        maven("https://maven.pkg.jetbrains.space/public/p/compose/dev")
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
        google()
        // NewPipeExtractor (YouTube Music, Bandcamp)
        maven("https://jitpack.io")
    }
}

rootProject.name = "DeBox-PC"
