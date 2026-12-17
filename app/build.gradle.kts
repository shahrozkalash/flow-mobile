plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.sheroz.flowmobile"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.sheroz.flowmobile"
        minSdk = 26
        targetSdk = 34
        versionCode = 12
        versionName = "0.6.1"
    }
    buildTypes {
        release { isMinifyEnabled = false }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    testImplementation("junit:junit:4.13.2")
}
