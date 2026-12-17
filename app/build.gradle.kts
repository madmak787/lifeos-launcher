plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// CI passes -PvName=1.2.0 -PvCode=42; local builds fall back to these.
val vName = (project.findProperty("vName") as String?) ?: rootProject.file("VERSION").readText().trim()
val vCode = (project.findProperty("vCode") as String?)?.toIntOrNull() ?: 1

android {
    namespace = "me.khanamir.lifeos"
    compileSdk = 35

    defaultConfig {
        applicationId = "me.khanamir.lifeos"
        minSdk = 29          // Android 10
        targetSdk = 35       // Android 15: avoids the "built for an older version" install warning
        versionCode = vCode
        versionName = vName
    }

    signingConfigs {
        create("release") {
            // Set by CI from repository secrets. See docs/RELEASING.md.
            val ks = System.getenv("LIFEOS_KEYSTORE")
            if (!ks.isNullOrBlank() && file(ks).isFile) {
                storeFile = file(ks)
                storePassword = System.getenv("LIFEOS_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("LIFEOS_KEY_ALIAS")
                keyPassword = System.getenv("LIFEOS_KEY_PASSWORD")
            }
        }
    }

    // Two builds, same app id and signing key: install one or the other.
    //   standard: with the news feed (INTERNET, limited to four news hosts in code)
    //   offline:  no internet permission at all
    flavorDimensions += "net"
    productFlavors {
        create("standard") { dimension = "net" }
        create("offline") { dimension = "net"; versionNameSuffix = "-offline" }
        // standard + Life Text (SMS). A separate file because Play Protect blocks SMS apps installed from a browser.
        create("messages") { dimension = "net"; versionNameSuffix = "-messages" }
    }
    // The messages build shares the standard build's network settings.
    sourceSets["messages"].res.srcDirs("src/standard/res")

    buildTypes {
        release {
            // Shrinks only the bundled Kotlin library (about half the code size). No obfuscation: LIFE.OS's own
            // classes are kept whole with their real names (see proguard-rules.pro), so the shipped bytecode stays
            // readable for anyone auditing it. Resources aren't shrunk: characters and tones are looked up by name.
            isMinifyEnabled = true
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android.txt"), "proguard-rules.pro")
            val release = signingConfigs.getByName("release")
            signingConfig = if (release.storeFile != null) release else signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    dependenciesInfo {
        // Don't embed the Google-encrypted dependency block; the APK has no third-party libraries anyway.
        includeInApk = false
        includeInBundle = false
    }

    testOptions { unitTests.isReturnDefaultValues = true }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    packaging {
        resources.excludes += setOf("META-INF/*.kotlin_module", "kotlin/**", "DebugProbesKt.bin")
    }
}

// Intentionally no dependencies besides the Kotlin standard library. JUnit is for tests only and never ships in the APK.
dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20231013")   // real JSON in unit tests (android.jar ships stubs)
}
