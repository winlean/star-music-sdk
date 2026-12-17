import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication

// 发布版本：-PreleaseVersion 优先；本地回退 0.0.0。
val sdkVersion = providers.gradleProperty("releaseVersion").orNull ?: "0.0.0"
val publishRepoUrl = providers.gradleProperty("publishRepoUrl").orNull
    ?: "https://maven.cnb.cool/zxhhyj.com/maven/-/packages/"
val publishPassword = providers.gradleProperty("publishPassword").orNull
    ?: providers.environmentVariable("CNB_TOKEN").orNull
val sdkModules = mapOf(
    ":sdk:star-music-protocol" to "star-music-protocol",
    ":sdk:star-music-sdk" to "star-music-sdk",
)

gradle.projectsEvaluated {
    sdkModules.forEach { (path, base) ->
        val sdkProject = findProject(path) ?: return@forEach
        sdkProject.group = "com.zxhhyj"
        sdkProject.version = sdkVersion
        val publishing = sdkProject.extensions.findByType(PublishingExtension::class.java) ?: return@forEach
        publishing.publications.withType(MavenPublication::class.java).forEach { publication ->
            val current = publication.artifactId
            val suffix = when {
                current == sdkProject.name -> ""
                current.startsWith("${sdkProject.name}-") -> current.removePrefix(sdkProject.name)
                else -> ""
            }
            val targetSuffix = when (suffix) {
                "-ohosarm64", "-ohos-arm64" -> "-arm64"
                else -> suffix
            }
            val renamed = "$base-ohos$targetSuffix"
            publication.artifactId = renamed
            publication.pom {
                name.set(renamed)
                description.set(
                    when (base) {
                        "star-music-protocol" -> "Star Music wire protocol for OpenHarmony (ohosArm64)."
                        "star-music-sdk" -> "Star Music client SDK for OpenHarmony (ohosArm64)."
                        else -> "Star Music OpenHarmony module."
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
                url = uri(publishRepoUrl)
                if (publishPassword != null && publishRepoUrl.startsWith("http")) {
                    credentials {
                        username = "cnb"
                        password = publishPassword
                    }
                }
            }
        }
    }
}

tasks.register("publishSdkOhosToCnb") {
    group = "publishing"
    description = "Publishes Star Music SDK OpenHarmony artifacts to CNB Maven."
    dependsOn(
        ":sdk:star-music-protocol:publishAllPublicationsToCnbRepository",
        ":sdk:star-music-sdk:publishAllPublicationsToCnbRepository",
    )
}
