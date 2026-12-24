import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "id.klikotomatis"
    compileSdk = 35

    defaultConfig {
        applicationId = "id.klikotomatis"
        minSdk = 26
        targetSdk = 35
        versionCode = 102
        versionName = "1.1.0-uji3"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        // Kunci tetap supaya APK baru bisa dipasang menimpa yang lama. Bukan kunci untuk Play Store.
        create("sideload") {
            storeFile = file("sideload.p12")
            storeType = "PKCS12"
            storePassword = "android"
            keyAlias = "sideload"
            keyPassword = "android"
        }
    }

    buildTypes {
        // Uji dijalankan pada build "release", yaitu persis APK yang dipakai. Build debug lebih lambat
        // dan akan memberi angka presisi yang menyesatkan.
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("sideload")
            // Tanpa catatan commit di dalamnya, APK dari kode yang sama selalu punya hash yang sama.
            vcsInfo.include = false
        }
    }
    testBuildType = "release"

    // Blok ini dienkripsi dengan kunci acak di tiap build, sehingga hash APK selalu berubah.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions.unitTests.all {
        it.testLogging {
            events("passed", "failed")
            showStandardStreams = true
            exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        }
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
    }
}

kotlin {
    compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
}

// Sengaja tanpa dependensi runtime: tidak ada SDK iklan, analitik, atau pelacak yang bisa ikut terbawa.
dependencies {
    testImplementation(kotlin("test-junit"))
    androidTestImplementation(kotlin("test-junit"))
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
