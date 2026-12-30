plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.kumandan.tv"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.kumandan.tv"
        minSdk = 26
        targetSdk = 34
        versionCode = 13
        versionName = "5.0.0"
    }

    val localKeystore = rootProject.file("keystore/kumandan-release.jks")
    val envKeystorePath = System.getenv("KUMANDAN_KEYSTORE_PATH")
    val envKeystore = envKeystorePath?.let { file(it) }?.takeIf { it.exists() }

    signingConfigs {
        if (localKeystore.exists()) {
            create("release") {
                storeFile = localKeystore
                storePassword = "kumandan_tv_release"
                keyAlias = "kumandan"
                keyPassword = "kumandan_tv_release"
            }
        } else if (envKeystore != null) {
            create("release") {
                storeFile = envKeystore
                storePassword = System.getenv("KUMANDAN_KEYSTORE_PASSWORD") ?: ""
                keyAlias = System.getenv("KUMANDAN_KEY_ALIAS") ?: "kumandan"
                keyPassword = System.getenv("KUMANDAN_KEY_PASSWORD") ?: ""
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            val releaseSign = signingConfigs.findByName("release")
            signingConfig = releaseSign ?: signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
        }
    }

    packaging {
        jniLibs {
            // Android 9 (API 28) requires extracted native libs for reliable libnss3/libxul loading
            useLegacyPackaging = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

configurations.all {
    resolutionStrategy {
        force("com.google.guava:guava:32.0.1-jre")
        force("com.google.guava:failureaccess:1.0.1")
        force("com.google.guava:listenablefuture:9999.0-empty-to-avoid-conflict-with-guava")
        force("androidx.core:core:1.15.0")
        force("androidx.core:core-ktx:1.15.0")
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("androidx.media3:media3-exoplayer:1.10.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.10.1")
    implementation("org.mozilla.geckoview:geckoview-armeabi-v7a:153.0.20260810162159")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
