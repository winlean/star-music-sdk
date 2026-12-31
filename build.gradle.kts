import com.zxhhyj.level.rules.coroutines.NoGlobalScopeRule
import com.zxhhyj.level.rules.coroutines.NoSwallowCancellationRule
import com.zxhhyj.level.rules.coroutines.NonCancellableCleanupRule
import com.zxhhyj.level.rules.safety.NoCatchThrowableRule
import com.zxhhyj.level.rules.safety.NoDivByZeroRule
import com.zxhhyj.level.rules.safety.RequireAndCheckRule
import com.zxhhyj.level.gradle.LevelExtension
// Star Music SDK — 协议与客户端 SDK 根构建脚本
import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication

plugins {
    alias(libs.plugins.kotlinMultiplatform) apply false
    alias(libs.plugins.androidKotlinMultiplatformLibrary) apply false
    alias(libs.plugins.kotlinSerialization) apply false
    alias(libs.plugins.level) apply false
}

subprojects {
    plugins.withId("org.jetbrains.kotlin.multiplatform") {
        apply(plugin = "com.zxhhyj.level")
        dependencies {
            add("levelImplementation", libs.level.rule.noSwallowCancellation)
            add("levelImplementation", libs.level.rule.noGlobalScope)
            add("levelImplementation", libs.level.rule.nonCancellableCleanup)
            add("levelImplementation", libs.level.rule.noCatchThrowable)
            add("levelImplementation", libs.level.rule.noDivByZero)
            add("levelImplementation", libs.level.rule.requireAndCheck)
        }

        extensions.configure<LevelExtension>("level") {
            rules {
                enable(NoSwallowCancellationRule.noSwallowCancellation)
                enable(NoGlobalScopeRule.noGlobalScope)
                enable(NonCancellableCleanupRule.nonCancellableCleanup)
                enable(NoCatchThrowableRule.noCatchThrowable)
                enable(NoDivByZeroRule.noDivByZero)
                enable(RequireAndCheckRule.requireAndCheck)
            }
        }
    }
}

// 发布版本：优先 -PreleaseVersion，其次 v* / sdk-v* tag，本地回退 0.0.0。
val sdkVersion = providers.gradleProperty("releaseVersion").orNull
    ?: providers.environmentVariable("GITHUB_REF_NAME").orNull
        ?.takeIf {
            providers.environmentVariable("GITHUB_REF_TYPE").orNull == "tag" &&
                (it.startsWith("sdk-v") || it.startsWith("v"))
        }
        ?.let { if (it.startsWith("sdk-v")) it.removePrefix("sdk-v") else it.removePrefix("v") }
    ?: "0.0.0"

val stagingRepository = providers.gradleProperty("stagingRepository").orNull?.let { rootProject.file(it) }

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
                url.set("https://github.com/winlean/star-music-sdk")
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
                    url.set("https://github.com/winlean/star-music-sdk")
                    connection.set("scm:git:https://github.com/winlean/star-music-sdk.git")
                    developerConnection.set("scm:git:ssh://git@github.com/winlean/star-music-sdk.git")
                }
            }
        }
        if (stagingRepository != null) {
            publishing.repositories.maven {
                name = "staging"
                url = stagingRepository.toURI()
            }
        }
    }
}

if (stagingRepository != null) {
    tasks.register("stageReleaseArtifacts") {
        group = "publishing"
        description = "Stages Star Music protocol and client SDK publications to -PstagingRepository."
        dependsOn(
            ":sdk:star-music-protocol:publishAllPublicationsToStagingRepository",
            ":sdk:star-music-sdk:publishAllPublicationsToStagingRepository",
        )
    }
}