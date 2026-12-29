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
    versionCode = 36
    versionName = "1.0.36-mochi.16"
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

  lint {
    abortOnError = false
    checkReleaseBuilds = false
  }
}

kotlin {
  jvmToolchain(17)
}

// Mochi's capsule dependency ships Java 21 bytecode. Keep the Android
// compilation target at 17 and only run host-side JUnit on JDK 21.
tasks.withType<Test>().configureEach {
  javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
}

dependencies {
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)
  androidTestImplementation(composeBom)

  // Core Android dependencies (matches :app)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)

  // Compose & Material 3 (layout/palette compatibility with original Cloudy)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.kotlinx.collections.immutable)

  // Mochi Compose 0.8.5 (scroll/overscroll, controls, dialogs/sheets, springs, G2 corners)
  implementation(libs.mochi.compose)
  implementation(libs.mochi.icons)
  implementation(libs.mochi.ios)
  implementation(libs.mochi.m3)
  implementation(libs.mochi.nothing)

  // Media3 Playback
  implementation(libs.media3.exoplayer)
  implementation(libs.media3.session)
  implementation(libs.media3.common)

  // Networking, Crypto, Serialization, Images, QR
  implementation(libs.okhttp)
  implementation("org.bouncycastle:bcprov-jdk18on:1.79")
  implementation(libs.kotlinx.serialization.json)
  implementation(libs.coil.compose)
  implementation(libs.zxing.core)

  // Tooling & Tests
  debugImplementation(libs.androidx.compose.ui.tooling)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.test.core)
  androidTestImplementation(libs.androidx.test.ext.junit)
  androidTestImplementation(libs.androidx.test.runner)
  androidTestImplementation(libs.androidx.test.espresso.core)

  // Navigation
  implementation(libs.androidx.navigation3.ui)
  implementation(libs.androidx.navigation3.runtime)
  implementation(libs.androidx.lifecycle.viewmodel.navigation3)
}
