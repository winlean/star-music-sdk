// Star Music SDK — 协议与客户端 SDK 根构建脚本
import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication

plugins {
    alias(libs.plugins.kotlinMultiplatform) apply false
    alias(libs.plugins.androidKotlinMultiplatformLibrary) apply false
    alias(libs.plugins.kotlinSerialization) apply false
}

// 发布版本：优先 -PreleaseVersion，其次 sdk-v* tag，本地回退 0.0.0。
val sdkVersion = providers.gradleProperty("releaseVersion").orNull
    ?: providers.environmentVariable("CNB_BRANCH").orNull
        ?.takeIf { providers.environmentVariable("CNB_IS_TAG").orNull == "true" && it.startsWith("sdk-v") }
        ?.removePrefix("sdk-v")
    ?: "0.0.0"

val sdkModulePaths = setOf(":sdk:star-music-protocol", ":sdk:star-music-sdk")
gradle.projectsEvaluated {
    sdkModulePaths.forEach { path ->
        val sdkProject = project(path)
        sdkProject.group = "com.zxhhyj"
        sdkProject.version = sdkVersion
        val publishing = sdkProject.extensions.findByType(PublishingExtension::class.java) ?: return@forEach
        publishing.publications.withType(MavenPublication::class.java).configureEach {
            val moduleName = sdkProject.name
            pom {
                name.set(moduleName)
                description.set(
                    when (moduleName) {
                        "star-music-protocol" -> "Star Music wire protocol types, paths and field limits."
                        "star-music-sdk" -> "Star Music client SDK for auth, library, playback and upload."
                        else -> "Star Music SDK module."
                    }
                )
                url.set("https://cnb.cool/zxhhyj.com/star-music-sdk")
                developers {
                    developer {
                        id.set("zxhhyj")
                        name.set("zxhhyj")
                    }
                }
                licenses {
                    license {
                        name.set("Apache License 2.0")
                        url.set("https://www.apache.org/licenses/LICENSE-2.0")
                    }
                }
                scm {
                    url.set("https://cnb.cool/zxhhyj.com/star-music-sdk")
                    connection.set("scm:git:https://cnb.cool/zxhhyj.com/star-music-sdk.git")
                    developerConnection.set("scm:git:https://cnb.cool/zxhhyj.com/star-music-sdk.git")
                }
            }
        }
        publishing.repositories {
            maven {
                name = "cnb"
                url = uri(
                    providers.gradleProperty("publishRepoUrl").orNull
                        ?: "https://maven.cnb.cool/zxhhyj.com/maven/-/packages/"
                )
                val secret = providers.gradleProperty("publishPassword").orNull
                    ?: providers.environmentVariable("CNB_TOKEN").orNull
                if (secret != null) {
                    credentials {
                        username = providers.gradleProperty("publishUsername").orNull ?: "cnb"
                        password = secret
                    }
                }
            }
        }
    }
}

tasks.register("publishSdkToCnb") {
    group = "publishing"
    description = "Publishes the Star Music protocol and client SDK to CNB Maven."
    dependsOn(
        ":sdk:star-music-protocol:publishAllPublicationsToCnbRepository",
        ":sdk:star-music-sdk:publishAllPublicationsToCnbRepository",
    )
}
