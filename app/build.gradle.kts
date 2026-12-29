import com.android.build.api.dsl.ApplicationBuildType

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val site = "https://cookidoo.at"
val login = "https://ciam.prod.cookidoo.vorwerk-digital.com"

android {
    namespace = "app.cookidont"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        // The first name of the app. Changing it would make existing installs a different app.
        applicationId = "app.spesa"
        minSdk = 29
        targetSdk = 36
        // One more for every build that goes on a phone: the settings show it as 0.2, 0.3 and so on.
        versionCode = 4
        versionName = "0.$versionCode"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    buildTypes {
        // A separate app next to the real one. With -Pfake it talks to fake/server.py
        // on your computer (10.0.2.2 from the emulator) instead of a real account.
        val fake = "http://10.0.2.2:8099".takeIf { providers.gradleProperty("fake").isPresent }
        fun ApplicationBuildType.servers(site: String, login: String) {
            buildConfigField("String", "SITE", "\"$site\"")
            buildConfigField("String", "CIAM", "\"$login\"")
        }
        debug {
            applicationIdSuffix = ".debug"
            servers(fake ?: site, fake ?: login)
        }
        release {
            servers(site, login)
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Not in a store, so installed by hand. Updates need the same key: ~/.android/debug.keystore.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("androidx.work:work-runtime:2.12.0")
    implementation("io.coil-kt.coil3:coil-compose:3.7.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.7.0")
    testImplementation("junit:junit:4.13.2")
}
