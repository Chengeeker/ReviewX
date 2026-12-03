pluginManagement {
    repositories {
        if (System.getenv("GITHUB_ACTIONS") != "true") {
            maven { url = java.net.URI("https://maven.aliyun.com/repository/google") }
            maven { url = java.net.URI("https://maven.aliyun.com/repository/public") }
            maven { url = java.net.URI("https://maven.aliyun.com/repository/gradle-plugin") }
        }
        google(); mavenCentral(); gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        exclusiveContent {
            forRepository { maven { url = java.net.URI("https://jitpack.io") } }
            filter { includeGroup("com.github.QWEA0") }
        }
        if (System.getenv("GITHUB_ACTIONS") != "true") {
            maven { url = java.net.URI("https://maven.aliyun.com/repository/google") }
            maven { url = java.net.URI("https://maven.aliyun.com/repository/public") }
        }
        google(); mavenCentral()
    }
}
rootProject.name = "ReviewX"
include(":app")
