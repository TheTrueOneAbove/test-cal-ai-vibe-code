plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
}

android {
  namespace = "com.mcpegsr.app"
  compileSdk = 36

  defaultConfig {
    applicationId = "com.dihclient.app"
    minSdk = 26
    targetSdk = 36
    versionCode = 3
    versionName = "1.1.0"

    // The Dih Client native mod (mod/) is compiled into the APK; the app copies it into the
    // .levipack it builds. LeviLauncher and Minecraft are arm64-only.
    ndk { abiFilters += "arm64-v8a" }
    externalNativeBuild {
      cmake { arguments += "-DDIH_VERSION=1.1.0" }
    }
  }

  ndkVersion = "28.2.13676358"
  externalNativeBuild {
    cmake {
      path = file("../mod/CMakeLists.txt")
      version = "3.22.1"
    }
  }

  buildTypes {
    release {
      isMinifyEnabled = false
      // Signed with the debug key so CI builds are installable; use your own key for store releases.
      signingConfig = signingConfigs.getByName("debug")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  buildFeatures {
    compose = true
  }
  packaging {
    resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
  }
}

dependencies {
  implementation(project(":core"))
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
}
