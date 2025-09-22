plugins {
    id("java")
    id("org.jetbrains.kotlin.jvm") version "2.1.0"
    id("org.jetbrains.intellij.platform") version "2.5.0"
    kotlin("plugin.serialization") version "2.1.0"
}

group = "com.anthropic.code.plugin"
version = "1.0.1-SNAPSHOT"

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
    
    // 移除协程依赖，使用IntelliJ平台提供的协程支持
    // IntelliJ 2025.1内置了协程支持，不需要额外依赖
    
    // WebSocket客户端支持
    implementation("org.java-websocket:Java-WebSocket:1.5.3")
    // JSON处理支持
    implementation("com.google.code.gson:gson:2.10.1")
    
    // Kotlinx Serialization支持
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.0")
    
    // Ktor服务器依赖（降级到与协程1.6.4兼容的版本）
    implementation("io.ktor:ktor-server-core:2.2.4")
    implementation("io.ktor:ktor-server-cio:2.2.4")
    implementation("io.ktor:ktor-server-websockets:2.2.4")
    
    // MCP SDK - 可能需要使用其他版本或者暂时注释掉
    // implementation("io.modelcontextprotocol:kotlin-sdk-server:0.6.0")
    // 暂时创建一个简化的MCP Server接口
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
