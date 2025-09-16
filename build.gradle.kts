plugins {
    id("java")
    id("org.jetbrains.kotlin.jvm") version "2.1.0"
    id("org.jetbrains.intellij.platform") version "2.5.0"
}

group = "com.anthropic.code.plugin"
version = "1.0-SNAPSHOT"

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

// Configure Gradle IntelliJ Plugin
// Read more: https://plugins.jetbrains.com/docs/intellij/tools-intellij-platform-gradle-plugin.html
dependencies {
    intellijPlatform {
        create("IC", "2025.1")
        testFramework(org.jetbrains.intellij.platform.gradle.TestFrameworkType.Platform)

        // 添加终端插件依赖
        bundledPlugin("org.jetbrains.plugins.terminal")
    }
    
    // 使用 IntelliJ 平台兼容的协程版本
    compileOnly("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.6.4")
    // WebSocket客户端支持
    implementation("org.java-websocket:Java-WebSocket:1.5.3")
    // JSON处理支持
    implementation("com.google.code.gson:gson:2.10.1")
}

intellijPlatform {
    pluginConfiguration {
        ideaVersion {
            sinceBuild = "251"
        }

        changeNotes = """
      Initial version
    """.trimIndent()
    }
}

tasks {
    // Set the JVM compatibility versions
    withType<JavaCompile> {
        sourceCompatibility = "17"
        targetCompatibility = "17"
    }
    withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile> {
        compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
    
    // 优化开发环境启动速度
    runIde {
        jvmArgs = jvmArgs?.plus(listOf(
            "-Xmx2048m",
            "-XX:+UseG1GC",
            "-XX:+UseStringDeduplication"
        )) ?: listOf(
            "-Xmx2048m",
            "-XX:+UseG1GC",
            "-XX:+UseStringDeduplication"
        )
    }
}
