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
        // Branch youtube-newpipe: NewPipeExtractor hanya diterbitkan lewat JitPack.
        // Isi repo dibatasi ke grup itu saja supaya permukaan rantai pasok tidak melebar.
        maven {
            url = uri("https://jitpack.io")
            content {
                includeGroup("com.github.teamnewpipe")
                includeGroup("com.github.TeamNewPipe") // nanojson, dependensi transitif extractor
            }
        }
    }
}

rootProject.name = "DumulBungkus"
include(":app", ":core", ":script", ":storage", ":media")
