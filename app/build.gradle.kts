import java.util.Properties

plugins {
    id("com.android.application")
}

// Release signing. The key must stay the same for every build, or phones refuse to install an
// update over an older version. It comes from environment variables (set by the GitHub workflow
// from repository secrets) or from a local keystore.properties file that is never committed.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun signingValue(env: String, prop: String): String? =
    System.getenv(env)?.takeIf { it.isNotBlank() } ?: keystoreProps.getProperty(prop)

val releaseStoreFile = signingValue("OBD_KEYSTORE_FILE", "storeFile")?.let { rootProject.file(it) }?.takeIf { it.exists() }

// Every GitHub build gets a higher version code, so a newer APK installs as an update.
// The version name comes from gradle.properties and matches CHANGELOG.md.
val appVersion = (findProperty("obdVersion") as String?) ?: "1.0"
// Monotonic versionCode derived from the version name (2.11.0 -> 21100), so a newer
// release always installs as an update over an older one, local or CI built alike.
val buildNumber = appVersion.split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
    .let { (it.getOrElse(0) { 0 } * 10000) + (it.getOrElse(1) { 0 } * 100) + it.getOrElse(2) { 0 } }

android {
    namespace = "com.obdreader.app"
    compileSdk = 37
    buildFeatures { resValues = true }

    defaultConfig {
        applicationId = "com.moustafamagdi.zrvhealth"
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        targetSdk = 34
        versionCode = buildNumber
        versionName = appVersion
        resValue("bool", "personal_trip_defaults", (project.findProperty("zrPersonal") == "true").toString())
    }

    signingConfigs {
        if (releaseStoreFile != null) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = signingValue("OBD_KEYSTORE_PASSWORD", "storePassword")
                keyAlias = signingValue("OBD_KEY_ALIAS", "keyAlias")
                keyPassword = signingValue("OBD_KEY_PASSWORD", "keyPassword")
                // Every signature scheme, so any installer or file manager accepts the APK.
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    testBuildType = if (findProperty("testV3Beta") == "true") "v3beta" else "debug"

    buildTypes {
        create("v3beta") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".v3beta3"
            versionNameSuffix = "-v3beta3"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("debug")
        }
        release {
            isMinifyEnabled = false
            // Without the release key (no secrets set up yet), fall back to the debug key so the
            // build still produces an installable APK. Updates then need an uninstall first.
            signingConfig = if (releaseStoreFile != null) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.appcompat:appcompat:1.8.0")
    implementation("com.google.android.material:material:1.14.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // Android Auto (Car App Library)
    implementation("androidx.car.app:app:1.4.0")
    implementation("androidx.car.app:app-projected:1.4.0")

    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
}
