import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// CI stamps the version from the GitHub Actions run number; local builds are "dev" (no update checks).
val runNumber = (System.getenv("GITHUB_RUN_NUMBER") ?: "0").toInt()
val feedUrl = System.getenv("CONSENSUS_FEED_URL") ?: ""

android {
    namespace = "io.github.jonathandwise.consensus"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.jonathandwise.consensus"
        minSdk = 26
        targetSdk = 36
        versionCode = maxOf(runNumber, 1)
        versionName = if (runNumber > 0) "1.0.$runNumber" else "1.0.0-dev"
        buildConfigField("String", "FEED_URL", "\"$feedUrl\"")
        buildConfigField("String", "UPDATE_REPO", "\"jonathandwise/Consensus\"")
        // Sideloaded builds update themselves from GitHub Releases. Set false for a Play Store build:
        // Google Play doesn't allow apps to install their own updates.
        buildConfigField("boolean", "SELF_UPDATE", "true")
    }

    signingConfigs {
        create("consensus") {
            storeFile = file("consensus.jks")
            storePassword = System.getenv("CONSENSUS_STORE_PASSWORD") ?: "consensus"
            keyAlias = "consensus"
            keyPassword = System.getenv("CONSENSUS_KEY_PASSWORD") ?: "consensus"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("consensus")
        }
        release {
            signingConfig = signingConfigs.getByName("consensus")
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.08.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.2")
    implementation("androidx.datastore:datastore-preferences:1.1.7")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt:coil-compose:2.7.0")

    testImplementation("junit:junit:4.13.2")
}
