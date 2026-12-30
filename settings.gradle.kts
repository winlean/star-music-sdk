// Star Music SDK — 独立协议与客户端 SDK 仓库。
// 仓库地址统一维护在 gradle/repositories.txt，这里只列 key，顺序即查找优先级。

pluginManagement {
    repositories {
        val repoCatalog = rootDir.resolve("gradle/repositories.txt").readLines()
            .map { it.substringBefore('#').trim() }
            .filter { it.contains('=') }
            .associate { it.substringBefore('=').trim() to it.substringAfter('=').trim() }
        val useChinaMirrors = providers.environmentVariable("GITHUB_ACTIONS").orNull != "true"
        if (useChinaMirrors) {
            listOf("aliyun-plugins", "aliyun-public", "aliyun-google", "google", "jetbrains-cache", "winlean-level")
                .forEach { maven(repoCatalog.getValue(it)) }
        } else {
            google {
                mavenContent {
                    includeGroupAndSubgroups("androidx")
                    includeGroupAndSubgroups("com.android")
                    includeGroupAndSubgroups("com.google")
                }
            }
            listOf("google-maven-central", "jetbrains-cache", "winlean-level")
                .forEach { maven(repoCatalog.getValue(it)) }
            mavenCentral()
            gradlePluginPortal()
        }
    }
}

val localMavenRepo = providers.gradleProperty("localMavenRepo").orNull

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_PROJECT)
    repositories {
        mavenLocal()
        if (localMavenRepo != null) {
            maven { url = uri(file(localMavenRepo)) }
        }
        val repoCatalog = rootDir.resolve("gradle/repositories.txt").readLines()
            .map { it.substringBefore('#').trim() }
            .filter { it.contains('=') }
            .associate { it.substringBefore('=').trim() to it.substringAfter('=').trim() }
        val useChinaMirrors = providers.environmentVariable("GITHUB_ACTIONS").orNull != "true"
        if (useChinaMirrors) {
            listOf("winlean-maven", "winlean-level", "maven-central", "zxhhyj", "jetbrains-cache", "google")
                .forEach { maven(repoCatalog.getValue(it)) }
        } else {
            google {
                mavenContent {
                    includeGroupAndSubgroups("androidx")
                    includeGroupAndSubgroups("com.android")
                    includeGroupAndSubgroups("com.google")
                }
            }
            listOf("google-maven-central", "maven-central", "winlean-maven", "winlean-level", "jetbrains-cache", "zxhhyj")
                .forEach { maven(repoCatalog.getValue(it)) }
        }
    }
}

rootProject.name = "star-music-sdk"

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

include(":sdk:star-music-protocol")
include(":sdk:star-music-sdk")
