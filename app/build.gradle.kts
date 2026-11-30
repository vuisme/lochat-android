import java.util.Properties

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.kotlin.serialization)
}

val localProps = Properties().apply {
  val f = rootProject.file("local.properties")
  if (f.isFile) {
    f.inputStream().use { load(it) }
  }
}

fun signingProp(key: String): String? =
  (project.findProperty(key) as? String)?.takeIf { it.isNotBlank() }
    ?: System.getenv(key)?.takeIf { it.isNotBlank() }
    ?: localProps.getProperty(key)?.takeIf { it.isNotBlank() }

val resolvedVersionCode = (project.findProperty("LOCHAT_VERSION_CODE") as? String)?.toIntOrNull() ?: 10001
val resolvedVersionName = (project.findProperty("LOCHAT_VERSION_NAME") as? String)?.takeIf { it.isNotBlank() } ?: "1.0.1"

val releaseStorePath = signingProp("LOCHAT_KEYSTORE_PATH")
val releaseStoreFile = releaseStorePath?.let { rootProject.file(it) }?.takeIf { it.isFile }
val releaseStorePass = signingProp("LOCHAT_KEYSTORE_PASSWORD")
val releaseKeyAlias = signingProp("LOCHAT_KEY_ALIAS")
val releaseKeyPass = signingProp("LOCHAT_KEY_PASSWORD") ?: releaseStorePass
val hasReleaseSigning = releaseStoreFile != null && releaseStorePass != null && releaseKeyAlias != null && releaseKeyPass != null

android {
  namespace = "com.chguard.lochat.android"
  compileSdk = 36

  defaultConfig {
    applicationId = "com.chguard.lochat.android"
    minSdk = 26
    targetSdk = 36
    versionCode = resolvedVersionCode
    versionName = resolvedVersionName
    buildConfigField("String", "GITHUB_REPO", "\"vuisme/lochat-android\"")
  }

  signingConfigs {
    if (hasReleaseSigning) {
      create("release") {
        storeFile = releaseStoreFile
        storePassword = releaseStorePass
        keyAlias = releaseKeyAlias
        keyPassword = releaseKeyPass
      }
    }
  }

  buildTypes {
    release {
      isMinifyEnabled = false
      signingConfig = if (hasReleaseSigning) {
        signingConfigs.getByName("release")
      } else {
        signingConfigs.getByName("debug")
      }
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
    buildConfig = true
    shaders = false
  }

  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
      excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
    }
  }
}

kotlin {
  jvmToolchain(21)
}

dependencies {
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)
  androidTestImplementation(composeBom)

  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.datastore.preferences)

  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.material.icons.extended)

  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.serialization.json)
  implementation(libs.okhttp)
  implementation(libs.coil.compose)
  implementation(libs.coil.gif)
  implementation(libs.coil.network.okhttp)
  implementation(libs.androidx.work.runtime.ktx)
  implementation(libs.lottie.compose)
  implementation(libs.bouncycastle.prov)
  implementation(libs.androidx.camera.core)
  implementation(libs.androidx.camera.camera2)
  implementation(libs.androidx.camera.lifecycle)
  implementation(libs.androidx.camera.view)
  implementation(libs.zxing.core)

  debugImplementation(libs.androidx.compose.ui.tooling)
  debugImplementation(libs.androidx.compose.ui.test.manifest)

  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.test.core)
  androidTestImplementation(libs.androidx.test.ext.junit)
  androidTestImplementation(libs.androidx.test.runner)
  androidTestImplementation(libs.androidx.test.espresso.core)
}
