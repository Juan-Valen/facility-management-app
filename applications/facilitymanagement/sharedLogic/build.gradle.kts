import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.kotlinSerialization)
}

kotlin {
    listOf(
        iosArm64(),
        iosSimulatorArm64()
    ).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "SharedLogic"
            isStatic = true
        }
    }
    android {
       namespace = "fi.metropolia.facilitymanagement.sharedLogic"
       compileSdk = libs.versions.android.compileSdk.get().toInt()
       minSdk = libs.versions.android.minSdk.get().toInt()
       compilerOptions {
           jvmTarget = JvmTarget.JVM_11
       }
       androidResources {
           enable = true
       }
       withHostTest {
           isIncludeAndroidResources = true
       }
    }
    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.coroutines.core)
            api(libs.kotlinx.serialization.json)
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.contentNegotiation)
            implementation(libs.ktor.serialization.json)
        }
        androidMain.dependencies {
            implementation(libs.ktor.client.okhttp)
            // Android networking: Retrofit + OkHttp (iOS keeps Ktor/Darwin)
            implementation(libs.retrofit)
            implementation(libs.retrofit.kotlinxSerialization)
            implementation(libs.okhttp)
        }
        iosMain.dependencies {
            implementation(libs.ktor.client.darwin)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.ktor.client.mock)
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
// Debug iPhone builds: bake this Mac's Bonjour name (name.local; same on every Wi-Fi) into DEV_SERVER_HOST so a real iPhone on the
// same Wi-Fi reaches the local server. Empty on CI, in Xcode Release builds, or when there is none.
fun run(vararg cmd: String) = runCatching {
    providers.exec { commandLine(*cmd); isIgnoreExitValue = true }.standardOutput.asText.get().trim()
}.getOrDefault("")
// macOS: Bonjour name; Windows 10+/Linux: the computer name, which also answers as NAME.local on the LAN.
fun macHost() = run("scutil", "--get", "LocalHostName").ifEmpty { run("hostname").substringBefore('.') }
    .takeIf { Regex("""[A-Za-z0-9-]+""").matches(it) }?.let { "$it.local" }
val devServerHost = if (providers.environmentVariable("CI").isPresent ||
    providers.environmentVariable("CONFIGURATION").orNull == "Release") "" else macHost() ?: ""
val generateDevServerHost = tasks.register("generateDevServerHost") {
    val out = layout.buildDirectory.dir("generated/devServerHost/iosMain")
    val host = devServerHost
    inputs.property("host", host)
    outputs.dir(out)
    doLast {
        val f = out.get().file("fi/metropolia/facilitymanagement/data/remote/DevServerHost.kt").asFile
        f.parentFile.mkdirs()
        f.writeText("package fi.metropolia.facilitymanagement.data.remote\n\ninternal const val DEV_SERVER_HOST = \"$host\"\n")
    }
}
kotlin.sourceSets.named("iosMain") { kotlin.srcDir(generateDevServerHost) }
