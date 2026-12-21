// Spektrafilm for Android, e70771cf99e61481feb471d5c4ac827a488c73f6.
// Use the standalone engine sources only, with the CPU path on all ARM64 phones.
plugins { id("com.android.library") }

val engine = projectDir.resolve("src/main")
android {
    namespace = "com.spectrafilm.engine"
    compileSdk = 36
    ndkVersion = "28.2.13676358"
    defaultConfig {
        minSdk = 29
        ndk { abiFilters += "arm64-v8a" }
        externalNativeBuild.cmake.arguments += listOf("-DANDROID_STL=c++_shared", "-DSPK_ENABLE_VULKAN=OFF")
        consumerProguardFiles("rules.pro")
    }
    externalNativeBuild.cmake {
        path = engine.resolve("cpp/CMakeLists.txt")
        version = "3.22.1"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
}
