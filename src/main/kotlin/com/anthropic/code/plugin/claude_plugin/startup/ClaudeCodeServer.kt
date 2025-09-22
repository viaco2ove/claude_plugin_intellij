package com.anthropic.code.plugin.claude_plugin.startup

import com.anthropic.code.plugin.claude_plugin.mcp.models.CloseTabToolArgs
import com.anthropic.code.plugin.claude_plugin.mcp.models.GetDiagnosticsArgs
import com.anthropic.code.plugin.claude_plugin.mcp.models.OpenDiffToolArgs
import com.anthropic.code.plugin.claude_plugin.mcp.models.OpenFileArgs
import com.anthropic.code.plugin.claude_plugin.mcp.models.OpenFilesInEditorArgs
import com.anthropic.code.plugin.claude_plugin.mcp.models.ReformatFileArgs
import com.anthropic.code.plugin.claude_plugin.mcp.tools.DiagnosticTools
import com.anthropic.code.plugin.claude_plugin.mcp.tools.DiffTools
import com.anthropic.code.plugin.claude_plugin.mcp.tools.EditorTools
import com.anthropic.code.plugin.claude_plugin.mcp.tools.FileTools
import com.anthropic.code.plugin.claude_plugin.service.MCPService
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.intellij.openapi.application.ApplicationInfo
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.ProjectManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.java_websocket.WebSocket
import org.java_websocket.drafts.Draft
import org.java_websocket.handshake.ClientHandshake
import org.java_websocket.handshake.ServerHandshakeBuilder
import org.java_websocket.server.WebSocketServer
import java.io.File
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

@Service(Service.Level.APP)
class ClaudeCodeServer {
    private val logger = Logger.getInstance(ClaudeCodeServer::class.java)
    private var webSocketServer: WebSocketServerImpl? = null
    private var serverPort: Int = 0
    private val gson = Gson()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val activeConnections = ConcurrentHashMap<WebSocket, String>()
    private val authToken = generateAuthToken()
    // 移除toolManager字段，因为现在由MCPService管理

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

                // 注意：不再创建.lock文件，这由MCPService负责
                // 不再初始化MCP工具，这也由MCPService负责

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

    // 移除createConnectionFile和initializeMCPTools方法
    // 这些功能现在由MCPService负责

    fun stopServer() {
        try {
            webSocketServer?.stop()
            webSocketServer = null

            // 不再清理连接文件，这由MCPService负责

            logger.info("Claude Code服务器已停止")
        } catch (e: Exception) {
            logger.error("停止服务器失败", e)
        }
    }

