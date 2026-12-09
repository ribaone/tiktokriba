// The mod itself. It is built as an ordinary Android app so that AGP, R8 and CMake
// do all the work; the patcher then lifts its dex, native libraries, assets and the
// two launcher-icon layers out of the resulting apk and puts them into TikTok.
//
// Rule that follows from that: code here must not use R.* or any res/ value at
// runtime. Our resources are never merged into TikTok's resource table; only the
// icon files are copied over TikTok's own. Pictures for the UI go in assets/riba/.

plugins {
    alias(libs.plugins.android.application)
}

val ribaVersion = providers.gradleProperty("riba.version").get()
val ribaVersionCode = providers.gradleProperty("riba.versionCode").get().toInt()
// ./gradlew patch -Pdev : a development build, with test buttons in the mod's settings.
val ribaDev = providers.gradleProperty("dev").isPresent
// The Riba API, then its spare address for when the first one is gone. Dev builds talk to a local one through `adb reverse tcp:3999 tcp:3999`.
val ribaApi = providers.gradleProperty("riba.api").orNull
    ?: if (ribaDev) "http://127.0.0.1:3999" else "https://api.riba.one,https://api.mondk.live"

// The public half of the key that signs releases (tools/release.sh keys). Without it a release build never sees updates.
val releaseKey = providers.fileContents(layout.projectDirectory.file("release-signing.pub.asc")).asText.orNull.orEmpty()

android {
    namespace = "app.riba"
    compileSdk = 36
    ndkVersion = libs.versions.ndk.get()

    defaultConfig {
        applicationId = "app.riba.payload"
        // Same floor as TikTok 47.2.41.
        minSdk = 23
        targetSdk = 36
        versionCode = ribaVersionCode
        versionName = if (ribaDev) "$ribaVersion-dev" else ribaVersion

        ndk { abiFilters += "arm64-v8a" }
        // The icon vectors are copied into TikTok as compiled xml; no PNG fallbacks.
        vectorDrawables { generatedDensities?.clear() }

        buildConfigField("String", "RIBA_VERSION", "\"$ribaVersion${if (ribaDev) "-dev" else ""}\"")
        buildConfigField("boolean", "DEV", ribaDev.toString())
        buildConfigField("int", "RIBA_VERSION_CODE", ribaVersionCode.toString())
        buildConfigField("String", "RELEASE_KEY", "\"${releaseKey.trim().lines().joinToString("\\n")}\"")
        buildConfigField("String", "RIBA_API", "\"$ribaApi\"")

        externalNativeBuild {
            cmake {
                arguments += listOf(
                    // libc++ comes from the libcxx prefab, linked statically, so nothing of
                    // ours can clash with the libc++_shared.so TikTok ships.
                    "-DANDROID_STL=none",
                    "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON",
                )
            }
        }
    }

    buildFeatures {
        buildConfig = true
        prefab = true
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = libs.versions.cmake.get()
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    packaging {
        jniLibs { useLegacyPackaging = true }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // Native, header + static archives only: nothing of these lands in the dex.
    compileOnly(libs.libcxx)
    compileOnly(libs.dobby)
    // Plain JVM tests for code without Android in it (the release signature check).
    testImplementation("junit:junit:4.13.2")
    // Android's own org.json is only a stub in unit tests.
    testImplementation("org.json:json:20240303")
}
