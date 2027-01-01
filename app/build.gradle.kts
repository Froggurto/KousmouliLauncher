plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("io.github.takahirom.roborazzi")
}

android {
    namespace = "com.workspacehub.launcher"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.workspacehub.launcher"
        minSdk = 26
        targetSdk = 36
        versionCode = 21
        versionName = "1.1.0"
    }

    signingConfigs {
        // A throwaway key kept in the project so that every build can update the last one on your
        // phone. Replace it with a private key before publishing anywhere.
        create("personalTest") {
            storeFile = file("signing/personal-test.jks")
            storePassword = "workspacehub"
            keyAlias = "personal-test"
            keyPassword = "workspacehub"
        }
    }

    buildTypes {
        debug { signingConfig = signingConfigs.getByName("personalTest") }
        release {
            signingConfig = signingConfigs.getByName("personalTest")
            isMinifyEnabled = false
        }
        // The same app with its own back, home and recents. See src/navigation/AndroidManifest.xml for why that is apart.
        create("navigation") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            versionNameSuffix = "-navigation"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        // The screen tests are slow, so their classes run side by side.
        unitTests.all { it.maxParallelForks = (Runtime.getRuntime().availableProcessors() * 3 / 4).coerceIn(1, 4) }
    }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.12.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.12.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")

    testImplementation(composeBom)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation("androidx.test.ext:junit:1.3.0")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.52.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.52.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
