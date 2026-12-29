import java.util.Properties

plugins {
    id("com.android.application")
}

// Build output can live outside the project: -PbuildTo=<folder>
findProperty("buildTo")?.let { layout.buildDirectory.set(file("$it/app")) }

android {
    namespace = "com.sm.nevis"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.sm.nevis"
        minSdk = 29
        targetSdk = 36
        // -Pcode and -Pver make a newer copy, to try the updater on.
        versionCode = (findProperty("code") as String?)?.toInt() ?: 3
        versionName = findProperty("ver") as String? ?: "1.0.0"
        buildConfigField("boolean", "PROBE", project.hasProperty("probe").toString())
        ndk { abiFilters += "arm64-v8a" }
        // The model comes through a relay; its address and this app's token stay out of git (secrets/api.properties).
        val secrets = Properties().apply { rootProject.file("secrets/api.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }
        buildConfigField("String", "RELAY_URL", "\"" + secrets.getProperty("RELAY_URL", "") + "\"")
        buildConfigField("String", "RELAY_SECRET", "\"" + secrets.getProperty("RELAY_SECRET", "") + "\"")
    }

    // site: brings its own updates (Sajjad Store). store: for Myket, only tells of them and opens the page there.
    flavorDimensions += "shop"
    productFlavors { create("site") { dimension = "shop" }; create("store") { dimension = "shop" } }

    androidResources { localeFilters += listOf("fa") }

    // The release key lives in android/ (gitignored) and is never made again, so every build installs over the last one.
    val keyProps = Properties().apply {
        rootProject.file("android/key.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
    }
    val hasReleaseKey = keyProps.getProperty("storeFile") != null
    signingConfigs {
        if (hasReleaseKey) create("release") {
            storeFile = rootProject.file("android/" + keyProps.getProperty("storeFile"))
            storePassword = keyProps.getProperty("storePassword")
            keyAlias = keyProps.getProperty("keyAlias")
            keyPassword = keyProps.getProperty("keyPassword")
            storeType = "PKCS12"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasReleaseKey) signingConfig = signingConfigs.getByName("release")
            vcsInfo { include = false }
            // -Pemu adds the emulator's ABI, so that the small build can be checked there.
            if (project.hasProperty("emu")) ndk { abiFilters += "x86_64" }
        }
        debug {
            if (hasReleaseKey) signingConfig = signingConfigs.getByName("release")
            ndk { abiFilters += "x86_64" }
        }
    }
    // -Pprobe puts the test switches of the debug build into the small build. Never for a delivery.
    if (project.hasProperty("probe")) sourceSets.getByName("release") { kotlin.srcDir("src/debug/java"); manifest.srcFile("src/debug/AndroidManifest.xml") }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { buildConfig = true }
    dependenciesInfo { includeInApk = false; includeInBundle = false }
    lint { checkReleaseBuilds = false; abortOnError = false }
    packaging {
        jniLibs { useLegacyPackaging = true }
        dex { useLegacyPackaging = true }
        resources.excludes += listOf("META-INF/**", "kotlin/**", "**.kotlin_builtins", "DebugProbesKt.bin", "kotlin-tooling-metadata.json")
    }
}

// An APK without the engine would install and hear nothing: packing one stops instead.
val ears = file("src/main/jniLibs/arm64-v8a/libnevisear.so")
tasks.matching { it.name.startsWith("merge") && it.name.endsWith("NativeLibs") }.configureEach {
    val so = ears
    doFirst { require(so.exists()) { "Missing $so: run native-ear/build.sh first" } }
}

kotlin {
    compilerOptions {
        freeCompilerArgs.addAll("-Xno-param-assertions", "-Xno-call-assertions", "-Xno-receiver-assertions")
    }
}

dependencies {
    // Nothing: the screens are the phone's own views, drawn and moved in Look.kt.
    testImplementation("junit:junit:4.13.2")
}
