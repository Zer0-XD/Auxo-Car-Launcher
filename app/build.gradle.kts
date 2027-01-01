plugins {
    id("com.android.application")
}

android {
    namespace = "com.zero.dashflow"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.zero.dashflow"
        minSdk = 26
        targetSdk = 34
        versionCode = 3
        versionName = "0.5.1"

        // Head units are ARM only; leaving out x86 keeps the APK small.
        ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a") }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Debug key for sideloading. Use your own key before distributing.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // OpenGL renderer: older head unit GPUs have unreliable Vulkan support.
    implementation("org.maplibre.gl:android-sdk-opengl:13.9.0")
    testImplementation("junit:junit:4.13.2")
}
