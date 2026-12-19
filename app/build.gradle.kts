plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.trades84.botstockity"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.trades84.botstockity"
        minSdk = 26
        targetSdk = 33
        versionCode = (System.getenv("APP_VERSION_CODE") ?: "526").toInt()
        versionName = System.getenv("APP_VERSION") ?: "0.1.526"
    }

    signingConfigs {
        create("releaseUpload") {
            val storePath = System.getenv("STORE_FILE")
            if (!storePath.isNullOrBlank()) {
                storeFile = file(storePath)
                storePassword = System.getenv("STORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (!System.getenv("STORE_FILE").isNullOrBlank()) {
                signingConfig = signingConfigs.getByName("releaseUpload")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}


dependencies {
    implementation("com.google.mlkit:text-recognition:16.0.1")
    testImplementation("junit:junit:4.13.2")
}


tasks.withType<Test> {
    testLogging {
        events("passed", "failed")
        showStandardStreams = true
    }
}
