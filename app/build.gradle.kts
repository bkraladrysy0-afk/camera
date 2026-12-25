import java.io.File
import org.gradle.api.JavaVersion
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    // أبقِ إضافاتك الحالية هنا (مثل compose / ksp / google-services) بنفس الأسماء الموجودة في مشروعك
}

android {
    namespace = "com.videx.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.videx.app"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }

    val rootKeystore = rootProject.file("debug.keystore")
    val homeKeystore = File(System.getProperty("user.home"), ".android/debug.keystore")
    val resolvedDebugKeystore = when {
        rootKeystore.exists() -> rootKeystore
        homeKeystore.exists() -> homeKeystore
        else -> rootKeystore
    }

    signingConfigs {
        create("debugConfig") {
            storeFile = resolvedDebugKeystore
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("debugConfig")
            isMinifyEnabled = false
            isShrinkResources = false
        }
        getByName("release") {
            signingConfig = signingConfigs.getByName("debugConfig")
            isMinifyEnabled = false
            isShrinkResources = false
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
        resources {
            excludes += setOf(
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE",
                "META-INF/LICENSE.txt",
                "META-INF/NOTICE",
                "META-INF/NOTICE.txt"
            )
        }
    }

    // فعّل هذا القسم فقط إذا أردت APK أصغر في GitHub Actions على أجهزة 64-bit
    // splits {
    //     abi {
    //         isEnable = true
    //         reset()
    //         include("arm64-v8a")
    //         isUniversalApk = false
    //     }
    // }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    // الصق هنا كتلة dependencies الكاملة من ملفك الأصلي دون حذف أي مكتبة
}
