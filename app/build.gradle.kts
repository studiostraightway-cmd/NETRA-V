import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
  alias(libs.plugins.google.services)
}

// On clean CI runners use AGP's standard debug keystore unless AI Studio supplies its own.
val customDebugKeystore = rootProject.file("debug.keystore")
val releaseKeystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
val releaseKeystoreFile = file(releaseKeystorePath)
val releaseStorePassword = System.getenv("STORE_PASSWORD")
val releaseKeyPassword = System.getenv("KEY_PASSWORD")
val releaseKeyAlias = System.getenv("KEY_ALIAS") ?: "netra-upload"
val hasPersistentReleaseKey = releaseKeystoreFile.isFile &&
  !releaseStorePassword.isNullOrBlank() && !releaseKeyPassword.isNullOrBlank()
val configuredAuthBaseUrl = providers.gradleProperty("NETRA_AUTH_BASE_URL")
  .orElse(providers.environmentVariable("NETRA_AUTH_BASE_URL"))
  .getOrElse("")
val escapedAuthBaseUrl = configuredAuthBaseUrl.replace("\\", "\\\\").replace("\"", "\\\"")
val enableNetraAbiSplits = providers.gradleProperty("NETRA_SPLIT_ABI")
  .map(String::toBoolean)
  .getOrElse(false)

android {
  namespace = "com.example"
  compileSdk { version = release(36) { minorApiLevel = 0 } }

  defaultConfig {
    applicationId = "com.aistudio.yaldavpn.kqzmpw"
    minSdk = 24
    targetSdk = 36
    ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    versionCode = 13
    versionName = "0.5.8"
    buildConfigField("String", "AUTH_BASE_URL", "\"$escapedAuthBaseUrl\"")
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  // ABI splits are opt-in so the existing universal debug build remains unchanged.
  // The optimized CI build enables them to produce one APK per ABI plus a universal APK.
  splits {
    abi {
      isEnable = enableNetraAbiSplits
      reset()
      include("arm64-v8a", "armeabi-v7a")
      isUniversalApk = true
    }
  }

  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = releaseKeyAlias
      keyPassword = releaseKeyPassword
    }
    if (customDebugKeystore.isFile) {
      create("debugConfig") {
        storeFile = customDebugKeystore
        storePassword = "android"
        keyAlias = "androiddebugkey"
        keyPassword = "android"
      }
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      if (customDebugKeystore.isFile) {
        signingConfig = signingConfigs.getByName("debugConfig")
      }
      // Otherwise AGP creates and uses the conventional debug keystore on the runner.
    }
    create("optimized") {
      initWith(getByName("release"))
      // A locally/CI-installable optimized build without requiring a paid or private signing service.
      // For Play distribution, replace this with the owner's persistent release keystore.
      // Use one persistent owner-controlled key whenever it is configured.
      // PR/feature builds may fall back to the runner debug key for CI validation only.
      signingConfig = signingConfigs.getByName(if (hasPersistentReleaseKey) "release" else "debug")
      isDebuggable = false
      isJniDebuggable = false
      isMinifyEnabled = true
      isShrinkResources = true
      isCrunchPngs = true
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
}
googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN }

dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.glance)
  implementation(libs.androidx.glance.appwidget)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.okhttp)

  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  ksp(libs.androidx.room.compiler)
}
