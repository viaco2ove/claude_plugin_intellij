package com.anthropic.code.plugin.claude_plugin.service

import com.anthropic.code.plugin.claude_plugin.mcp.tools.ToolManager
import com.anthropic.code.plugin.claude_plugin.mcp.notifications.NotificationManager
import com.anthropic.code.plugin.claude_plugin.startup.ClaudeCodeServer
import com.intellij.openapi.components.Service
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.Disposable
import io.modelcontextprotocol.kotlin.sdk.server.Server

/**
 * 官方兼容的MCPService实现
 * 完全重新设计，匹配官方插件架构
 * 
 * 核心职责：
 * 1. 管理MCP服务器生命周期
 * 2. 统一端口管理（与ClaudeCodeServer协调）
 * 3. 工具注册和验证
 * 4. Lock文件管理
 */
@Service(Service.Level.PROJECT)
class MCPService(private val project: Project) : Disposable {
    private val logger = Logger.getInstance(MCPService::class.java)
    private val _mcpServerInfos = mutableMapOf<Server, McpServerInfo>()
    
    val mcpServerInfos: Map<Server, McpServerInfo> get() = _mcpServerInfos
    
    // 与ClaudeCodeServer共享端口
    private var sharedPort: Int = 0
    private var isInitialized: Boolean = false
    
