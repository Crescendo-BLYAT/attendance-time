import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// The tablet server has the same version and signing key as the phone app.
val signing = Properties().apply { rootProject.file("signing.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }
val phone = file("../app/build.gradle.kts").readText()
fun fromPhone(key: String) = Regex("$key = \"?([0-9.]+)").find(phone)!!.groupValues[1]

// The same server program as on Windows, from server/. Another processor type for a test: -Pabis=x86_64
val abis = (findProperty("abis") as String? ?: "arm64-v8a,armeabi-v7a").split(",")
val programs = layout.buildDirectory.dir("server")

android {
    namespace = "com.attendancetime.server"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.attendancetime.server"
        minSdk = 29
        targetSdk = 35
        versionCode = fromPhone("versionCode").toInt()
        versionName = fromPhone("versionName")
    }
    signingConfigs {
        if (signing.isNotEmpty()) create("release") {
            storeFile = rootProject.file(signing.getProperty("storeFile"))
            storePassword = signing.getProperty("storePassword")
            keyAlias = signing.getProperty("keyAlias")
            keyPassword = signing.getProperty("keyPassword")
        }
    }
    buildTypes { release { signingConfig = signingConfigs.findByName("release") } }
    // Icons, logo and colours are the phone app's.
    sourceSets["main"].res.srcDirs("src/main/res", "../app/src/main/res")
    sourceSets["main"].jniLibs.srcDirs(programs)
    // Unpacked on install, because Android can only start a program that is a real file.
    packaging { jniLibs { useLegacyPackaging = true; keepDebugSymbols += "**/libattendance.so" } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    lint { checkReleaseBuilds = false }
}

val buildServer by tasks.registering(Exec::class) {
    val source = rootProject.file("../server")
    inputs.files(fileTree(source) { include("*.go", "go.mod", "go.sum", "web/**", "build-android.sh") })
    inputs.property("version", fromPhone("versionName"))
    inputs.property("abis", abis)
    outputs.dir(programs)
    val out = programs.get().asFile
    doFirst { out.deleteRecursively() }
    environment("ANDROID_HOME", androidComponents.sdkComponents.sdkDirectory.get().asFile.path)
    commandLine(listOf(File(source, "build-android.sh").path, fromPhone("versionName"), out.path) + abis)
}
tasks.named("preBuild") { dependsOn(buildServer) }
