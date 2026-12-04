import java.util.Properties

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.kotlin.serialization)
  alias(libs.plugins.ksp)
  alias(libs.plugins.room)
}

android {
  namespace = "com.example.upitracker"
  compileSdk = 37
  defaultConfig {
    applicationId = "com.example.upitracker"
    minSdk = 24
    targetSdk = 37
    // Increase versionCode for every update
    versionCode = 1
    versionName = "1.0"
  }

  val keystorePropertiesFile = rootProject.file("keystore.properties")
  val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.isFile) {
      keystorePropertiesFile.inputStream().use { load(it) }
    }
  }
  val personalStoreFilePath = keystoreProperties.getProperty("storeFile")?.trim().orEmpty()
  val personalStorePassword = keystoreProperties.getProperty("storePassword")?.trim().orEmpty()
  val personalKeyAlias = keystoreProperties.getProperty("keyAlias")?.trim().orEmpty()
  val personalKeyPassword = keystoreProperties.getProperty("keyPassword")?.trim().orEmpty()
  val personalStoreFile = if (personalStoreFilePath.isNotEmpty()) {
    rootProject.file(personalStoreFilePath)
  } else {
    null
  }
  val hasPersonalSigning = keystorePropertiesFile.isFile &&
    personalStoreFile != null &&
    personalStoreFile.isFile &&
    personalStorePassword.isNotEmpty() &&
    personalKeyAlias.isNotEmpty() &&
    personalKeyPassword.isNotEmpty()

  signingConfigs {
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
    if (hasPersonalSigning) {
      create("personalRelease") {
        storeFile = personalStoreFile
        storePassword = personalStorePassword
        keyAlias = personalKeyAlias
        keyPassword = personalKeyPassword
      }
    }
  }
  buildTypes {
    debug {
      signingConfig = signingConfigs.getByName("debugConfig")
    }
    release {
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
    create("personal") {
      initWith(getByName("release"))
      isDebuggable = false
      isMinifyEnabled = true
      isShrinkResources = true
      signingConfig = if (hasPersonalSigning) {
        signingConfigs.getByName("personalRelease")
      } else {
        logger.warn(
          "WARNING: keystore.properties not found or incomplete; 'personal' buildType is falling back to debugConfig signing."
        )
        signingConfigs.getByName("debugConfig")
      }
      matchingFallbacks += listOf("release")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  buildFeatures {
    compose = true
    aidl = false
    buildConfig = true
    shaders = false
  }

  sourceSets {
    getByName("androidTest") {
      assets.srcDirs(files("$projectDir/schemas"))
    }
  }

  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }
}

kotlin {
  jvmToolchain(17)
}

room {
  schemaDirectory("$projectDir/schemas")
}

configurations.all {
  resolutionStrategy {
    eachDependency {
      if (requested.group == "org.jetbrains.kotlinx" && requested.name.startsWith("kotlinx-serialization")) {
        useVersion("1.8.1")
      }
    }
  }
}

dependencies {
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)
  androidTestImplementation(composeBom)

  // Core Android dependencies
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.activity.compose)

  // Arch Components
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)

  // Compose
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.material.icons.core)
  // Tooling
  debugImplementation(libs.androidx.compose.ui.tooling)
  // Instrumented tests
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  debugImplementation(libs.androidx.compose.ui.test.manifest)

  // Local tests: jUnit, coroutines, Android runner
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)

  // Instrumented tests: jUnit rules and runners
  androidTestImplementation(libs.androidx.test.core)
  androidTestImplementation(libs.androidx.test.ext.junit)
  androidTestImplementation(libs.androidx.test.runner)
  androidTestImplementation(libs.androidx.test.espresso.core)

  // Room
  implementation(libs.androidx.room.runtime)
  implementation(libs.androidx.room.ktx)
  ksp(libs.androidx.room.compiler)
  androidTestImplementation(libs.androidx.room.testing)

  // Navigation
  implementation(libs.androidx.navigation3.ui)
  implementation(libs.androidx.navigation3.runtime)
  implementation(libs.androidx.lifecycle.viewmodel.navigation3)
}
