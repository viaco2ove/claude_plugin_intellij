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
    private var mcpToolManager: MCPToolManager? = null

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
        // 从推荐端口范围开始查找可用端口（与Claude Code官方插件兼容）
        for (port in 55335..55400) {
            try {
                // 检查端口是否可用，但不占用
                ServerSocket(port).use { 
                    // socket会在use块结束时自动关闭
                }
                return port
            } catch (e: Exception) {
                // 端口被占用，继续尝试下一个
            }
        }
        throw RuntimeException("无法在55335-55400范围内找到可用端口")
    }

    private suspend fun createConnectionFile() {
        withContext(Dispatchers.IO) {
            try {
                // 获取所有打开的项目路径
                val openProjects = ProjectManager.getInstance().openProjects
                data class PathsPair(val native: String, val wsl: String)
                val projectPaths = mutableListOf<String>()
                fun toNativeSlash(p: String): String = p.replace("\\", "/")
                fun toWsl(p: String): String = if (p.matches(Regex("^[A-Za-z]:/.*"))) {
                    "/mnt/" + p.substring(0, 1).lowercase() + p.substring(2)
                } else p
                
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
                        // workspaceFolders 数组格式（同时包含 WSL 与 Windows 变体，提升匹配成功率）
                        val workspaceFolders = com.google.gson.JsonArray()
                        workspaceFolders.add(projectPath)
                        // 若为 WSL 风格路径，追加对应的 Windows 盘符路径
                        try {
                            val m = Regex("^/mnt/([a-z])/(.*)").find(projectPath)
                            if (m != null) {
                                val drive = m.groupValues[1].uppercase()
                                val rest = m.groupValues[2]
                                val windowsPath = "$drive:/$rest"
                                workspaceFolders.add(windowsPath)
                            }
                        } catch (_: Exception) { }
                        add("workspaceFolders", workspaceFolders)
                        
                        addProperty("pid", ProcessHandle.current().pid())
                        addProperty("ideName", "IntelliJ IDEA")
                        addProperty("transport", "ws")
                        addProperty("runningInWindows", System.getProperty("os.name").lowercase().contains("windows"))
                        addProperty("authToken", authToken)
                        addProperty("host", "localhost")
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
        
        override fun onWebsocketHandshakeReceivedAsServer(conn: WebSocket, draft: org.java_websocket.drafts.Draft, request: org.java_websocket.handshake.ClientHandshake): org.java_websocket.handshake.ServerHandshakeBuilder {
            logger.info("收到WebSocket握手请求")
            logger.info("请求的子协议: ${request.getFieldValue("Sec-WebSocket-Protocol")}")
            logger.info("请求的扩展: ${request.getFieldValue("Sec-WebSocket-Extensions")}")
            logger.info("User-Agent: ${request.getFieldValue("User-Agent")}")
            
            val handshakeResponse = super.onWebsocketHandshakeReceivedAsServer(conn, draft, request)
            
            // 如果客户端请求了特定的子协议，我们接受它
            val requestedProtocol = request.getFieldValue("Sec-WebSocket-Protocol")
            if (requestedProtocol != null) {
                logger.info("接受子协议: $requestedProtocol")
                handshakeResponse.put("Sec-WebSocket-Protocol", requestedProtocol)
            }
            
            return handshakeResponse
        }
        
        override fun onOpen(conn: WebSocket, handshake: ClientHandshake) {
            logger.info("Claude Code客户端已连接: ${conn.remoteSocketAddress}")
            
            // 检查认证头（多种可能的格式）
            val authHeader = handshake.getFieldValue("Authorization")
            val tokenHeader = handshake.getFieldValue("X-Auth-Token")
            
            logger.info("认证头: Authorization=${authHeader?.take(20)}..., X-Auth-Token=${tokenHeader?.take(20)}...")
            logger.info("期望的认证token: ${authToken.take(20)}...")
            
            // MCP协议不需要立即发送欢迎消息，等待客户端发起初始化
            activeConnections[conn] = "connected"
            logger.info("客户端连接成功，等待MCP初始化")
            
            // 认证可以通过header或后续消息进行
            var authenticated = false
            if (authHeader != null && authHeader == "Bearer $authToken") {
                authenticated = true
                logger.info("客户端通过Authorization头认证成功")
            } else if (tokenHeader == authToken) {
                authenticated = true
                logger.info("客户端通过X-Auth-Token头认证成功")
            }
            
            if (authenticated) {
                activeConnections[conn] = "authenticated"
            }
        }
        
        private fun sendWelcomeMessage(conn: WebSocket) {
            try {
                // 检查连接状态
                if (!conn.isOpen) {
                    logger.warn("连接未打开，无法发送欢迎消息")
                    return
                }
                
                val welcomeMessage = JsonObject().apply {
                    addProperty("type", "welcome")
                    addProperty("message", "Connected to IntelliJ IDEA Claude Code Plugin")
                    addProperty("version", "1.0.0")
                    addProperty("authenticated", true)
                }
                conn.send(gson.toJson(welcomeMessage))
                logger.info("欢迎消息已发送")
            } catch (e: Exception) {
                logger.warn("发送欢迎消息失败: ${e.message}")
                // 不重新抛出异常，避免中断连接流程
            }
        }

        override fun onClose(conn: WebSocket, code: Int, reason: String, remote: Boolean) {
            val connectionStatus = activeConnections[conn]
            logger.info("Claude Code客户端连接关闭: $reason (code: $code), 之前状态: $connectionStatus, remote: $remote")
            activeConnections.remove(conn)
        }

        override fun onMessage(conn: WebSocket, message: String) {
            logger.info("收到Claude Code消息: ${message.take(200)}...")
            
            try {
                val messageObj = gson.fromJson(message, JsonObject::class.java)
                logger.info("解析后的消息对象: $messageObj")
                handleClaudeMessage(conn, messageObj)
            } catch (e: Exception) {
                logger.error("处理Claude Code消息失败", e)
                logger.error("原始消息: $message")
                sendMCPError(conn, "0", -32700, "Parse error: ${e.message}")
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
            val method = message.get("method")?.asString ?: message.get("type")?.asString ?: "unknown"
            val connectionStatus = activeConnections[conn]
            
            logger.info("收到消息: method=$method, 连接状态=$connectionStatus")
            
            // MCP协议初始化
            if (method == "initialize") {
                handleMCPInitialize(conn, message)
                return
            }
            
            // 处理认证消息
            if (method == "auth" || method == "authenticate") {
                val token = message.get("token")?.asString ?: message.get("params")?.asJsonObject?.get("token")?.asString
                if (token == authToken) {
                    activeConnections[conn] = "authenticated"
                    logger.info("客户端通过消息认证成功")
                    
                    val authSuccess = JsonObject().apply {
                        addProperty("jsonrpc", "2.0")
                        addProperty("id", message.get("id")?.asString ?: "0")
                        addProperty("result", true)
                    }
                    if (conn.isOpen) {
                        conn.send(gson.toJson(authSuccess))
                    }
                } else {
                    logger.warn("客户端认证失败")
                    sendMCPError(conn, message.get("id")?.asString ?: "0", -32602, "Invalid authentication token")
                    conn.close()
                }
                return
            }
            
            // 检查是否已认证（对于需要认证的操作）
            if (connectionStatus != "authenticated" && connectionStatus != "connected") {
                sendMCPError(conn, message.get("id")?.asString ?: "0", -32600, "Not authenticated")
                return
            }
            
            when (method) {
                "ping" -> {
                    // 心跳响应
                    val pong = JsonObject().apply {
                        addProperty("jsonrpc", "2.0")
                        addProperty("id", message.get("id")?.asString ?: "0")
                        addProperty("result", "pong")
                    }
                    if (conn.isOpen) {
                        conn.send(gson.toJson(pong))
                    }
                }
                
                "tools/call" -> {
                    // MCP工具调用
                    handleMCPToolCall(conn, message)
                }
                
                "tools/list" -> {
                    // 获取可用的MCP工具列表
                    handleGetAvailableTools(conn, message)
                }
                
                "resources/list" -> {
                    // 获取可用资源列表
                    handleResourcesList(conn, message)
                }
                
                "notifications/initialized" -> {
                    // MCP 初始化完成通知
                    handleInitializedNotification(conn, message)
                }
                
                "ide_connected" -> {
                    // IDE 连接通知
                    handleIdeConnected(conn, message)
                }
                
                // 兼容旧格式
                "execute_command" -> handleExecuteCommand(conn, message)
                "get_project_info" -> handleGetProjectInfo(conn)
                "mcp_tool_call" -> handleMCPToolCall(conn, message)
                "get_available_tools" -> handleGetAvailableTools(conn)
                
                else -> {
                    logger.warn("未知的消息方法: $method")
                    sendMCPError(conn, message.get("id")?.asString ?: "0", -32601, "Method not found: $method")
                }
            }
        } catch (e: Exception) {
            logger.error("处理Claude消息失败", e)
            sendMCPError(conn, message.get("id")?.asString ?: "0", -32603, "Internal error: ${e.message}")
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
        if (conn.isOpen) {
            conn.send(gson.toJson(response))
        } else {
            logger.warn("连接已关闭，无法发送命令执行结果")
        }
    }

    private fun handleGetProjectInfo(conn: WebSocket) {
        val currentProject = ProjectManager.getInstance().openProjects.firstOrNull()
        
        val response = JsonObject().apply {
            addProperty("type", "project_info")
            addProperty("projectName", currentProject?.name ?: "Unknown")
            addProperty("projectPath", currentProject?.basePath ?: "Unknown")
            addProperty("ideVersion", ApplicationInfo.getInstance().fullVersion)
        }
        if (conn.isOpen) {
            conn.send(gson.toJson(response))
        } else {
            logger.warn("连接已关闭，无法发送项目信息")
        }
    }

    private fun sendErrorResponse(conn: WebSocket, error: String) {
        try {
            if (!conn.isOpen) {
                logger.warn("连接未打开，无法发送错误响应: $error")
                return
            }
            
            val errorResponse = JsonObject().apply {
                addProperty("type", "error")
                addProperty("message", error)
            }
            conn.send(gson.toJson(errorResponse))
        } catch (e: Exception) {
            logger.warn("发送错误响应失败: $error, 异常: ${e.message}")
        }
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
     * 支持发送到已认证(authenticated)和已初始化(initialized)的连接
     */
    fun sendMessageToClaudeCode(message: String): Boolean {
        return try {
            // 获取所有有效连接（已认证或已初始化）
            val validConnections = activeConnections.filter { 
                it.value == "authenticated" || it.value == "initialized" 
            }
            
            if (validConnections.isEmpty()) {
                logger.warn("没有有效的Claude Code连接")
                return false
            }
            
            logger.info("找到 ${validConnections.size} 个有效连接，开始发送消息")
            
            // 发送消息到所有有效连接
            var successCount = 0
            validConnections.keys.forEach { connection ->
                try {
                    if (connection.isOpen) {
                        // 使用官方格式的JSONRPCNotification
                        val messageObj = JsonObject().apply {
                            addProperty("jsonrpc", "2.0")
                            addProperty("method", "at_mentioned")  // 官方使用 "at_mentioned" 而不是 "notifications/at_mentioned"
                            val params = JsonObject().apply {
                                addProperty("filePath", message)  // message是at-mention引用
                                addProperty("timestamp", System.currentTimeMillis())
                            }
                            add("params", params)
                        }
                        val jsonMessage = gson.toJson(messageObj)
                        logger.info("发送官方格式at_mentioned通知: $message")
                        connection.send(jsonMessage)
                        successCount++
                    } else {
                        logger.warn("跳过未打开的连接")
                        // 从activeConnections中移除关闭的连接
                        activeConnections.remove(connection)
                    }
                } catch (e: Exception) {
                    logger.error("发送消息到连接失败", e)
                    // 如果是连接异常，也移除该连接
                    activeConnections.remove(connection)
                }
            }
            
            logger.info("消息已发送到 $successCount/${validConnections.size} 个 Claude Code 连接")
            successCount > 0
            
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

    /** 返回已认证的 CLI 客户端连接数量 */
    fun authenticatedConnectionCount(): Int {
        return try {
            activeConnections.count { it.value == "authenticated" }
        } catch (_: Exception) {
            0
        }
    }

    /** 是否存在至少一个已认证的 CLI 连接 */
    fun hasAuthenticatedConnection(): Boolean = authenticatedConnectionCount() > 0

    /** 返回已初始化的 CLI 客户端连接数量 */
    fun getInitializedConnectionCount(): Int {
        return try {
            activeConnections.count { it.value == "initialized" }
        } catch (_: Exception) {
            0
        }
    }

    /** 是否存在至少一个有效的 CLI 连接（已认证或已初始化） */
    fun hasValidConnection(): Boolean = authenticatedConnectionCount() > 0 || getInitializedConnectionCount() > 0

    /**
     * 处理MCP初始化
     */
    private fun handleMCPInitialize(conn: WebSocket, message: JsonObject) {
        try {
            logger.info("处理MCP初始化请求")
            
            val initResult = JsonObject().apply {
                addProperty("jsonrpc", "2.0")
                addProperty("id", message.get("id")?.asString ?: "0")
                
                val result = JsonObject().apply {
                    addProperty("protocolVersion", "2024-11-05")
                    
                    val capabilities = JsonObject().apply {
                        add("tools", JsonObject())
                        add("resources", JsonObject())
                    }
                    add("capabilities", capabilities)
                    
                    val serverInfo = JsonObject().apply {
                        addProperty("name", "IntelliJ IDEA Claude Code Plugin")
                        addProperty("version", "1.0.0")
                    }
                    add("serverInfo", serverInfo)
                }
                
                add("result", result)
            }
            
            if (conn.isOpen) {
                conn.send(gson.toJson(initResult))
                activeConnections[conn] = "initialized"
                logger.info("MCP初始化完成")
            }
            
        } catch (e: Exception) {
            logger.error("MCP初始化失败", e)
            sendMCPError(conn, message.get("id")?.asString ?: "0", -32603, "Initialization failed: ${e.message}")
        }
    }

    /**
     * 发送MCP错误响应
     */
    private fun sendMCPError(conn: WebSocket, id: String, code: Int, message: String) {
        try {
            if (!conn.isOpen) {
                logger.warn("连接已关闭，无法发送MCP错误: $message")
                return
            }
            
            val errorResponse = JsonObject().apply {
                addProperty("jsonrpc", "2.0")
                addProperty("id", id)
                
                val error = JsonObject().apply {
                    addProperty("code", code)
                    addProperty("message", message)
                }
                add("error", error)
            }
            
            conn.send(gson.toJson(errorResponse))
        } catch (e: Exception) {
            logger.warn("发送MCP错误响应失败: $message, 异常: ${e.message}")
        }
    }

    /**
     * 设置MCP工具管理器
     */
    fun setMCPToolManager(manager: MCPToolManager) {
        this.mcpToolManager = manager
    }

    /**
     * 处理MCP工具调用
     */
    private fun handleMCPToolCall(conn: WebSocket, message: JsonObject) {
        try {
            val params = message.getAsJsonObject("params")
            val toolName = params?.get("name")?.asString ?: message.get("tool")?.asString ?: ""
            val args = params?.getAsJsonObject("arguments") ?: message.getAsJsonObject("args") ?: JsonObject()
            val messageId = message.get("id")?.asString ?: "unknown"

            logger.info("处理MCP工具调用: $toolName (id: $messageId)")

            val toolManager = mcpToolManager
            if (toolManager == null) {
                logger.warn("MCP工具管理器未初始化")
                sendMCPError(conn, messageId, -32603, "MCP tool manager not available")
                return
            }

            // 异步处理工具调用
            scope.launch {
                try {
                    val result = toolManager.handleToolRequest(toolName, args)
                    
                    val response = JsonObject().apply {
                        addProperty("jsonrpc", "2.0")
                        addProperty("id", messageId)
                        add("result", result)
                    }
                    
                    if (conn.isOpen) {
                        conn.send(gson.toJson(response))
                        logger.info("MCP工具调用完成: $toolName")
                    } else {
                        logger.warn("连接已关闭，无法发送MCP工具结果: $toolName")
                    }
                    
                } catch (e: Exception) {
                    logger.error("MCP工具执行失败: $toolName", e)
                    sendMCPError(conn, messageId, -32603, "Tool execution failed: ${e.message}")
                }
            }
            
        } catch (e: Exception) {
            logger.error("处理MCP工具调用失败", e)
            val messageId = message.get("id")?.asString ?: "unknown"
            sendMCPError(conn, messageId, -32602, "Invalid tool call parameters: ${e.message}")
        }
    }

    /**
     * 处理获取可用工具列表
     */
    private fun handleGetAvailableTools(conn: WebSocket, message: JsonObject? = null) {
        try {
            val toolManager = mcpToolManager
            val messageId = message?.get("id")?.asString ?: "0"
            
            if (toolManager == null) {
                sendMCPError(conn, messageId, -32603, "MCP tool manager not available")
                return
            }

            val tools = toolManager.getAvailableTools()
            
            val response = JsonObject().apply {
                addProperty("jsonrpc", "2.0")
                addProperty("id", messageId)
                
                val result = JsonObject().apply {
                    add("tools", tools)
                }
                add("result", result)
            }
            
            if (conn.isOpen) {
                conn.send(gson.toJson(response))
                logger.info("已发送可用工具列表: ${tools.size()} 个工具")
            } else {
                logger.warn("连接已关闭，无法发送可用工具列表")
            }
            
        } catch (e: Exception) {
            logger.error("获取可用工具列表失败", e)
            val messageId = message?.get("id")?.asString ?: "0"
            sendMCPError(conn, messageId, -32603, "Failed to get available tools: ${e.message}")
        }
    }
    
    /**
     * 处理资源列表请求
     */
    private fun handleResourcesList(conn: WebSocket, message: JsonObject) {
        try {
            val messageId = message.get("id")?.asString ?: "0"
            
            // 返回空的资源列表，因为我们主要关注工具功能
            val response = JsonObject().apply {
                addProperty("jsonrpc", "2.0")
                addProperty("id", messageId)
                
                val result = JsonObject().apply {
                    add("resources", com.google.gson.JsonArray())
                }
                add("result", result)
            }
            
            if (conn.isOpen) {
                conn.send(gson.toJson(response))
                logger.info("已发送资源列表响应")
            }
            
        } catch (e: Exception) {
            logger.error("处理资源列表请求失败", e)
            val messageId = message.get("id")?.asString ?: "0"
            sendMCPError(conn, messageId, -32603, "Failed to get resources list: ${e.message}")
        }
    }
    
    /**
     * 处理MCP初始化完成通知
     */
    private fun handleInitializedNotification(conn: WebSocket, message: JsonObject) {
        try {
            logger.info("收到MCP初始化完成通知")
            // 这是一个通知，不需要响应
            // 可以在这里更新连接状态或执行其他初始化后的操作
        } catch (e: Exception) {
            logger.error("处理初始化完成通知失败", e)
        }
    }
    
    /**
     * 处理IDE连接通知
     */
    private fun handleIdeConnected(conn: WebSocket, message: JsonObject) {
        try {
            val params = message.getAsJsonObject("params")
            val pid = params?.get("pid")?.asLong
            logger.info("收到IDE连接通知，PID: $pid")
            
            // 这是一个通知，不需要响应
            // 可以在这里记录连接的CLI进程信息
        } catch (e: Exception) {
            logger.error("处理IDE连接通知失败", e)
        }
    }
}
