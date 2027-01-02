plugins {
    id("com.android.application") version "9.3.3"
}

val wolfCoreSourceDir = providers.gradleProperty("wolfCoreSourceDir")
    .map { file(it) }.getOrElse(file("../wolf-core"))
check(wolfCoreSourceDir.resolve("CMakeLists.txt").isFile) {
    "Missing wolf-core. Run git submodule update --init --recursive or specify -PwolfCoreSourceDir=<absolute path>."
}

val previewNumber = 11

android {
    buildFeatures { buildConfig = true }
    namespace = "com.tyranor.runtime.wolf"
    compileSdk = 36
    ndkVersion = "28.0.13004108"
    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        create("standalone") {
            initWith(getByName("release"))
            // Keep the original preview's identity and local test certificate.
            versionNameSuffix = "-test$previewNumber"
            signingConfig = signingConfigs.getByName("debug")
        }
        create("standaloneDebug") {
            initWith(getByName("standalone"))
            isDebuggable = true
            isMinifyEnabled = false
            versionNameSuffix = "-dev$previewNumber"
            externalNativeBuild {
                cmake {
                    arguments += listOf("-DWOLF_PERF_LOG=ON")
                    cppFlags += listOf("-O2")
                }
            }
        }
    }
    sourceSets {
        getByName("standaloneDebug") {
            manifest.srcFile("src/standalone/AndroidManifest.xml")
            java.directories.add("src/standalone/java")
            kotlin.directories.add("src/standalone/java")
            res.directories.add("src/standalone/res")
        }
    }
    defaultConfig {
        applicationId = "com.tyranor.runtime.wolf"
        minSdk = 30
        targetSdk = 36
        versionCode = 5
        versionName = "0.4.1"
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

abstract class BundleLicenses : Sync() {
    @get:OutputDirectory abstract val assetDir: DirectoryProperty
}

androidComponents.onVariants(androidComponents.selector().withBuildType("standalone")) { variant ->
    variant.applicationId.set("com.tyranor.wolf.standalone.test")
    variant.outputs.forEach { it.versionCode.set(previewNumber) }
}

androidComponents.onVariants(androidComponents.selector().withBuildType("standaloneDebug")) { variant ->
    variant.applicationId.set("com.tyranor.wolf.standalone.debug")
    variant.outputs.forEach { it.versionCode.set(previewNumber) }
}

androidComponents.onVariants { variant ->
    val licenses = tasks.register<BundleLicenses>("bundle${variant.name.replaceFirstChar { it.uppercase() }}Licenses") {
        into(assetDir)
        into("licenses") {
            from("../LICENSE", "../NOTICE.md")
            from(wolfCoreSourceDir) {
                include("LICENSE", "NOTICE.md", "licenses/lz4.txt", "licenses/nlohmann-json.txt")
                into("wolf-core")
            }
            from(androidComponents.sdkComponents.ndkDirectory.map { it.file("NOTICE.toolchain") })
        }
    }
    variant.sources.assets?.addGeneratedSourceDirectory(licenses) { it.assetDir }
}
