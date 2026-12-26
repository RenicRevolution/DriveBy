plugins {
    id("com.android.application") version "8.9.2"
    id("org.jetbrains.kotlin.android") version "2.1.20"
    id("org.jetbrains.kotlin.plugin.compose") version "2.1.20"
    id("org.jetbrains.kotlin.kapt") version "2.1.20"
}

android {
    namespace = "io.github.renicrevolution.driveby"
    compileSdk = 35
    defaultConfig {
        applicationId = "io.github.renicrevolution.driveby"
        minSdk = 29
        targetSdk = 35
        versionCode = 4
        versionName = "0.3.0-alpha"
    }
    buildTypes {
        debug { applicationIdSuffix = ".debug" }
        create("alpha") {
            initWith(getByName("release"))
            applicationIdSuffix = ".alpha"
            matchingFallbacks += "release"
            signingConfig = null
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.04.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("com.google.android.gms:play-services-auth:22.0.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.room:room-runtime:2.7.2")
    kapt("androidx.room:room-compiler:2.7.2")
    implementation("androidx.work:work-runtime:2.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.8.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.json:json:20250107")
}