    private inner class WebSocketServerImpl(address: InetSocketAddress) : WebSocketServer(address) {

        override fun onWebsocketHandshakeReceivedAsServer(conn: WebSocket, draft: Draft, request: ClientHandshake): ServerHandshakeBuilder {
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
            if (connectionStatus != "authenticated" && connectionStatus != "connected" && connectionStatus != "initialized") {
                logger.warn("拒绝未认证的请求: method=$method, 当前状态=$connectionStatus")
                sendMCPError(conn, message.get("id")?.asString ?: "0", -32600, "Not authenticated")
                return
            }

            //官方插件是使用mcp sdk 自动处理消息的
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

                "tools/list" -> {
                    // MCP工具列表
                    handleToolsList(conn, message)
                }

                "tools/call" -> {
                    // MCP工具调用
                    handleToolCall(conn, message)
                }

                // 兼容旧格式
                "execute_command" -> handleExecuteCommand(conn, message)
                "get_project_info" -> handleGetProjectInfo(conn)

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
    
    fun getServerPort(): Int = serverPort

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
            sb.append("连接是打开claude code 终端才触发的")
            sb.append("连接不上的连接时禁用claude code 官方插件 清掉C:\\Users\\xxx\\.claude\\ide  下的lock 文件重启ide")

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
     * 处理资源列表请求
     *   Resources 是MCP协议中Claude可以读取的数据源，包括：
     *
     *   1. 文件内容 - 项目中的代码文件、配置文件
     *   2. 项目结构 - 目录树、模块信息
     *   3. 文档 - API文档、README、注释
     *   4. 动态数据 - 数据库内容、API响应、日志文件
     *   5. 元数据 - Git信息、依赖关系、构建状态
     *
     */
    private fun handleResourcesList(conn: WebSocket, message: JsonObject) {
        try {
            val messageId = message.get("id")?.asString ?: "0"

            // 返回空的资源列表，因为我们主要关注工具功能
            val response = JsonObject().apply {
                addProperty("jsonrpc", "2.0")
                addProperty("id", messageId)

                val result = JsonObject().apply {
                    add("resources", JsonArray())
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

    /**
     * 处理MCP工具调用
     */
    private fun handleToolCall(conn: WebSocket, message: JsonObject) {
        scope.launch {
            try {
                val messageId = message.get("id")?.asString ?: "0"
                val params = message.getAsJsonObject("params")

                if (params == null) {
                    sendMCPError(conn, messageId, -32602, "Missing params in tool call")
                    return@launch
                }

                val toolName = params.get("name")?.asString
                val arguments = params.getAsJsonObject("arguments")

                if (toolName == null) {
                    sendMCPError(conn, messageId, -32602, "Missing tool name")
                    return@launch
                }

                // 获取当前项目
                val currentProject = ProjectManager.getInstance().openProjects.firstOrNull()
                if (currentProject == null) {
                    sendMCPError(conn, messageId, -32603, "No project is currently open")
                    return@launch
                }

                logger.info("=== MCP工具调用开始 ===")
                logger.info("工具名称: $toolName")
                logger.info("参数: $arguments")
                logger.info("当前项目: ${currentProject.name}")

                // 调用相应的工具处理方法
                val result = when (toolName) {
                    "openFile" -> {
                        logger.info("准备调用handleOpenFileCall")
                        handleOpenFileCall(currentProject, arguments)
                    }
                    "close_tab" -> {
                        logger.info("准备调用handleCloseTabCall")
                        handleCloseTabCall(currentProject, arguments)
                    }
                    "open_files" -> {
                        logger.info("准备调用handleOpenFilesCall")
                        handleOpenFilesCall(currentProject, arguments)
                    }
                    "get_all_opened_file_paths" -> {
                        logger.info("准备调用handleGetOpenedFilesCall")
                        handleGetOpenedFilesCall(currentProject)
                    }
                    "reformat_file" -> {
                        logger.info("准备调用handleReformatFileCall")
                        handleReformatFileCall(currentProject, arguments)
                    }
                    "getDiagnostics" -> {
                        logger.info("准备调用handleGetDiagnosticsCall")
                        handleGetDiagnosticsCall(currentProject, arguments)
                    }
                    "openDiff" -> {
                        logger.info("准备调用handleOpenDiffCall")
                        handleOpenDiffCall(currentProject, arguments)
                    }
                    "closeAllDiffTabs" -> {
                        logger.info("准备调用handleCloseAllDiffTabsCall")
                        handleCloseAllDiffTabsCall(currentProject)
                    }
                    else -> {
                        logger.warn("未知的工具: $toolName")
                        sendMCPError(conn, messageId, -32601, "Unknown tool: $toolName")
                        return@launch
                    }
                }

                // 发送成功响应
                val response = JsonObject().apply {
                    addProperty("jsonrpc", "2.0")
                    addProperty("id", messageId)
                    add("result", result)
                }

                if (conn.isOpen) {
                    conn.send(gson.toJson(response))
                    logger.info("工具调用完成: $toolName")
                }

            } catch (e: Exception) {
                logger.error("处理工具调用失败", e)
                val messageId = message.get("id")?.asString ?: "0"
                sendMCPError(conn, messageId, -32603, "Tool execution failed: ${e.message}")
            }
        }
    }

    private suspend fun handleOpenFileCall(project: Project, arguments: JsonObject?): JsonObject {
        return try {
            // 解析参数并调用FileTools
            val filePath = arguments?.get("filePath")?.asString ?: throw IllegalArgumentException("Missing filePath")
            val preview = arguments.get("preview")?.asBoolean ?: false
            val startText = arguments.get("startText")?.asString
            val endText = arguments.get("endText")?.asString
            val selectToEndOfLine = arguments.get("selectToEndOfLine")?.asBoolean ?: false
            val makeFrontmost = arguments.get("makeFrontmost")?.asBoolean ?: false

            val args = OpenFileArgs(
                filePath, preview, startText, endText, selectToEndOfLine, makeFrontmost
            )

            val result = FileTools.handleOpenFile(project, args)
            // 转换kotlinx JsonObject到Gson JsonObject
            gson.fromJson(result.toString(), JsonObject::class.java)
        } catch (e: Exception) {
            logger.error("openFile工具调用失败", e)
            JsonObject().apply {
                addProperty("error", e.message)
            }
        }
    }

    private suspend fun handleCloseTabCall(project: Project, arguments: JsonObject?): JsonObject {
        return try {
            val filePath = arguments?.get("filePath")?.asString
            val tabName = arguments?.get("tab_name")?.asString
            
            if (filePath == null && tabName == null) {
                throw IllegalArgumentException("Either filePath or tab_name must be provided")
            }
            
            val args = CloseTabToolArgs(filePath, tabName)
            val result = FileTools.handleCloseTab(project, args)
            gson.fromJson(result.toString(), JsonObject::class.java)
        } catch (e: Exception) {
            logger.error("close_tab工具调用失败", e)
            JsonObject().apply {
                addProperty("error", e.message)
            }
        }
    }

    private suspend fun handleOpenFilesCall(project: Project, arguments: JsonObject?): JsonObject {
        return try {
            val filePathsArray = arguments?.getAsJsonArray("filePaths") ?: throw IllegalArgumentException("Missing filePaths")
            val filePaths = filePathsArray.map { it.asString }
            val args = OpenFilesInEditorArgs(filePaths)
            val result = FileTools.handleOpenFiles(project, args)
            gson.fromJson(result.toString(), JsonObject::class.java)
        } catch (e: Exception) {
            logger.error("open_files工具调用失败", e)
            JsonObject().apply {
                addProperty("error", e.message)
            }
        }
    }

    private suspend fun handleGetOpenedFilesCall(project: Project): JsonObject {
        return try {
            val result = FileTools.handleGetOpenedFiles(project)
            gson.fromJson(result.toString(), JsonObject::class.java)
        } catch (e: Exception) {
            logger.error("get_all_opened_file_paths工具调用失败", e)
            JsonObject().apply {
                addProperty("error", e.message)
            }
        }
    }

    private suspend fun handleReformatFileCall(project: Project, arguments: JsonObject?): JsonObject {
        return try {
            val filePath = arguments?.get("filePath")?.asString ?: throw IllegalArgumentException("Missing filePath")
            val args = ReformatFileArgs(filePath)
            val result = EditorTools.handleReformatFile(project, args)
            gson.fromJson(result.toString(), JsonObject::class.java)
        } catch (e: Exception) {
            logger.error("reformat_file工具调用失败", e)
            JsonObject().apply {
                addProperty("error", e.message)
            }
        }
    }

    private suspend fun handleGetDiagnosticsCall(project: Project, arguments: JsonObject?): JsonObject {
        return try {
            val uri = arguments?.get("uri")?.asString
            val args = GetDiagnosticsArgs(uri)
            val result = DiagnosticTools.handleGetDiagnostics(project, args)
            gson.fromJson(result.toString(), JsonObject::class.java)
        } catch (e: Exception) {
            logger.error("getDiagnostics工具调用失败", e)
            JsonObject().apply {
                addProperty("error", e.message)
            }
        }
    }

    private suspend fun handleOpenDiffCall(project: Project, arguments: JsonObject?): JsonObject {
        return try {
            logger.info("处理openDiff调用，参数: ${arguments?.toString()}")
            
            // 支持两种参数格式：Claude Code CLI 格式和标准MCP格式
            val filePath: String
            val originalContent: String
            val modifiedContent: String
            val tabName: String?
            
            if (arguments?.has("old_file_path") == true) {
                logger.info("检测到Claude Code CLI格式参数")
                // Claude Code CLI 格式
                filePath = arguments.get("old_file_path")?.asString 
                    ?: arguments.get("new_file_path")?.asString 
                    ?: throw IllegalArgumentException("Missing file path")
                logger.info("解析得到filePath: $filePath")
                    
                modifiedContent = arguments.get("new_file_contents")?.asString 
                    ?: throw IllegalArgumentException("Missing new_file_contents")
                logger.info("解析得到modifiedContent长度: ${modifiedContent.length}")
                    
                tabName = arguments.get("tab_name")?.asString
                logger.info("解析得到tabName: $tabName")
                
                // 从文件系统读取原始内容
                originalContent = try {
                    val file = java.io.File(filePath)
                    if (file.exists()) {
                        file.readText(Charsets.UTF_8)
                    } else {
                        logger.warn("原始文件不存在: $filePath，使用空字符串")
                        ""
                    }
                } catch (e: Exception) {
                    logger.warn("读取原始文件失败: $filePath，使用空字符串", e)
                    ""
                }
                
                logger.info("使用Claude Code CLI参数格式: filePath=$filePath, tabName=$tabName")
            } else {
                // 标准MCP格式
                filePath = arguments?.get("filePath")?.asString ?: throw IllegalArgumentException("Missing filePath")
                originalContent = arguments.get("originalContent")?.asString ?: throw IllegalArgumentException("Missing originalContent")
                modifiedContent = arguments.get("modifiedContent")?.asString ?: throw IllegalArgumentException("Missing modifiedContent")
                tabName = arguments.get("tabName")?.asString
                
                logger.info("使用标准MCP参数格式: filePath=$filePath, tabName=$tabName")
            }

            val args = OpenDiffToolArgs(
                filePath, originalContent, modifiedContent, tabName
            )
            logger.info("创建OpenDiffToolArgs: filePath=$filePath, originalLength=${originalContent.length}, modifiedLength=${modifiedContent.length}, tabName=$tabName")
            logger.info("准备调用DiffTools.handleOpenDiff...")
            val result = DiffTools.handleOpenDiff(project, args)
            logger.info("DiffTools.handleOpenDiff调用完成，结果: $result")
            gson.fromJson(result.toString(), JsonObject::class.java)
        } catch (e: Exception) {
            logger.error("openDiff工具调用失败", e)
            JsonObject().apply {
                addProperty("error", e.message)
            }
        }
    }

    private suspend fun handleCloseAllDiffTabsCall(project: Project): JsonObject {
        return try {
            val result = DiffTools.handleCloseAllDiffTabs(project)
            gson.fromJson(result.toString(), JsonObject::class.java)
        } catch (e: Exception) {
            logger.error("closeAllDiffTabs工具调用失败", e)
            JsonObject().apply {
                addProperty("error", e.message)
            }
        }
    }

    /**
     *
     * 处理MCP工具列表请求
     * 现在使用工具注册表，自动获取所有通过addTool注册的工具
     */
private fun handleToolsList(conn: WebSocket, message: JsonObject) {
        try {
            val messageId = message.get("id")?.asString ?: "0"
            
            // 确保MCP工具已注册
            ensureMCPToolsRegistered()
            
            // 从工具注册表获取所有已注册的工具，如果为空则使用手动定义的工具列表
            val tools = try {
                com.anthropic.code.plugin.claude_plugin.mcp.ToolRegistry.getAllToolsAsJsonArray()
            } catch (e: Exception) {
                logger.warn("无法从工具注册表获取工具，使用手动定义的列表", e)
                getManualToolsList()
            }
            
            val response = JsonObject().apply {
                addProperty("jsonrpc", "2.0")
                addProperty("id", messageId)
                add("result", JsonObject().apply {
                    add("tools", tools)
                })
            }

            if (conn.isOpen) {
                conn.send(gson.toJson(response))
                logger.info("已发送工具列表响应，包含 ${tools.size()} 个工具")
            }

        } catch (e: Exception) {
            logger.error("处理工具列表请求失败", e)
            val messageId = message.get("id")?.asString ?: "0"
            sendMCPError(conn, messageId, -32603, "Failed to get tools list: ${e.message}")
        }
    }
    
    /**
     * 确保MCP工具已注册（懒加载）
     */
    private fun ensureMCPToolsRegistered() {
        try {
            val currentProject = ProjectManager.getInstance().openProjects.firstOrNull()
            if (currentProject != null) {
                val mcpService = currentProject.getService(MCPService::class.java)
                if (mcpService != null && !mcpService.isReadyForConnections()) {
                    logger.info("MCPService未就绪，尝试启动...")
                    mcpService.start()
                    // 等待一段时间让工具注册完成
                    try {
                        Thread.sleep(1000)
                    } catch (e: InterruptedException) {
                        logger.debug("等待MCP工具注册时被中断", e)
                    }
                }
            }
        } catch (e: Exception) {
            logger.error("确保MCP工具注册时发生错误", e)
        }
    }
    
    /**
     * 手动定义的工具列表（作为备用方案）
     */
    private fun getManualToolsList(): JsonArray {
        return JsonArray().apply {
            // openFile
            add(JsonObject().apply {
                addProperty("name", "openFile")
                addProperty("description", "Opens the specified file in the IDE")
                add("inputSchema", JsonObject().apply {
                    addProperty("type", "object")
                    add("properties", JsonObject().apply {
                        add("filePath", JsonObject().apply { addProperty("type", "string") })
                        add("preview", JsonObject().apply { addProperty("type", "boolean") })
                        add("startText", JsonObject().apply { addProperty("type", "string") })
                        add("endText", JsonObject().apply { addProperty("type", "string") })
                        add("selectToEndOfLine", JsonObject().apply { addProperty("type", "boolean") })
                        add("makeFrontmost", JsonObject().apply { addProperty("type", "boolean") })
                    })
                    add("required", JsonArray().apply { add("filePath") })
                })
            })
            
            // close_tab
            add(JsonObject().apply {
                addProperty("name", "close_tab")
                addProperty("description", "Closes a tab in the IDE")
                add("inputSchema", JsonObject().apply {
                    addProperty("type", "object")
                    add("properties", JsonObject().apply {
                        add("filePath", JsonObject().apply { addProperty("type", "string") })
                    })
                    add("required", JsonArray().apply { add("filePath") })
                })
            })
            
            // closeAllDiffTabs
            add(JsonObject().apply {
                addProperty("name", "closeAllDiffTabs")
                addProperty("description", "Closes all diff tabs in the IDE")
                add("inputSchema", JsonObject().apply {
                    addProperty("type", "object")
                    add("properties", JsonObject())
                })
            })
            
            // open_files
            add(JsonObject().apply {
                addProperty("name", "open_files")
                addProperty("description", "Opens multiple files in the IDE")
                add("inputSchema", JsonObject().apply {
                    addProperty("type", "object")
                    add("properties", JsonObject().apply {
                        add("filePaths", JsonObject().apply {
                            addProperty("type", "array")
                            add("items", JsonObject().apply { addProperty("type", "string") })
                        })
                    })
                    add("required", JsonArray().apply { add("filePaths") })
                })
            })
            
            // get_all_opened_file_paths
            add(JsonObject().apply {
                addProperty("name", "get_all_opened_file_paths")
                addProperty("description", "Gets all opened file paths")
                add("inputSchema", JsonObject().apply {
                    addProperty("type", "object")
                    add("properties", JsonObject())
                })
            })
            
            // reformat_file
            add(JsonObject().apply {
                addProperty("name", "reformat_file")
                addProperty("description", "Reformats the specified file")
                add("inputSchema", JsonObject().apply {
                    addProperty("type", "object")
                    add("properties", JsonObject().apply {
                        add("filePath", JsonObject().apply { addProperty("type", "string") })
                    })
                    add("required", JsonArray().apply { add("filePath") })
                })
            })
            
            // getDiagnostics
            add(JsonObject().apply {
                addProperty("name", "getDiagnostics")
                addProperty("description", "Gets diagnostic information")
                add("inputSchema", JsonObject().apply {
                    addProperty("type", "object")
                    add("properties", JsonObject().apply {
                        add("uri", JsonObject().apply { addProperty("type", "string") })
                    })
                })
            })
            
            // openDiff
            add(JsonObject().apply {
                addProperty("name", "openDiff")
                addProperty("description", "Opens a diff view")
                add("inputSchema", JsonObject().apply {
                    addProperty("type", "object")
                    add("properties", JsonObject().apply {
                        add("filePath", JsonObject().apply { addProperty("type", "string") })
                        add("originalContent", JsonObject().apply { addProperty("type", "string") })
                        add("modifiedContent", JsonObject().apply { addProperty("type", "string") })
                        add("tabName", JsonObject().apply { addProperty("type", "string") })
                    })
                    add("required", JsonArray().apply { 
                        add("filePath")
                        add("originalContent") 
                        add("modifiedContent")
                    })
                })
            })
        }
    }
}