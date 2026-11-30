plugins {
  id("com.android.application")
}

android {
  namespace = "org.example.tlstest"
  compileSdk = 36

  defaultConfig {
    applicationId = "org.example.tlstest"
    // Android 13 (API 33) and Android 14 (API 34) are the targets of interest.
    minSdk = 33
    targetSdk = 34
    versionCode = 1
    versionName = "1.0"
  }

  buildTypes {
    release {
      isMinifyEnabled = false
      // Sign release builds with the debug key so the APK can be sideloaded
      // directly onto test devices without setting up a keystore.
      signingConfig = signingConfigs.getByName("debug")
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }

  buildFeatures {
    buildConfig = false
  }
}
