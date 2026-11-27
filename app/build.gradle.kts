plugins {
    id("com.android.application")
}

import java.util.Base64

val sharedDebugKeystore = layout.buildDirectory.file("shared-debug.keystore").get().asFile.also { f ->
    if (!f.exists()) {
        f.parentFile.mkdirs()
        f.writeBytes(Base64.getMimeDecoder().decode(rootProject.file("debug.keystore.b64").readText()))
    }
}

android {
    namespace = "com.trypod33.storyreader"
    compileSdk = 34

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
    defaultConfig {
        applicationId = "com.trypod33.storyreader"
        minSdk = 26
        targetSdk = 34
        versionCode = 12
        versionName = "0.2.9"
    }

    signingConfigs {
        getByName("debug") {
            storeFile = sharedDebugKeystore
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        create("shared") {
            storeFile = sharedDebugKeystore
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("shared")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
