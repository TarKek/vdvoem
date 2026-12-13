plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.library")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

kotlin {
    androidTarget {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }
    iosArm64()
    iosSimulatorArm64()
    iosX64()

    sourceSets {
        commonMain.dependencies {
            api(compose.runtime)
            api(compose.ui)
            api(compose.components.resources)
            api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.8.1")
            api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
            api("org.jetbrains.kotlinx:kotlinx-datetime:0.7.1")
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

android {
    namespace = "app.vdvoem.core.domain"
    compileSdk = 35

    defaultConfig {
        minSdk = 26
    }

    // Keep legacy files locally without compiling duplicate commonMain types.
    // KMP's Kotlin roots also include generated Compose sources; retain them.
    sourceSets["main"].java.setSrcDirs(listOf("src/androidMain/java"))
    // Keep the outdated Android-only duplicate out; the settings/legacy JSON
    // contract is covered by the equivalent commonTest suite.
    sourceSets["test"].java.setSrcDirs(listOf("src/androidUnitTest/java"))

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

}
