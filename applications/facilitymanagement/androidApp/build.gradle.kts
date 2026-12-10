import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeCompiler)
}

// Firebase (push, part 7; Crashlytics crash reports, part 13) turns on only when androidApp/google-services.json
// exists. That file is per-project config and is not committed (see backlog/DEPLOYMENT.md).
val firebaseConfigured = file("google-services.json").exists()

// Debug builds default to this Mac's Bonjour name (name.local; same on every Wi-Fi), so a phone or emulator on the same Wi-Fi reaches
// the local server without USB. Empty on CI or when there is none; the app then falls back to 10.0.2.2.
fun run(vararg cmd: String) = runCatching {
    providers.exec { commandLine(*cmd); isIgnoreExitValue = true }.standardOutput.asText.get().trim()
}.getOrDefault("")
// macOS: Bonjour name; Windows 10+/Linux: the computer name, which also answers as NAME.local on the LAN.
fun macHost() = run("scutil", "--get", "LocalHostName").ifEmpty { run("hostname").substringBefore('.') }
    .takeIf { Regex("""[A-Za-z0-9-]+""").matches(it) }?.let { "$it.local" }
val devServerHost = if (providers.environmentVariable("CI").isPresent) "" else macHost() ?: ""

if (firebaseConfigured) {
    apply(plugin = "com.google.gms.google-services")
    apply(plugin = "com.google.firebase.crashlytics")
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_11
    }
}
dependencies {
    implementation(project(":sharedUI"))
    implementation(libs.compose.material3)
    implementation("com.microsoft.identity.client:msal:6.2.0")

    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)
    implementation(libs.firebase.crashlytics)

    implementation(libs.compose.uiToolingPreview)
    debugImplementation(libs.compose.uiTooling)
}

android {
    namespace = "fi.metropolia.facilitymanagement"
    compileSdk = libs.versions.android.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "fi.metropolia.facilitymanagement"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = 1
        versionName = "1.0"
        buildConfigField("boolean", "FIREBASE_CONFIGURED", firebaseConfigured.toString())
        buildConfigField("String", "DEV_SERVER_HOST", "\"\"")
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
    buildTypes {
        debug {
            buildConfigField("String", "DEV_SERVER_HOST", "\"$devServerHost\"")
        }
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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
}
