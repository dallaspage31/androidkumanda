plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.kumandan.tv"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.kumandan.tv"
        minSdk = 26
        targetSdk = 34
        versionCode = 11
        versionName = "4.2.0"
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

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

configurations.all {
    resolutionStrategy {
        force("com.google.guava:guava:32.0.1-jre")
        force("com.google.guava:failureaccess:1.0.1")
        force("com.google.guava:listenablefuture:9999.0-empty-to-avoid-conflict-with-guava")
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.4.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
