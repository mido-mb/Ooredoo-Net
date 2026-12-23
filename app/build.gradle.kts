import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy


plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
  alias(libs.plugins.google.services)
}


android {
  namespace = "com.example"
  compileSdk { version = release(37) { minorApiLevel = 0 } }


  defaultConfig {
    applicationId = "com.aistudio.airplanecycler.kqvzmn"
    minSdk = 24
    targetSdk = 37
    versionCode = 3
    versionName = "1.2"


    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }


  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
