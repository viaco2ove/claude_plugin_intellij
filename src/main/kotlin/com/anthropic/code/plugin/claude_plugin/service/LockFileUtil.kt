package com.anthropic.code.plugin.claude_plugin.service

import com.intellij.openapi.application.ApplicationInfo
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.module.ModuleManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.ModuleRootManager
import com.intellij.openapi.util.SystemInfo
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.net.ServerSocket
import java.security.SecureRandom
import java.util.*

/**
 * Lock文件工具类，完全兼容官方Claude Code插件格式
 * 负责创建、管理和清理.claude/ide目录下的lock文件
 */
object LockFileUtil {
    private val logger = Logger.getInstance(LockFileUtil::class.java)
    private val secureRandom = SecureRandom()

    /**
     * 生成与官方插件格式完全一致的authToken
     * 使用Base64编码的64字节随机数据
     */
    private fun generateAuthToken(): String {
        val bytes = ByteArray(64)
        secureRandom.nextBytes(bytes)
        // 使用标准Base64编码（带=填充），匹配官方格式
        return Base64.getEncoder().encodeToString(bytes)
    }

    /**
     * 查找可用端口
     */
    fun findAvailablePort(): Int {
        return try {
            val socket = ServerSocket(0)
            val port = socket.localPort
            socket.close()
            port
        } catch (e: Exception) {
            logger.warn("查找可用端口失败，使用默认端口范围", e)
            // 如果失败，在常用范围内随机选择
            (55000..65000).random()
        }
    }

    /**
     * 创建符合官方格式的lock文件
     * @param port WebSocket服务器端口
     * @param project IntelliJ项目实例
     * @return 创建的lock文件内容，如果失败返回null
     */
    fun createLockFile(port: Int, project: Project): LockFileJsonContent? {
        return try {
            val lockFileDir = ensureLockFileDirectory()
            val lockFile = File(lockFileDir, "$port.lock")
            
            // 收集工作空间文件夹，匹配官方插件行为
            val workspaceFolders = collectWorkspaceFolders(project)
            
            if (workspaceFolders.isEmpty()) {
                logger.warn("无法获取项目工作空间文件夹")
                return null
            }
            
            val contents = LockFileJsonContent(
                workspaceFolders = workspaceFolders,
                pid = ProcessHandle.current().pid(),
                ideName = ApplicationInfo.getInstance().versionName,
                transport = "ws",
                runningInWindows = SystemInfo.isWindows,
                authToken = generateAuthToken(),
                host = "localhost",
                port = port,
                timestamp = System.currentTimeMillis(),
                version = "1.0.0"
            )
            
            // 写入lock文件
            val json = Json { prettyPrint = false }
            lockFile.writeText(json.encodeToString(contents))
            
            logger.info("✅ Lock文件已创建: ${lockFile.absolutePath}")
            logger.info("📁 工作空间文件夹: $workspaceFolders")
            logger.info("🔌 服务端口: $port")
            
            contents
        } catch (e: Exception) {
            logger.error("创建lock文件失败", e)
            null
        }
    }

