import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    `maven-publish`
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    alias(libs.plugins.kotlinSerialization)
}

// 前后端通信协议层：只有 @Serializable 的线上类型、路径与字段限制。
// 规则（docs/module-naming.md §2 R1）：零项目依赖；外部只允许 kotlinx-serialization。
// 不要在这里引入 Ktor / Compose / Coil 或任何平台 API——鸿蒙与 wasm 也要编这一份源码。
// Client/server protocol layer: serializable wire types, paths, and field limits only.
// Rule R1: no project dependencies; only kotlinx-serialization is allowed. Never add Ktor, Compose,
// Coil, or platform APIs here: the ohos and wasm builds compile this same source set.
kotlin {
    android {
        namespace = "com.zxhhyj.music.protocol"
        compileSdk = 37
        minSdk = libs.versions.androidMinSdk.get().toInt()

        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }

        withHostTest {}
    }

    jvm {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }

    // 服务端原生只用 Linux 与 Windows。
    // :api 依赖本模块，所以这两个 target 必须在这里声明，否则 :server-native 的
    // linuxX64CompileKlibraries 会因为"No matching variant of project ':sdk:star-music-protocol'"失败。
    linuxX64()
    mingwX64()

    // 管理后台是 Compose Multiplatform 的 wasmJs 应用，与 :api / :server-native 共用同一份
    // 线上类型与路径常量，这样接口改了编译期就会红，而不是等联调时才发现。
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs {
        browser()
    }

    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.serialization.core)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.serialization.json)
        }
    }
}
