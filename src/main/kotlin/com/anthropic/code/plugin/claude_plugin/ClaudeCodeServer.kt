package com.anthropic.code.plugin.claude_plugin

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.ProjectManager
import com.intellij.openapi.application.ApplicationInfo
import org.java_websocket.WebSocket
import org.java_websocket.handshake.ClientHandshake
import org.java_websocket.server.WebSocketServer
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.io.File
import java.nio.file.Paths
import com.google.gson.Gson
import com.google.gson.JsonObject
import kotlinx.coroutines.*
import java.util.concurrent.ConcurrentHashMap
import java.security.SecureRandom
import java.util.Base64

@Service(Service.Level.APP)
class ClaudeCodeServer {
    private val logger = Logger.getInstance(ClaudeCodeServer::class.java)
    private var webSocketServer: WebSocketServerImpl? = null
    private var serverPort: Int = 0
    private val gson = Gson()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val activeConnections = ConcurrentHashMap<WebSocket, String>()
    private val authToken = generateAuthToken()

    companion object {
        fun getInstance(): ClaudeCodeServer {
            return ApplicationManager.getApplication().getService(ClaudeCodeServer::class.java)
        }
        
        private fun generateAuthToken(): String {
            val random = SecureRandom()
            val bytes = ByteArray(64)
            random.nextBytes(bytes)
            return Base64.getEncoder().encodeToString(bytes)
        }
    }

    init {
        // 在插件启动时自动启动服务器
        scope.launch {
            startServer()
        }
    }

    private suspend fun startServer() {
        withContext(Dispatchers.IO) {
            try {
                // 查找可用端口
                serverPort = findAvailablePort()
                
                // 创建WebSocket服务器
                webSocketServer = WebSocketServerImpl(InetSocketAddress("localhost", serverPort))
                webSocketServer?.start()
                
                logger.info("Claude Code WebSocket服务器已启动，端口: $serverPort")
                
                // 创建连接信息文件
                createConnectionFile()
                
            } catch (e: Exception) {
                logger.error("启动Claude Code服务器失败", e)
            }
        }
    }

    private fun findAvailablePort(): Int {
        // 从推荐端口范围开始查找可用端口
        for (port in 55335..55400) {
            try {
                ServerSocket(port).use {
                    return port
                }
            } catch (e: Exception) {
                // 端口被占用，继续尝试下一个
            }
        }
        throw RuntimeException("无法找到可用端口")
    }

    private suspend fun createConnectionFile() {
        withContext(Dispatchers.IO) {
            try {
                // 获取所有打开的项目路径
                val openProjects = ProjectManager.getInstance().openProjects
                val projectPaths = mutableListOf<String>()
                
                openProjects.forEach { project ->
                    project.basePath?.let { path ->
                        // 确保路径格式正确，使用Unix风格的斜杠
                        val normalizedPath = path.replace("\\", "/")
                        // 如果是Windows路径，转换为/mnt格式（与Claude Code CLI兼容）
                        val claudePath = if (normalizedPath.matches(Regex("^[A-Za-z]:/.*"))) {
                            "/mnt/" + normalizedPath.substring(0, 1).lowercase() + normalizedPath.substring(2)
                        } else {
                            normalizedPath
                        }
                        projectPaths.add(claudePath)
                    }
                }
                
                // 如果没有打开的项目，使用当前工作目录
                if (projectPaths.isEmpty()) {
                    val workingDir = System.getProperty("user.dir").replace("\\", "/")
                    val claudePath = if (workingDir.matches(Regex("^[A-Za-z]:/.*"))) {
                        "/mnt/" + workingDir.substring(0, 1).lowercase() + workingDir.substring(2)
                    } else {
                        workingDir
                    }
                    projectPaths.add(claudePath)
                }
                
                // 创建Claude IDE配置目录 (正确的路径)
                val claudeDir = File(System.getProperty("user.home"), ".claude")
                val ideDir = File(claudeDir, "ide")
                ideDir.mkdirs()
                
                // 为每个项目路径创建连接配置
                projectPaths.forEachIndexed { index, projectPath ->
                    val connectionConfig = JsonObject().apply {
                        // workspaceFolders 数组格式
                        val workspaceFolders = com.google.gson.JsonArray()
                        workspaceFolders.add(projectPath)
                        add("workspaceFolders", workspaceFolders)
                        
                        addProperty("pid", ProcessHandle.current().pid())
                        addProperty("ideName", "IntelliJ IDEA")
                        addProperty("transport", "ws")
                        addProperty("runningInWindows", System.getProperty("os.name").lowercase().contains("windows"))
                        addProperty("authToken", authToken)
                        addProperty("port", serverPort)
                        // 添加时间戳和版本信息
                        addProperty("timestamp", System.currentTimeMillis())
                        addProperty("version", "1.0.0")
                    }
                    
                    // 为每个项目创建单独的.lock文件
                    val lockFileName = if (projectPaths.size == 1) {
                        "${serverPort}.lock"
                    } else {
                        "${serverPort}_${index}.lock"
                    }
                    
                    val lockFile = File(ideDir, lockFileName)
                    lockFile.writeText(gson.toJson(connectionConfig))
                    
                    logger.info("Claude IDE连接文件已创建: ${lockFile.absolutePath}")
                    logger.info("项目路径: $projectPath")
                }
                
                logger.info("认证令牌: ${authToken.take(20)}...")
                logger.info("共创建 ${projectPaths.size} 个连接配置文件")
                logger.info("Claude Code CLI可使用 /ide 命令连接到此IDE实例")
                
                // 输出连接文件内容供调试
                projectPaths.forEachIndexed { index, path ->
                    logger.debug("项目 ${index + 1}: $path")
                }
                
            } catch (e: Exception) {
                logger.error("创建Claude IDE连接文件失败", e)
            }
        }
    }