    /**
     * 收集项目的工作空间文件夹
     * 匹配官方插件的行为：同时包含Unix和Windows格式路径
     */
    private fun collectWorkspaceFolders(project: Project): List<String> {
        val workspaceFolders = mutableSetOf<String>()
        
        // 添加项目根目录（同时添加Windows和Unix格式）
        project.basePath?.let { basePath ->
            // 添加Unix风格路径（WSL兼容）
            val unixPath = convertToUnixPath(basePath)
            workspaceFolders.add(unixPath)
            
            // 添加Windows原始路径（如果在Windows环境且路径不同）
            if (SystemInfo.isWindows && basePath != unixPath) {
                workspaceFolders.add(basePath)
            }
        }
        
        // 添加额外的模块内容根目录（如果存在）
        try {
            val moduleManager = ModuleManager.getInstance(project)
            moduleManager.modules.forEach { module ->
                val moduleRootManager = ModuleRootManager.getInstance(module)
                moduleRootManager.contentRoots.forEach { contentRoot ->
                    val path = contentRoot.path
                    val projectPath = project.basePath
                    
                    // 只添加不在项目根目录下的内容根
                    if (projectPath == null || !path.startsWith(projectPath)) {
                        workspaceFolders.add(convertToUnixPath(path))
                        if (SystemInfo.isWindows) {
                            workspaceFolders.add(path)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            logger.warn("收集模块内容根失败", e)
        }
        
        return workspaceFolders.toList().sorted()
    }

    /**
     * 确保lock文件目录存在
     */
    private fun ensureLockFileDirectory(): File {
        val homeDir = System.getProperty("user.home")
        val lockFileDir = File(homeDir, ".claude/ide")
        
        if (!lockFileDir.exists()) {
            if (lockFileDir.mkdirs()) {
                logger.info("创建lock文件目录: ${lockFileDir.absolutePath}")
            } else {
                logger.warn("无法创建lock文件目录: ${lockFileDir.absolutePath}")
            }
        }
        
        return lockFileDir
    }

    /**
     * 删除指定端口的lock文件
     */
    fun deleteLockFile(port: Int) {
        try {
            val lockFileDir = ensureLockFileDirectory()
            val lockFile = File(lockFileDir, "$port.lock")
            
            if (lockFile.exists()) {
                if (lockFile.delete()) {
                    logger.info("🗑️ Lock文件已删除: ${lockFile.absolutePath}")
                } else {
                    logger.warn("无法删除lock文件: ${lockFile.absolutePath}")
                }
            }
        } catch (e: Exception) {
            logger.debug("删除lock文件时出错", e)
        }
    }

    /**
     * 清理所有过期的lock文件
     */
    fun cleanupExpiredLockFiles() {
        try {
            val lockFileDir = ensureLockFileDirectory()
            val currentTime = System.currentTimeMillis()
            val expireTime = 24 * 60 * 60 * 1000L // 24小时
            
            lockFileDir.listFiles { file ->
                file.name.endsWith(".lock")
            }?.forEach { file ->
                try {
                    if (currentTime - file.lastModified() > expireTime) {
                        if (file.delete()) {
                            logger.debug("清理过期lock文件: ${file.name}")
                        }
                    }
                } catch (e: Exception) {
                    logger.debug("清理lock文件失败: ${file.name}", e)
                }
            }
        } catch (e: Exception) {
            logger.debug("清理过期lock文件时出错", e)
        }
    }

    /**
     * 将Windows路径转换为Unix风格路径（WSL兼容）
     * 例如: D:\Users\... -> /mnt/d/Users/...
     */
    private fun convertToUnixPath(path: String): String {
        val normalizedPath = path.replace("\\", "/")
        
        // 检查是否为Windows绝对路径（如 C: 或 D:）
        return if (normalizedPath.matches(Regex("^[A-Za-z]:.*"))) {
            "/mnt/" + normalizedPath.substring(0, 1).lowercase() + normalizedPath.substring(2)
        } else {
            normalizedPath
        }
    }

    /**
     * 验证lock文件是否有效
     */
    fun validateLockFile(port: Int): Boolean {
        return try {
            val lockFileDir = ensureLockFileDirectory()
            val lockFile = File(lockFileDir, "$port.lock")
            
            if (!lockFile.exists()) {
                return false
            }
            
            val content = lockFile.readText()
            val json = Json { ignoreUnknownKeys = true }
            val lockContent = json.decodeFromString<LockFileJsonContent>(content)
            
            // 验证关键字段
            lockContent.port == port && 
            lockContent.authToken.isNotBlank() &&
            lockContent.workspaceFolders.isNotEmpty()
        } catch (e: Exception) {
            logger.warn("验证lock文件失败: $port", e)
            false
        }
    }
}