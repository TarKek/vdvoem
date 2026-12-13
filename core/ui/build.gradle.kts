import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.multiplatform")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
}

kotlin {
    androidTarget {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }
    iosArm64()
    iosSimulatorArm64()
    iosX64()

    sourceSets {
        commonMain.dependencies {
            // Контракт настроек оформления — часть публичного API общей темы.
            api(project(":core:domain"))
            api(compose.runtime)
            api(compose.ui)
            api(compose.foundation)
            // Версию Material 3 выбирает CMP 1.9.3; Expressive API не используются.
            api(compose.material3)
            api(compose.materialIconsExtended)
            api(compose.components.uiToolingPreview)
            api("org.jetbrains.compose.ui:ui-backhandler:1.9.3")
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.8.1")
        }
        androidMain.dependencies {
            implementation("androidx.activity:activity-compose:1.9.3")
            implementation("androidx.core:core-ktx:1.13.1")
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        val androidUnitTest by getting {
            kotlin.srcDir("src/test/java")
            // Retain the cancelled experiment's local test without compiling it.
            kotlin.exclude("**/GlassMaterialTest.kt")
            dependencies {
                implementation("junit:junit:4.13.2")
                implementation(kotlin("test-junit"))
            }
        }
    }
}

android {
    namespace = "app.vdvoem.core.ui"
    compileSdk = 35

    defaultConfig {
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    sourceSets["main"].manifest.srcFile("src/androidMain/AndroidManifest.xml")
    // Legacy UI copies remain on disk; migrated components live in commonMain.
    sourceSets["main"].java.setSrcDirs(listOf("src/androidMain/java"))
    // Tests in src/test/java are selected by androidUnitTest above; avoid AGP
    // adding the same directory again without its cancelled-test exclusion.
    sourceSets["test"].java.setSrcDirs(listOf("src/androidUnitTest/java"))

    buildFeatures {
        compose = true
    }
}

dependencies {
    add("debugImplementation", compose.uiTooling)
}
