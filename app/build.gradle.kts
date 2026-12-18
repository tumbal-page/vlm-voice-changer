import java.util.Properties

plugins {
    id("com.android.application")
    kotlin("android")
}

android {
    namespace = "com.vlm.voicechanger"
    compileSdk = 37
    ndkVersion = "27.0.12077973"

    defaultConfig {
        applicationId = "com.vlm.voicechanger"
        minSdk = 33
        targetSdk = 35
        versionCode = 6
        versionName = "1.3.1-stage1-mic-restored"
        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    signingConfigs {
        create("vlmRelease") {
            val propertiesFile = rootProject.file("signing/release.properties")
            if (!propertiesFile.isFile) {
                throw GradleException("Missing signing/release.properties. Run the CI signing setup or restore the local release key.")
            }
            val properties = Properties().apply {
                propertiesFile.inputStream().use(::load)
            }
            storeFile = rootProject.file("signing/${properties.getProperty("storeFile")}")
            storePassword = properties.getProperty("storePassword")
            keyAlias = properties.getProperty("keyAlias")
            keyPassword = properties.getProperty("keyPassword")
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("vlmRelease")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("vlmRelease")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources {
            excludes += "/META-INF/versions/9/OSGI-INF/MANIFEST.MF"
            pickFirsts += listOf("/META-INF/LICENSE.md", "/META-INF/NOTICE.md")
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":virtumic-core"))
    implementation(project(":privilege-hub"))
    implementation(project(":signal"))
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.bouncycastle:bcprov-jdk18on:1.87")
    implementation("org.bouncycastle:bcpkix-jdk18on:1.87")
}
