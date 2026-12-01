plugins {
  id("com.android.application")
}

android {
  namespace = "network.stronghold.tlscheck"
  compileSdk = 36

  defaultConfig {
    applicationId = "network.stronghold.tlscheck"
    // Supports Android 7.0 (API 24) through Android 14 (API 34). API 24 is
    // the first release where apps don't trust user-installed CAs by default,
    // so results are comparable across all supported versions.
    minSdk = 24
    targetSdk = 34
    // Releases: bump versionCode by one and set versionName, as plain
    // literals (F-Droid reads them as text), then tag the commit v<versionName>.
    versionCode = 1
    versionName = "0.0.1"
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

dependencies {
  // The one non-framework dependency: RecyclerView + ItemTouchHelper for
  // drag-to-reorder on the main list.
  implementation("androidx.recyclerview:recyclerview:1.4.0")
}
