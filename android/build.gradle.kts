plugins {
    id("com.android.application") version "9.3.3"
}

val wolfCoreSourceDir = (project.findProperty("wolfCoreSourceDir") as String?)
    ?: rootProject.projectDir.parentFile.parentFile.resolve("wolf-core").absolutePath

android {
    buildFeatures { buildConfig = true }
    namespace = "com.tyranor.runtime.wolf"
    compileSdk = 36
    ndkVersion = "28.0.13004108"
    defaultConfig {
        applicationId = "com.tyranor.runtime.wolf"
        minSdk = 30
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        ndk { abiFilters += listOf("x86_64", "arm64-v8a") }
        externalNativeBuild {
            cmake {
                arguments += listOf("-DWOLF_CORE_SOURCE_DIR=$wolfCoreSourceDir",
                    "-DANDROID_STL=c++_static")
            }
        }
    }
    externalNativeBuild {
        cmake {
            path = file("../CMakeLists.txt")
            version = "3.22.1"
        }
    }
}
