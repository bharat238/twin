plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
}

if (file("google-services.json").exists()) {
  apply(plugin = "com.google.gms.google-services")
}

android {
  namespace = "com.example"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = providers.gradleProperty("TWIN_APPLICATION_ID")
      .orElse("com.aistudio.twin.rkvmtq")
      .get()
    minSdk = 24
    targetSdk = 36
    versionCode = 1
    versionName = "1.0.0"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    val admobAppId = project.findProperty("TWIN_ADMOB_APP_ID")?.toString() ?: "ca-app-pub-3940256099942544~3347511713"
    val adInterstitialId = project.findProperty("TWIN_AD_INTERSTITIAL_ID")?.toString() ?: "ca-app-pub-3940256099942544/1033173712"
    val adRewardedId = project.findProperty("TWIN_AD_REWARDED_ID")?.toString() ?: "ca-app-pub-3940256099942544/5224354917"
    val gamesProjectId = project.findProperty("TWIN_GAME_SERVICES_PROJECT_ID")?.toString() ?: "000000000000"
    val leaderboardId = project.findProperty("TWIN_LEADERBOARD_ID")?.toString() ?: "REPLACE_WITH_LEADERBOARD_ID"
    val privacyPolicyUrl = (project.findProperty("TWIN_PRIVACY_POLICY_URL")?.toString() ?: "").trim()
    val escapedPrivacyUrl = privacyPolicyUrl.replace("\\", "\\\\").replace("\"", "\\\"")
    val rawLinkHost = (project.findProperty("TWIN_LINK_HOST")?.toString() ?: "").trim()
    val hasLinkHost = rawLinkHost.isNotBlank()
    val hasGoogleServicesJson = file("google-services.json").exists()

    manifestPlaceholders["ADMOB_APP_ID"] = admobAppId
    manifestPlaceholders["TWIN_APP_LINK_ENABLED"] = hasLinkHost.toString()
    manifestPlaceholders["TWIN_LINK_HOST"] = if (hasLinkHost) rawLinkHost else "twin.invalid"
    resValue("string", "game_services_project_id", gamesProjectId)
    if (!hasGoogleServicesJson) {
      resValue("string", "default_web_client_id", "")
    }
    buildConfigField("String", "AD_INTERSTITIAL_ID", "\"$adInterstitialId\"")
    buildConfigField("String", "AD_REWARDED_ID", "\"$adRewardedId\"")
    buildConfigField("String", "LEADERBOARD_ID", "\"$leaderboardId\"")
    buildConfigField("String", "PRIVACY_POLICY_URL", "\"$escapedPrivacyUrl\"")
    buildConfigField("String", "LINK_HOST", "\"${rawLinkHost.replace("\\", "\\\\").replace("\"", "\\\"")}\"")
    buildConfigField("boolean", "ENABLE_REAL_ADS", "true")
    buildConfigField("boolean", "ENABLE_REAL_BILLING", "true")
    buildConfigField("boolean", "ENABLE_REAL_PLAY_GAMES", "true")
    buildConfigField("boolean", "HAS_GOOGLE_SERVICES_JSON", hasGoogleServicesJson.toString())
    buildConfigField("boolean", "ENABLE_REAL_SOCIAL", "true")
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
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = true
      isShrinkResources = true
      isDebuggable = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
    resValues = true
  }
  testOptions {
    unitTests {
      isIncludeAndroidResources = true
      all { test ->
        test.maxHeapSize = "1536m"
        test.forkEvery = 10
      }
    }
  }
  androidResources {
    localeFilters += listOf("en")
  }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

ksp {
  arg("room.schemaLocation", "$projectDir/schemas")
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
}

dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.google.play.services.ads)
  implementation(libs.google.play.services.games.v2)
  implementation(libs.android.billing.ktx)
  implementation(libs.androidx.work.runtime.ktx)
  implementation(libs.installreferrer)
  implementation(platform(libs.firebase.bom))
  implementation(libs.firebase.auth)
  implementation(libs.firebase.firestore)
  implementation(libs.firebase.messaging)
  implementation(libs.firebase.appcheck.playintegrity)
  debugImplementation(libs.firebase.appcheck.debug)
  implementation(libs.androidx.credentials)
  implementation(libs.androidx.credentials.play.services.auth)
  implementation(libs.googleid)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  testImplementation(libs.androidx.work.testing)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  debugImplementation(libs.androidx.compose.ui.tooling.preview)
  "ksp"(libs.androidx.room.compiler)
}

val checkReleaseIds by tasks.registering {
  val allowTestIds = project.findProperty("allowTestIds")?.toString()?.toBoolean() == true
  val hasGoogleServicesJson = file("google-services.json").exists()
  val appId = providers.gradleProperty("TWIN_APPLICATION_ID")
    .orElse("com.aistudio.twin.rkvmtq")
    .get()
  val privacyPolicyUrl = providers.gradleProperty("TWIN_PRIVACY_POLICY_URL")
    .orElse("")
    .get()
    .trim()
  val idEntries = listOf(
    "TWIN_ADMOB_APP_ID" to (project.findProperty("TWIN_ADMOB_APP_ID")?.toString() ?: "ca-app-pub-3940256099942544~3347511713"),
    "TWIN_AD_INTERSTITIAL_ID" to (project.findProperty("TWIN_AD_INTERSTITIAL_ID")?.toString() ?: "ca-app-pub-3940256099942544/1033173712"),
    "TWIN_AD_REWARDED_ID" to (project.findProperty("TWIN_AD_REWARDED_ID")?.toString() ?: "ca-app-pub-3940256099942544/5224354917"),
    "TWIN_GAME_SERVICES_PROJECT_ID" to (project.findProperty("TWIN_GAME_SERVICES_PROJECT_ID")?.toString() ?: "000000000000"),
    "TWIN_LEADERBOARD_ID" to (project.findProperty("TWIN_LEADERBOARD_ID")?.toString() ?: "REPLACE_WITH_LEADERBOARD_ID")
  )
  doLast {
    if (!allowTestIds) {
      val errors = mutableListOf<String>()
      if (!hasGoogleServicesJson) {
        errors.add(
          "  - app/google-services.json is missing (download it from Firebase Console -> Project settings -> Your Android app and save it at app/google-services.json)"
        )
      }
      val lowerAppId = appId.lowercase()
      if (appId.isBlank() || lowerAppId.contains("aistudio") || lowerAppId.contains("example")) {
        errors.add("  - TWIN_APPLICATION_ID = $appId (must not contain 'aistudio' or 'example')")
      }
      if (!privacyPolicyUrl.startsWith("https://")) {
        errors.add("  - TWIN_PRIVACY_POLICY_URL = '$privacyPolicyUrl' (must be a non-empty https:// URL)")
      }
      idEntries.filter { (_, value) ->
        value.isBlank() ||
          value.contains("3940256099942544") ||
          value.contains("0000000000000000") ||
          value.contains("~0000000000") ||
          value.startsWith("REPLACE_") ||
          value == "000000000000"
      }.forEach { (k, v) ->
        errors.add("  - $k = $v")
      }
      if (errors.isNotEmpty()) {
        val details = errors.joinToString("\n")
        throw GradleException(
          "Release build blocked: missing Firebase config or sample/placeholder values detected:\n$details\n" +
            "Place app/google-services.json and set final production values in gradle.properties, or pass -PallowTestIds=true for local release testing."
        )
      }
    }
  }
}

tasks.configureEach {
  if (name == "bundleRelease" || name == "assembleRelease" ||
    name == "packageReleaseBundle" || name == "packageRelease"
  ) {
    dependsOn(checkReleaseIds)
  }
}
