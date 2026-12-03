plugins {
    id("com.android.application")
}

android {
    namespace = "com.telepromter.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.telepromter.app"
        minSdk = 30
        targetSdk = 36
        versionCode = 4
        versionName = "1.3"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
