import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Ein fester Signaturschlüssel über alle Builds hinweg (lokal und CI), damit
// Android-Updates ohne Deinstallieren funktionieren. Ohne Konfiguration bleibt
// der Android-Debug-Key als Fallback.
val localProps = Properties()
val localPropsFile = rootProject.file("local.properties")
if (localPropsFile.exists()) localPropsFile.inputStream().use { localProps.load(it) }
val stableStore: String? = System.getenv("DRIFT_KEYSTORE_FILE")
    ?: localProps.getProperty("drift.keystore.file")
val stablePass: String? = System.getenv("DRIFT_KEYSTORE_PASSWORD")
    ?: localProps.getProperty("drift.keystore.password")

android {
    namespace = "com.alaaalali.drift"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.alaaalali.drift"
        minSdk = 26
        targetSdk = 36
        versionCode = 3
        versionName = "1.0.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    signingConfigs {
        if (stableStore != null && stablePass != null) {
            create("stable") {
                storeFile = rootProject.file(stableStore)
                storePassword = stablePass
                keyAlias = System.getenv("DRIFT_KEYSTORE_ALIAS")
                    ?: localProps.getProperty("drift.keystore.alias", "apps")
                keyPassword = stablePass
            }
        }
    }
    buildTypes {
        val stable = signingConfigs.findByName("stable")
        debug {
            if (stable != null) signingConfig = stable
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = stable ?: signingConfigs.getByName("debug")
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
        compose = true
        buildConfig = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("net.java.dev.jna:jna:5.15.0@aar")
    // 1.1.0 stable needs AGP 8.9.1+; beta01 has the same API and works with AGP 8.7.3.
    implementation("androidx.health.connect:connect-client:1.1.0-beta01")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}