    fun stopServer() {
        try {
            webSocketServer?.stop()
            webSocketServer = null
            
            // 清理连接文件
            cleanupConnectionFiles()
            
            logger.info("Claude Code服务器已停止")
        } catch (e: Exception) {
            logger.error("停止服务器失败", e)
        }
    }

    private fun cleanupConnectionFiles() {
        try {
            val claudeDir = File(System.getProperty("user.home"), ".claude")
            val ideDir = File(claudeDir, "ide")
            
            if (ideDir.exists()) {
                // 清理当前端口对应的所有.lock文件
                val lockFiles = ideDir.listFiles { _, name ->
                    name.startsWith("${serverPort}") && name.endsWith(".lock")
                }
                
                lockFiles?.forEach { file ->
                    try {
                        file.delete()
                        logger.info("已清理Claude IDE连接文件: ${file.name}")
                    } catch (e: Exception) {
                        logger.debug("清理连接文件时出错: ${file.name}", e)
                    }
                }
                
                // 清理可能的孤儿.lock文件（PID不匹配的）
                val allLockFiles = ideDir.listFiles { _, name ->
                    name.endsWith(".lock")
                }
                
                allLockFiles?.forEach { file ->
                    try {
                        val config = gson.fromJson(file.readText(), JsonObject::class.java)
                        if (config.has("pid")) {
                            val pid = config.get("pid").asLong
                            // 检查进程是否还在运行
                            if (!ProcessHandle.of(pid).isPresent) {
                                file.delete()
                                logger.info("已清理孤儿连接文件: ${file.name} (PID: $pid)")
                            }
                        }
                    } catch (e: Exception) {
                        logger.debug("清理连接文件时出错: ${file.name}", e)
                    }
                }
            }
        } catch (e: Exception) {
            logger.error("清理Claude IDE连接文件失败", e)
        }
    }

    private inner class WebSocketServerImpl(address: InetSocketAddress) : WebSocketServer(address) {
        
        override fun onOpen(conn: WebSocket, handshake: ClientHandshake) {
            logger.info("Claude Code客户端已连接: ${conn.remoteSocketAddress}")
            
            // 检查认证头
            val authHeader = handshake.getFieldValue("Authorization")
            if (authHeader != null && authHeader == "Bearer $authToken") {
                activeConnections[conn] = "authenticated"
                logger.info("客户端认证成功")
                
                // 发送欢迎消息
                val welcomeMessage = JsonObject().apply {
                    addProperty("type", "welcome")
                    addProperty("message", "Connected to IntelliJ IDEA Claude Code Plugin")
                    addProperty("version", "1.0.0")
                    addProperty("authenticated", true)
                }
                conn.send(gson.toJson(welcomeMessage))
            } else {
                activeConnections[conn] = "pending_auth"
                logger.warn("客户端连接但未提供有效认证")
                
                // 要求认证
                val authRequest = JsonObject().apply {
                    addProperty("type", "auth_required")
                    addProperty("message", "Authentication required")
                }
                conn.send(gson.toJson(authRequest))
            }
        }

        override fun onClose(conn: WebSocket, code: Int, reason: String, remote: Boolean) {
            logger.info("Claude Code客户端连接关闭: $reason (code: $code)")
            activeConnections.remove(conn)
        }

        override fun onMessage(conn: WebSocket, message: String) {
            logger.info("收到Claude Code消息: ${message.take(100)}...")
            
            try {
                val messageObj = gson.fromJson(message, JsonObject::class.java)
                handleClaudeMessage(conn, messageObj)
            } catch (e: Exception) {
                logger.error("处理Claude Code消息失败", e)
                logger.error("原始消息: $message")
                sendErrorResponse(conn, "Invalid message format: ${e.message}")
            }
        }

        override fun onError(conn: WebSocket?, ex: Exception) {
            logger.error("WebSocket服务器错误", ex)
        }

        override fun onStart() {
            logger.info("WebSocket服务器已启动，监听端口: $serverPort")
        }
    }

