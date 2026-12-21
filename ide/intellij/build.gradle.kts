plugins {
    java
    id("org.jetbrains.intellij.platform") version "2.2.1"
}

group = "io.github.marcelomamorim"
version = "0.2.0"

repositories {
    mavenCentral()
    intellijPlatform { defaultRepositories() }
}

dependencies {
    intellijPlatform { intellijIdeaCommunity("2024.3.5") }
}

java { toolchain { languageVersion.set(JavaLanguageVersion.of(21)) } }

intellijPlatform {
    pluginConfiguration {
        ideaVersion { sinceBuild = "243" }
    }
}
