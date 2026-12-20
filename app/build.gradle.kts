plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.asap3210.autowhatsapp"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.asap3210.autowhatsapp"
        minSdk = 26
        targetSdk = 35
        versionCode = System.getenv("VERSION_CODE")?.toIntOrNull() ?: 1
        versionName = "1.$versionCode"
    }

    // Clave fija para que cada versión se instale encima de la anterior.
    // En GitHub Actions viene de los secretos KEYSTORE_BASE64 y KEYSTORE_PASSWORD;
    // si no existen, se firma con la clave de depuración.
    val keystoreFile = rootProject.file("release.jks")
    val keystorePassword = System.getenv("KEYSTORE_PASSWORD")
    val hasReleaseKey = keystoreFile.exists() && !keystorePassword.isNullOrEmpty()

    signingConfigs {
        if (hasReleaseKey) {
            create("release") {
                storeFile = keystoreFile
                storePassword = keystorePassword
                keyAlias = "app"
                keyPassword = keystorePassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName(if (hasReleaseKey) "release" else "debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.work:work-runtime-ktx:2.10.1")
}
