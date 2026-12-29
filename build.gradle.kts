plugins {
    id("com.android.application") version "8.5.2"
}

android {
    namespace = "com.novyra.powerpitch"
    compileSdk = 35


    defaultConfig {
        applicationId = "com.novyra.powerpitch"
        minSdk = 24
        targetSdk = 35
        versionCode = 43
        versionName = "0.43"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    sourceSets {
        getByName("main") {
            java.srcDirs("src")
            res.srcDirs("res")
            manifest.srcFile("AndroidManifest.xml")
        }
        getByName("test") {
            java.srcDirs("test")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.11.1")
}
