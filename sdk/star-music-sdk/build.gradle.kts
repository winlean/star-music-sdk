import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    `maven-publish`
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    alias(libs.plugins.kotlinSerialization)
}

// Star Music 云服务的客户端 SDK：认证、会话、曲库、播放与上传。
//
// 只依赖 :sdk:star-music-protocol 的线上类型与 kotlinx；HTTP 传输与会话存储由宿主注入，
// 因此同一份代码可以给 Android / 鸿蒙 / Web / JVM（后台、服务端脚本）复用。
// Client SDK for the Star Music cloud service: auth, session, library, playback and upload.
// Only :sdk:star-music-protocol wire types and kotlinx are used; the host injects transport and storage.
kotlin {
    android {
        namespace = "com.zxhhyj.starmusic.cloud"
        compileSdk = 37
        minSdk = libs.versions.androidMinSdk.get().toInt()
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
        withHostTest {}
    }

    jvm {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }

    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs { browser() }

    sourceSets {
        commonMain.dependencies {
            api(project(":sdk:star-music-protocol"))
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
