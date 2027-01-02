import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// The two tablet apps, server and client, have the same version and signing key as the phone app.
val signing = Properties().apply { rootProject.file("signing.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }
val phone = file("../app/build.gradle.kts").readText()
fun fromPhone(key: String) = Regex("$key = \"?([0-9.]+)").find(phone)!!.groupValues[1]

// The same server program as on Windows, from server/. Another processor type for a test: -Pabis=x86_64
val abis = (findProperty("abis") as String? ?: "arm64-v8a,armeabi-v7a").split(",")
val programs = layout.buildDirectory.dir("server")

android {
    namespace = "com.crescendotime.attendancetime.server"
    // Google Play asks for Android 16. The APKs from GitHub stay as they were tested.
    val play = gradle.startParameter.taskNames.any { it.endsWith("Play") }
    compileSdk = if (play) 36 else 35
    defaultConfig {
        applicationId = "com.crescendotime.attendancetime.server"
        minSdk = 29
        targetSdk = if (play) 36 else 35
        buildConfigField("boolean", "SELF_UPDATE", "true")
        versionCode = fromPhone("versionCode").toInt()
        versionName = fromPhone("versionName")
    }
    // Two apps from one code base, which install beside each other. The server keeps the
    // list; the client helps with a list kept elsewhere (src/client drops what only a server needs).
    flavorDimensions += "role"
    productFlavors {
        create("server") { dimension = "role"; manifestPlaceholders["label"] = "Attendance Server" }
        create("client") { dimension = "role"; applicationId = "com.crescendotime.attendancetime.client"; manifestPlaceholders["label"] = "Attendance Client" }
    }
    signingConfigs {
        if (signing.isNotEmpty()) create("release") {
            storeFile = rootProject.file(signing.getProperty("storeFile"))
            storePassword = signing.getProperty("storePassword")
            keyAlias = signing.getProperty("keyAlias")
            keyPassword = signing.getProperty("keyPassword")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
        // The bundles for Google Play (bundleServerPlay, bundleClientPlay): Play updates them, so they may not update themselves.
        create("play") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            buildConfigField("boolean", "SELF_UPDATE", "false")
        }
    }
    buildFeatures { buildConfig = true }
    // Icons, logo and colours are the phone app's.
    sourceSets["main"].res.srcDirs("src/main/res", "../app/src/main/res")
    sourceSets["main"].jniLibs.srcDirs(programs)
    // The update page's download and install, the phone app's too.
    sourceSets["main"].java.srcDir("../shared/java")
    // Unpacked on install, because Android can only start a program that is a real file.
    packaging { jniLibs { useLegacyPackaging = true; keepDebugSymbols += "**/libattendance.so" } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    lint { checkReleaseBuilds = false }
}

// Needs Go, and the Android NDK (ANDROID_NDK_HOME, or the newest one installed in the SDK).
fun clang(): File {
    val ndks = File(androidComponents.sdkComponents.sdkDirectory.get().asFile, "ndk").listFiles().orEmpty().filter { it.isDirectory }
    val newest = ndks.maxByOrNull { it.name.split(".").fold(0L) { n, part -> n * 100_000_000 + (part.toLongOrNull() ?: 0) } }
    val ndk = System.getenv("ANDROID_NDK_HOME")?.let(::File) ?: newest ?: throw GradleException("The tablet app needs the Android NDK. Install it with the SDK Manager.")
    return File(ndk, "toolchains/llvm/prebuilt").listFiles().orEmpty().map { File(it, "bin") }.flatMap { listOf(File(it, "clang.exe"), File(it, "clang")) }.firstOrNull { it.isFile }
        ?: throw GradleException("No compiler in the Android NDK at $ndk")
}
val buildServer = abis.map { abi ->
    val (arch, target) = when (abi) {
        "arm64-v8a" -> "arm64" to "aarch64-linux-android29"
        "armeabi-v7a" -> "arm" to "armv7a-linux-androideabi29"
        "x86_64" -> "amd64" to "x86_64-linux-android29"
        else -> throw GradleException("Unknown processor type $abi")
    }
    tasks.register<Exec>("buildServer-$abi") {
        val version = fromPhone("versionName")
        // Android only unpacks and runs files that are named like a library.
        val program = programs.get().file("$abi/libattendance.so").asFile
        workingDir = rootProject.file("../server")
        inputs.files(fileTree(workingDir) { include("*.go", "go.mod", "go.sum", "web/**") })
        inputs.property("version", version)
        outputs.file(program)
        environment("CGO_ENABLED" to "1", "GOOS" to "android", "GOARCH" to arch, "GOARM" to "7")
        doFirst { environment("CC", "\"${clang().invariantSeparatorsPath}\" --target=$target") }
        commandLine("go", "build", "-trimpath", "-buildmode=pie", "-ldflags", "-s -w -X main.version=$version -extldflags=-Wl,-z,max-page-size=16384", "-o", program.path, ".")
    }
}
// Programs for processor types that are not wanted this time.
val oldPrograms by tasks.registering(Delete::class) { delete(provider { programs.get().asFile.listFiles().orEmpty().filter { it.name !in abis } }) }
tasks.named("preBuild") { dependsOn(buildServer, oldPrograms) }
