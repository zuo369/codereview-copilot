plugins {
    java
    id("org.jetbrains.intellij") version "1.17.4"
}

group = "cn.csu.crc"
version = "0.1.0"

repositories {
    mavenCentral()
}

dependencies {
    implementation("com.fasterxml.jackson.core:jackson-databind:2.17.2")
    testImplementation("org.junit.jupiter:junit-jupiter:5.10.2")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(17))
    }
}

intellij {
    version.set("2023.3")
    type.set("IC")
}

tasks {
    compileJava {
        options.encoding = "UTF-8"
    }
    compileTestJava {
        options.encoding = "UTF-8"
    }
    patchPluginXml {
        sinceBuild.set("233")
        untilBuild.set("")
    }
    test {
        useJUnitPlatform()
        systemProperty("file.encoding", "UTF-8")
    }
    runIde {
        jvmArgs("-Xmx2048m")
    }
    // 市场检索索引与本地开发无关，跳过以缩短构建时间
    buildSearchableOptions {
        enabled = false
    }
}
