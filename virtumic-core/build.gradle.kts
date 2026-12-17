plugins {
    id("com.android.library")
    kotlin("android")
}

android {
    namespace = "com.indidevs.virtumic.core"
    compileSdk = 37

    defaultConfig {
        minSdk = 33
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
    compileOnly("indi.android:aosp-framework-library:37")
}