    private fun handleClaudeMessage(conn: WebSocket, message: JsonObject) {
        try {
            val type = message.get("type")?.asString ?: "unknown"
            val connectionStatus = activeConnections[conn]
            
            // 处理认证消息
            if (type == "auth" && connectionStatus == "pending_auth") {
                val token = message.get("token")?.asString
                if (token == authToken) {
                    activeConnections[conn] = "authenticated"
                    logger.info("客户端通过消息认证成功")
                    
                    val authSuccess = JsonObject().apply {
                        addProperty("type", "auth_success")
                        addProperty("message", "Authentication successful")
                    }
                    conn.send(gson.toJson(authSuccess))
                } else {
                    logger.warn("客户端认证失败")
                    sendErrorResponse(conn, "Invalid authentication token")
                    conn.close()
                }
                return
            }
            
            // 检查是否已认证
            if (connectionStatus != "authenticated") {
                sendErrorResponse(conn, "Authentication required")
                return
            }
            
            when (type) {
                "ping" -> {
                    // 心跳响应
                    val pong = JsonObject().apply {
                        addProperty("type", "pong")
                        addProperty("timestamp", System.currentTimeMillis())
                    }
                    conn.send(gson.toJson(pong))
                }
                
                "execute_command" -> {
                    // 执行IDE命令
                    handleExecuteCommand(conn, message)
                }
                
                "get_project_info" -> {
                    // 获取项目信息
                    handleGetProjectInfo(conn)
                }
                
                else -> {
                    logger.warn("未知的消息类型: $type")
                    sendErrorResponse(conn, "Unknown message type: $type")
                }
            }
        } catch (e: Exception) {
            logger.error("处理Claude消息失败", e)
            sendErrorResponse(conn, "Internal error: ${e.message}")
        }
    }

    private fun handleExecuteCommand(conn: WebSocket, message: JsonObject) {
        // 这里可以扩展处理具体的IDE命令
        val command = message.get("command")?.asString
        logger.info("执行命令: $command")
        
        val response = JsonObject().apply {
            addProperty("type", "command_result")
            addProperty("success", true)
            addProperty("message", "Command executed: $command")
        }
        conn.send(gson.toJson(response))
    }

    private fun handleGetProjectInfo(conn: WebSocket) {
        val currentProject = ProjectManager.getInstance().openProjects.firstOrNull()
        
        val response = JsonObject().apply {
            addProperty("type", "project_info")
            addProperty("projectName", currentProject?.name ?: "Unknown")
            addProperty("projectPath", currentProject?.basePath ?: "Unknown")
            addProperty("ideVersion", ApplicationInfo.getInstance().fullVersion)
        }
        conn.send(gson.toJson(response))
    }

    private fun sendErrorResponse(conn: WebSocket, error: String) {
        val errorResponse = JsonObject().apply {
            addProperty("type", "error")
            addProperty("message", error)
        }
        conn.send(gson.toJson(errorResponse))
    }

    fun getServerInfo(): String {
        return if (webSocketServer?.address != null) {
            "WebSocket服务器运行在端口 $serverPort，活跃连接: ${activeConnections.size}"
        } else {
            "WebSocket服务器未启动"
        }
    }
    
    /**
     * 发送消息到连接的Claude Code客户端
     */
    fun sendMessageToClaudeCode(message: String): Boolean {
        return try {
            val authenticatedConnections = activeConnections.filter { it.value == "authenticated" }
            
            if (authenticatedConnections.isEmpty()) {
                logger.warn("没有已认证的Claude Code连接")
                return false
            }
            
            // 发送消息到所有已认证的连接
            authenticatedConnections.keys.forEach { connection ->
                try {
                    val messageObj = JsonObject().apply {
                        addProperty("type", "message_from_ide")
                        addProperty("content", message)
                        addProperty("timestamp", System.currentTimeMillis())
                    }
                    connection.send(gson.toJson(messageObj))
                } catch (e: Exception) {
                    logger.error("发送消息到连接失败", e)
                }
            }
            
            logger.info("消息已发送到 ${authenticatedConnections.size} 个 Claude Code 连接")
            true
            
        } catch (e: Exception) {
            logger.error("发送消息到Claude Code失败", e)
            false
        }
    }
    
    /**
     * 获取详细的连接状态信息
     */
    fun getDetailedStatus(): String {
        val sb = StringBuilder()
        sb.append("WebSocket服务器: ")
        if (webSocketServer?.address != null) {
            sb.append("运行在端口 $serverPort\n")
            sb.append("活跃连接: ${activeConnections.size}\n")
            
            val authenticatedCount = activeConnections.count { it.value == "authenticated" }
            sb.append("已认证连接: $authenticatedCount\n")
            
            // 显示连接文件信息
            try {
                val claudeDir = File(System.getProperty("user.home"), ".claude")
                val ideDir = File(claudeDir, "ide")
                if (ideDir.exists()) {
                    val lockFiles = ideDir.listFiles { _, name -> 
                        name.startsWith("${serverPort}") && name.endsWith(".lock")
                    }
                    sb.append("连接文件: ${lockFiles?.size ?: 0} 个\n")
                    lockFiles?.forEach { file ->
                        sb.append(" - ${file.name}\n")
                    }
                }
            } catch (e: Exception) {
                sb.append("连接文件检查失败: ${e.message}\n")
            }
        } else {
            sb.append("未启动\n")
        }
        
        return sb.toString()
    }
}