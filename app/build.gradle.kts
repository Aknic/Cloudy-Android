import java.util.Properties

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.kotlin.serialization)
}

val keystoreProps = Properties().apply {
  val propsFile = rootProject.file("keystore.properties")
  if (propsFile.isFile) propsFile.inputStream().use(::load)
}

fun signingProp(propKey: String, envKey: String): String =
  keystoreProps.getProperty(propKey)?.trim().orEmpty()
    .ifEmpty { System.getenv(envKey)?.trim().orEmpty() }

android {
  namespace = "com.cloudy.player"
  compileSdk = 36
  defaultConfig {
    applicationId = "com.cloudy.player"
    minSdk = 26
    targetSdk = 35
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    versionCode = 38
    versionName = "1.0.38"
  }

  signingConfigs {
    val storePath = signingProp("storeFile", "CLOUDY_KEYSTORE_PATH")
    val resolvedStore = storePath.takeIf { it.isNotEmpty() }?.let { path ->
      val f = file(path)
      if (f.isAbsolute) f else rootProject.file(path)
    }
    if (resolvedStore != null && resolvedStore.isFile) {
      create("shared") {
        storeFile = resolvedStore
        storePassword = signingProp("storePassword", "CLOUDY_STORE_PASSWORD")
        keyAlias = signingProp("keyAlias", "CLOUDY_KEY_ALIAS")
        keyPassword = signingProp("keyPassword", "CLOUDY_KEY_PASSWORD")
      }
    }
  }

  val activeSigning = signingConfigs.findByName("shared") ?: signingConfigs.getByName("debug")

  buildTypes {
    debug {
      signingConfig = activeSigning
    }
    release {
      isMinifyEnabled = true
      isShrinkResources = true
      signingConfig = activeSigning
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  buildFeatures {
    compose = true
    aidl = false
    buildConfig = false
    shaders = false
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
  implementation(libs.androidx.compose.material.icons.extended)

  // Media3 Playback
  implementation(libs.media3.exoplayer)
  implementation(libs.media3.session)
  implementation(libs.media3.common)

  // Networking, Serialization, Images, QR
  implementation(libs.okhttp)
  implementation("org.bouncycastle:bcprov-jdk18on:1.79")
  implementation(libs.kotlinx.serialization.json)
  implementation(libs.coil.compose)
  implementation(libs.zxing.core)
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

  // Navigation
  implementation(libs.androidx.navigation3.ui)
  implementation(libs.androidx.navigation3.runtime)
  implementation(libs.androidx.lifecycle.viewmodel.navigation3)
}