    /**
     * 启动MCP服务
     * 与ClaudeCodeServer协调端口使用
     */
    fun start() {
        logger.info("🚀 启动MCPService，项目: ${project.name}")
        
        if (isInitialized) {
            logger.warn("MCPService已经初始化，跳过重复启动")
            return
        }
        
        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                initializeWithClaudeCodeServer()
            } catch (e: Exception) {
                logger.error("MCPService初始化失败", e)
            }
        }
    }
    
    /**
     * 与ClaudeCodeServer协调初始化
     */
    private fun initializeWithClaudeCodeServer() {
        val claudeCodeServer = ClaudeCodeServer.getInstance()
        var retryCount = 0
        val maxRetries = 15 // 最多等待15秒
        
        while (retryCount < maxRetries && !isInitialized) {
            try {
                Thread.sleep(1000) // 每秒检查一次
                
                val currentPort = claudeCodeServer.getServerPort()
                logger.info("尝试获取ClaudeCodeServer端口: $currentPort (重试 ${retryCount + 1}/$maxRetries)")
                
                if (currentPort > 0) {
                    sharedPort = currentPort
                    logger.info("✅ 成功获取共享端口: $sharedPort")
                    
                    // 创建MCP服务器实例
                    if (createMCPServerInstance()) {
                        isInitialized = true
                        logger.info("🎯 MCPService初始化完成")
                        break
                    }
                } else {
                    logger.debug("ClaudeCodeServer端口还未准备好，当前值: $currentPort")
                }
            } catch (e: Exception) {
                logger.warn("尝试获取端口失败: ${e.message}")
            }
            
            retryCount++
        }
        
        if (!isInitialized) {
            logger.error("❌ MCPService初始化失败：无法获取有效端口")
            // 尝试独立端口
            fallbackToIndependentPort()
        }
    }
    
    /**
     * 回退到独立端口模式
     */
    private fun fallbackToIndependentPort() {
        try {
            sharedPort = LockFileUtil.findAvailablePort()
            logger.warn("🔄 回退到独立端口模式: $sharedPort")
            
            if (createMCPServerInstance()) {
                isInitialized = true
                logger.info("✅ 独立端口模式初始化成功")
            }
        } catch (e: Exception) {
            logger.error("独立端口模式也失败", e)
        }
    }
    
    /**
     * 创建MCP服务器实例
     */
    private fun createMCPServerInstance(): Boolean {
        return try {
            // 创建Lock文件
            val lockFileContents = LockFileUtil.createLockFile(sharedPort, project)
            if (lockFileContents == null) {
                logger.error("无法创建lock文件")
                return false
            }
            
            // 创建真正的MCP Server实例
            val mcpServer: Server = MCPServerImpl()
            
            // 创建ToolManager和NotificationManager
            val toolManager = ToolManager(this)
            val notificationManager = NotificationManager()
            
            // 创建完整的McpServerInfo
            val serverInfo = McpServerInfo(
                server = mcpServer,
                project = project,
                pid = ProcessHandle.current().pid(),
                toolManager = toolManager,
                notificationManager = notificationManager,
                lockFileContent = lockFileContents,
                authToken = lockFileContents.authToken,
                isStarted = false,
                port = sharedPort
            )
            
            // 注册所有MCP工具
            logger.info("🔧 开始注册MCP工具...")
            toolManager.addTools(project, mcpServer)
            
            // 启动MCP Server
            mcpServer.start()
            serverInfo.isStarted = true
            
            // 保存到Map中
            _mcpServerInfos[mcpServer] = serverInfo
            
            val registeredToolCount = serverInfo.getRegisteredToolCount()
            val toolsList = serverInfo.getRegisteredTools()
            
            logger.info("✅ MCP服务器创建成功:")
            logger.info("   📁 项目: ${project.name}")
            logger.info("   🔌 端口: $sharedPort")
            logger.info("   🔑 认证令牌: ${lockFileContents.authToken.take(16)}...")
            logger.info("   🛠️ 已注册工具数: $registeredToolCount")
            logger.info("   📋 工具列表: ${toolsList.joinToString(", ")}")
            
            true
        } catch (e: Exception) {
            logger.error("创建MCP服务器实例失败", e)
            false
        }
    }
    
    /**
     * 获取服务状态信息
     */
    fun getServiceStatus(): String {
        return buildString {
            appendLine("🔧 MCPService状态报告:")
            appendLine("   项目: ${project.name}")
            appendLine("   初始化状态: ${if (isInitialized) "✅ 已初始化" else "❌ 未初始化"}")
            appendLine("   共享端口: ${if (sharedPort > 0) sharedPort else "未设置"}")
            appendLine("   MCP服务器数量: ${_mcpServerInfos.size}")
            appendLine()
            
            _mcpServerInfos.values.forEachIndexed { index, serverInfo ->
                appendLine("📊 服务器 #${index + 1}:")
                appendLine(serverInfo.getStatusSummary())
                appendLine()
            }
        }
    }
    
    /**
     * 验证工具注册状态
     */
    fun validateToolRegistration(): Map<String, Boolean> {
        val expectedTools = setOf(
            "openDiff", "openFile", "close_tab", "open_files", 
            "get_all_opened_file_paths", "reformat_file", "getDiagnostics"
        )
        
        val validationResult = mutableMapOf<String, Boolean>()
        
        _mcpServerInfos.values.firstOrNull()?.let { serverInfo ->
            val registeredTools = serverInfo.getRegisteredTools()
            
            expectedTools.forEach { toolName ->
                validationResult[toolName] = registeredTools.contains(toolName)
            }
            
            logger.info("🔍 工具注册验证结果:")
            validationResult.forEach { (tool, registered) ->
                val status = if (registered) "✅" else "❌"
                logger.info("   $status $tool")
            }
        }
        
        return validationResult
    }
    
    /**
     * 获取指定工具的注册状态
     */
    fun isToolRegistered(toolName: String): Boolean {
        return _mcpServerInfos.values.any { it.isToolRegistered(toolName) }
    }
    
    /**
     * 获取所有已注册的工具
     */
    fun getAllRegisteredTools(): Set<String> {
        return _mcpServerInfos.values.flatMap { it.getRegisteredTools() }.toSet()
    }
    
    /**
     * 获取共享端口号
     */
    fun getSharedPort(): Int = sharedPort
    
    /**
     * 检查服务是否已准备好接受连接
     */
    fun isReadyForConnections(): Boolean {
        return isInitialized && _mcpServerInfos.values.any { it.isReadyForConnections() }
    }
    
    override fun dispose() {
        logger.info("🔄 正在清理MCPService资源...")
        
        try {
            // 清理lock文件
            if (sharedPort > 0) {
                LockFileUtil.deleteLockFile(sharedPort)
            }
        } catch (e: Exception) {
            logger.debug("删除lock文件失败", e)
        }
        
        // 停止所有MCP服务器
        try {
            _mcpServerInfos.keys.forEach { server ->
                try {
                    server.stop()
                } catch (e: Exception) {
                    logger.debug("停止MCP服务器失败", e)
                }
            }
            _mcpServerInfos.clear()
        } catch (e: Exception) {
            logger.debug("清理MCP资源失败", e)
        }
        
        // 清理过期lock文件
        try {
            LockFileUtil.cleanupExpiredLockFiles()
        } catch (e: Exception) {
            logger.debug("清理过期lock文件失败", e)
        }
        
        isInitialized = false
        logger.info("✅ MCPService资源清理完成")
    }
}