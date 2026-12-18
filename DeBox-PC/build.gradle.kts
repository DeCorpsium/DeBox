import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm") version "2.0.21"
    kotlin("plugin.serialization") version "2.0.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21"
    id("org.jetbrains.compose") version "1.7.1"
}

group = "com.debox"
version = "2.3.0"

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // Images
    implementation("io.coil-kt.coil3:coil-compose:3.0.4")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.0.4")

    // YouTube Music and Bandcamp (unofficial, as in the NewPipe app)
    implementation("com.github.teamnewpipe:NewPipeExtractor:v0.27.1")

    // Audio playback through bundled VLC
    implementation("uk.co.caprica:vlcj:4.8.3")

    // Tags and artwork of local audio files
    implementation("net.jthink:jaudiotagger:3.0.1")
}

compose.desktop {
    application {
        mainClass = "com.debox.app.MainKt"
        jvmArgs += listOf("-Dfile.encoding=UTF-8", "-Xmx1g")

        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe)
            packageName = "DeBox"
            packageVersion = "2.4.0"
            description = "DeBox music player"
            vendor = "DeCorpsium"
            includeAllModules = true
            // VLC is copied into resources/windows/vlc by the GitHub workflow
            appResourcesRootDir.set(project.layout.projectDirectory.dir("resources"))

            windows {
                menu = true
                shortcut = true
                dirChooser = true
                perUserInstall = true
                menuGroup = "DeBox"
                upgradeUuid = "6f1c6f0e-8a3b-4e37-9a7c-2d3f5b9e4c11"
                iconFile.set(project.file("icon.ico"))
            }
        }

        buildTypes.release.proguard {
            isEnabled.set(false)
        }
    }
}
