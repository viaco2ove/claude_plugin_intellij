package com.anthropic.code.plugin.claude_plugin

import com.anthropic.code.plugin.claude_plugin.codex.CodexToolWindow
import com.anthropic.code.plugin.claude_plugin.service.ClaudeCodeService
import com.anthropic.code.plugin.claude_plugin.service.MCPService
import com.anthropic.code.plugin.claude_plugin.settings.ClaudePluginSettings
import com.anthropic.code.plugin.claude_plugin.settings.ClaudePluginSettingsDialog
import com.anthropic.code.plugin.claude_plugin.startup.ClaudeCodeServer
import com.anthropic.code.plugin.claude_plugin.TerminalHelper
import com.anthropic.code.plugin.claude_plugin.TerminalAvailability
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.openapi.diagnostic.Logger
import com.intellij.ui.content.ContentFactory
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.wm.ToolWindowManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.awt.BorderLayout
import java.awt.FlowLayout
import javax.swing.*
import javax.swing.Timer

class ClaudeToolWindowFactory : ToolWindowFactory {
    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val claude = ClaudeToolWindow(project)
        val contentClaude = ContentFactory.getInstance().createContent(claude.getContent(), "Claude", false)
        toolWindow.contentManager.addContent(contentClaude)

        val codex = CodexToolWindow(project)
        // Bind the created instance to the per-project registry so actions read the same instance
        try {
            CodexToolWindow.setInstance(project, codex)
        } catch (_: Throwable) {
            // best-effort; don't block toolwindow creation
        }
        val contentCodex = ContentFactory.getInstance().createContent(codex.getContent(), "Codex", false)
        toolWindow.contentManager.addContent(contentCodex)
    }
}

class ClaudeToolWindow(private val project: Project) {
    private val logger = Logger.getInstance(ClaudeToolWindow::class.java)
    private val service = ClaudeCodeService.getInstance()
    private val server = ClaudeCodeServer.getInstance()
    private val mcpService = project.getService(MCPService::class.java)
    // 使用更兼容的协程作用域创建方式，避免平台冲突
    private val coroutineScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    
    private val connectButton = JButton("验证Claude Code")
    private val disconnectButton = JButton("重置")
    private val settingsButton = JButton("设置")
    private val terminalButton = JButton("Claude 终端")
    private val ideCheckButton = JButton("检查IDE连接")
    private val serverStatusButton = JButton("服务器状态")
    private val refreshButton = JButton("刷新状态")
    private val openProjectButton = JButton("打开项目目录")
    private val reconnectButton = JButton("重新连接服务器")
    private val testWebSocketButton = JButton("测试WebSocket")
    private val statusLabel = JLabel("状态: 未验证")
    private val chatArea = JTextArea(20, 50)

    init {
        setupUI()
        setupListeners()
        disconnectButton.isEnabled = false
        
        // 启动Claude Code WebSocket服务器
        startClaudeCodeServer()
        
        // 定期刷新状态
        Timer(10000) { // 每10秒刷新一次
            if (statusLabel.text.contains("已验证") || server.getServerInfo().contains("运行")) {
                SwingUtilities.invokeLater {
                    updateStatusLabel()
                }
            }
        }.start()
    }

    /**
     * 隐藏掉一些没啥用的功能
     */
    private fun hideSomeBtn() {
        disconnectButton.isVisible = false
        ideCheckButton.isVisible = false
        serverStatusButton.isVisible= false
        openProjectButton.isVisible= false
        reconnectButton.isVisible= false
        testWebSocketButton.isVisible= false
    }
    fun getContent(): JComponent {
        val panel = JPanel(BorderLayout())
        
        // 状态面板 - 第一行
        val statusPanel = JPanel(FlowLayout(FlowLayout.LEFT))
        statusPanel.add(statusLabel)
        
        // 连接控制面板 - 第二行
        val controlPanel = JPanel(FlowLayout(FlowLayout.LEFT))
        controlPanel.add(connectButton)
        controlPanel.add(disconnectButton)
        controlPanel.add(settingsButton)
        
        // 第三行 - 调试和连接工具
        val debugPanel = JPanel(FlowLayout(FlowLayout.LEFT))
        debugPanel.add(terminalButton)
        debugPanel.add(ideCheckButton)
        debugPanel.add(serverStatusButton)
        debugPanel.add(refreshButton)
        debugPanel.add(openProjectButton)
        debugPanel.add(reconnectButton)
        debugPanel.add(testWebSocketButton)
        
        // 合并顶部面板
        val topContainer = JPanel(BorderLayout())
        topContainer.add(statusPanel, BorderLayout.NORTH)
        topContainer.add(controlPanel, BorderLayout.CENTER)
        topContainer.add(debugPanel, BorderLayout.SOUTH)
        
        // 聊天区域
        chatArea.isEditable = false
        chatArea.wrapStyleWord = true
        chatArea.lineWrap = true
        val scrollPane = JScrollPane(chatArea)
        
        panel.add(topContainer, BorderLayout.NORTH)
        panel.add(scrollPane, BorderLayout.CENTER)

        hideSomeBtn()
        return panel
    }

    private fun setupUI() {
        chatArea.text = "欢迎使用Claude Code插件!\n\n" +
                "使用方法：\n" +
                "1. 点击'验证Claude Code'连接终端模式\n" +
                "2. 点击'Claude 终端'打开Claude Code终端\n" +
                "3. 在编辑器中右键选择'发送到Claude'发送代码\n\n"
        
        // 启动时显示服务器状态
        refreshConnectionStatus()
    }

    private fun setupListeners() {
        connectButton.addActionListener {
            // 终端模式：验证Claude命令
            appendToChatArea("正在验证Claude Code可用性...\n")
            
            Thread {
                val claudePath = findClaudeCommand()
                val success = service.startClaudeCode(claudePath)
                
                SwingUtilities.invokeLater {
                    appendToChatArea("检测到路径: $claudePath\n")
                    
                    if (success && service.isConnected()) {
                        connectButton.isEnabled = false
                        disconnectButton.isEnabled = true
                        statusLabel.text = "状态: 已验证"
                        appendToChatArea("Claude Code验证成功！现在可以发送消息。\n\n")
                    } else {
                        appendToChatArea("验证失败，请确保已安装Claude Code并添加到PATH环境变量\n\n")
                    }
                }
            }.start()
        }

        disconnectButton.addActionListener {
            service.stopClaudeCode()
            connectButton.isEnabled = true
            disconnectButton.isEnabled = false
            statusLabel.text = "状态: 未验证"
            appendToChatArea("已重置Claude Code状态\n\n")
        }
        
        settingsButton.addActionListener {
            val dialog = ClaudePluginSettingsDialog(project)
            dialog.show()
        }
        
        terminalButton.addActionListener {
            openClaudeTerminal()
        }
        
        ideCheckButton.addActionListener {
            checkIdeConnection()
        }
        
        serverStatusButton.addActionListener {
            showServerStatus()
        }
        
        refreshButton.addActionListener {
            refreshConnectionStatus()
        }
        
        openProjectButton.addActionListener {
            openProjectDirectory()
        }
        
        reconnectButton.addActionListener {
            reconnectWebSocketServer()
        }
        
        testWebSocketButton.addActionListener {
            testWebSocketConnection()
        }
    }

    private fun appendToChatArea(text: String) {
        SwingUtilities.invokeLater {
            chatArea.append(text)
            chatArea.caretPosition = chatArea.document.length
        }
    }
    
    private fun findClaudeCommand(): String {
        val settings = ClaudePluginSettings.getInstance()
        
        // 如果设置中有路径且不是默认值，直接使用
        if (settings.claudePath.isNotEmpty() && settings.claudePath != "claude") {
            return settings.claudePath
        }
        
        val isWindows = System.getProperty("os.name").lowercase().contains("windows")
        val possibleCommands = if (isWindows) {
            // 优先顺序：.cmd > .exe > .bat，避免选择到普通claude文件
            listOf("claude.cmd", "claude.exe", "claude.bat")
        } else {
            listOf("claude")
        }
        
        val pathSeparator = System.getProperty("path.separator")
        val pathEnv = System.getenv("PATH") ?: ""
        
        // 首先尝试直接执行命令（如果在PATH中）
        for (cmd in possibleCommands) {
            if (isValidClaudeCommand(cmd)) {
                return cmd
            }
        }
        
        // 如果直接执行失败，搜索PATH目录
        for (pathDir in pathEnv.split(pathSeparator)) {
            if (pathDir.isNotEmpty()) {
                for (cmd in possibleCommands) {
                    val fullPath = if (pathDir.endsWith("\\") || pathDir.endsWith("/")) {
                        pathDir + cmd
                    } else {
                        pathDir + System.getProperty("file.separator") + cmd
                    }
                    
                    val file = java.io.File(fullPath)
                    if (file.exists() && isValidExecutable(file)) {
                        if (isValidClaudeCommand(fullPath)) {
                            return fullPath
                        }
                    }
                }
            }
        }
        
        // 如果都找不到，返回默认命令
        return if (isWindows) "claude.cmd" else "claude"
    }
    
    private fun isValidExecutable(file: java.io.File): Boolean {
        if (!file.canExecute()) return false
        
        val fileName = file.name.lowercase()
        return fileName.endsWith(".exe") || 
               fileName.endsWith(".cmd") || 
               fileName.endsWith(".bat") ||
               !System.getProperty("os.name").lowercase().contains("windows")
    }
    
    private fun isValidClaudeCommand(command: String): Boolean {
        return try {
            val process = ProcessBuilder(command, "--version").start()
            val result = process.waitFor()
            result == 0
        } catch (e: Exception) {
            false
        }
    }
    
    private fun openClaudeTerminal() {
        println("DEBUG: openClaudeTerminal() 方法被调用") // 控制台日志
        
        try {
            appendToChatArea("🔄 正在启动Claude Code终端...\n")
            
            val claudePath = findClaudeCommand()
            appendToChatArea("🔍 检测到Claude命令: $claudePath\n")
            
            // 检查终端可用性
            val availability = TerminalHelper.checkTerminalAvailability(project)
            appendToChatArea("📋 终端可用性检查: $availability\n")
            
            if (availability != TerminalAvailability.READY) {
                appendToChatArea("❌ 终端不可用: ${availability.getHelpMessage()}\n")
                // 仍然复制命令到剪贴板作为备用
                try {
                    val clipboard = java.awt.Toolkit.getDefaultToolkit().systemClipboard
                    val stringSelection = java.awt.datatransfer.StringSelection(claudePath)
                    clipboard.setContents(stringSelection, null)
                    appendToChatArea("💾 命令已复制到剪贴板: $claudePath\n")
                    appendToChatArea("📝 请手动打开终端并粘贴执行\n\n")
                } catch (e: Exception) {
                    appendToChatArea("⚠️ 复制失败: ${e.message}\n\n")
                }
                return
            }
            
            appendToChatArea("✅ 终端可用，正在创建Claude专用终端...\n")
            
            // 使用EDT线程创建新的Claude终端，提供完整的错误处理
            ApplicationManager.getApplication().invokeLater {
                try {
                    appendToChatArea("📋 步骤1: 检查终端环境\n")
                    
                    // 先检查终端可用性
                    val terminalAvailability = TerminalHelper.checkTerminalAvailability(project)
                    when (terminalAvailability) {
                        TerminalAvailability.READY -> {
                            appendToChatArea("✅ 终端环境检查通过\n")
                        }
                        TerminalAvailability.NO_PLUGIN -> {
                            appendToChatArea("❌ 终端插件未安装或已禁用\n")
                            appendToChatArea("💡 请在设置中启用Terminal插件后重试\n")
                            provideFallbackSolution(claudePath)
                            return@invokeLater
                        }
                        TerminalAvailability.NOT_AVAILABLE -> {
                            appendToChatArea("❌ 终端功能当前不可用\n")
                            appendToChatArea("💡 请稍后重试或手动打开终端\n")
                            provideFallbackSolution(claudePath)
                            return@invokeLater
                        }
                        TerminalAvailability.ERROR -> {
                            appendToChatArea("❌ 检查终端状态时发生错误\n")
                            provideFallbackSolution(claudePath)
                            return@invokeLater
                        }
                    }
                    
                    appendToChatArea("📋 步骤2: 创建Claude专用终端\n")
                    
                    // 在EDT线程中创建终端
                    val terminalWidget = TerminalHelper.createNewTerminalWithCommand(project, claudePath, "Claude Terminal")
                    
                    if (terminalWidget != null) {
                        appendToChatArea("🎉 成功创建Claude专用终端！\n")
                        appendToChatArea("📺 终端标签页: 'Claude Terminal'\n")
                        appendToChatArea("💡 启动后使用 /ide 命令连接到IDE\n")
                        appendToChatArea("🔗 终端已自动执行Claude Code启动命令\n\n")
                    } else {
                        appendToChatArea("❌ 创建Claude终端失败\n")
                        appendToChatArea("💭 检测到IntelliJ 2025.1+终端API兼容性问题\n\n")
                        
                        appendToChatArea("🔧 自动尝试解决方案：\n")
                        
                        // 尝试激活现有终端
                        try {
                            val toolWindowManager = com.intellij.openapi.wm.ToolWindowManager.getInstance(project)
                            val terminalToolWindow = toolWindowManager.getToolWindow("Terminal")
                            if (terminalToolWindow != null) {
                                terminalToolWindow.show(null)
                                appendToChatArea("✅ 已自动打开Terminal窗口\n")
                                appendToChatArea("📝 请在打开的终端中手动执行：\n")
                                appendToChatArea("   $claudePath\n\n")
                                
                                // 尝试发送命令到现有终端
                                Thread.sleep(1000) // 等待终端初始化
                                val result = TerminalHelper.sendToTerminalByTitleSafe(project, "Terminal", claudePath)
                                if (result.isSuccess()) {
                                    appendToChatArea("🎉 命令已自动发送到终端！\n")
                                } else {
                                    appendToChatArea("⚠️ 需要手动执行命令\n")
                                }
                            } else {
                                appendToChatArea("❌ 无法打开Terminal窗口\n")
                                provideFallbackSolution(claudePath)
                            }
                        } catch (e: Exception) {
                            appendToChatArea("❌ 自动解决失败: ${e.message}\n")
                            provideFallbackSolution(claudePath)
                        }
                    }
                } catch (e: Exception) {
                    println("DEBUG: createNewTerminalWithCommand发生异常: ${e.message}")
                    e.printStackTrace()
                    appendToChatArea("💥 创建Claude终端异常: ${e.message}\n")
                    appendToChatArea("📝 请手动打开终端并执行: $claudePath\n\n")
                }
            }
            
        } catch (e: Exception) {
            appendToChatArea("💥 Claude 终端操作发生异常:\n")
            appendToChatArea("错误信息: ${e.message}\n")
            appendToChatArea("📝 请手动打开终端并执行claude命令\n\n")
            
            // 控制台也打印详细错误
            println("ERROR in openClaudeTerminal(): ${e.message}")
            e.printStackTrace()
        }
    }
    
    /**
     * 提供Claude终端创建失败时的备选方案
     */
    private fun provideFallbackSolution(claudePath: String) {
        appendToChatArea("🔄 提供备选方案:\n")
        appendToChatArea("💾 已将命令复制到剪贴板: $claudePath\n")
        appendToChatArea("📝 请手动执行以下操作：\n")
        appendToChatArea("   1. 打开新的终端标签 (Alt+F12)\n")
        appendToChatArea("   2. 粘贴并执行命令 (Ctrl+V, Enter)\n")
        appendToChatArea("   3. 等待Claude Code启动后输入 /ide\n\n")
        
        // 备用方案：复制到剪贴板
        try {
            val clipboard = java.awt.Toolkit.getDefaultToolkit().systemClipboard
            val stringSelection = java.awt.datatransfer.StringSelection(claudePath)
            clipboard.setContents(stringSelection, null)
            appendToChatArea("✅ 命令已成功复制到剪贴板\n\n")
        } catch (e: Exception) {
            appendToChatArea("⚠️ 复制到剪贴板失败: ${e.message}\n")
            appendToChatArea("📋 请手动复制此命令: $claudePath\n\n")
        }
    }
    
    /**
     * 从详细状态中提取已认证连接数
     */
    private fun extractAuthenticatedConnectionCount(detailedStatus: String): Int {
        return try {
            val regex = Regex("已认证连接: (\\d+)")
            val matchResult = regex.find(detailedStatus)
            matchResult?.groupValues?.get(1)?.toIntOrNull() ?: 0
        } catch (e: Exception) {
            0
        }
    }
    
    private fun checkIdeConnection() {
        appendToChatArea("检查IDE连接状态...\n")
        
        Thread {
            try {
                SwingUtilities.invokeLater {
                    // 检查项目状态
                    appendToChatArea("✓ 项目路径: ${project.basePath}\n")
                    
                    // 检查WebSocket服务器状态
                    val serverStatus = server.getDetailedStatus()
                    appendToChatArea("WebSocket服务器状态:\n$serverStatus\n")
                    
                    // 检查Claude配置目录
                    val claudeDir = java.io.File(System.getProperty("user.home"), ".claude")
                    val ideDir = java.io.File(claudeDir, "ide")
                    
                    if (ideDir.exists()) {
                        appendToChatArea("✓ 找到Claude IDE配置目录\n")
                        
                        val lockFiles = ideDir.listFiles()?.filter { 
                            it.name.endsWith(".lock") 
                        }
                        
                        if (!lockFiles.isNullOrEmpty()) {
                            appendToChatArea("✓ 找到 ${lockFiles.size} 个连接文件\n")
                            lockFiles.forEach { file ->
                                appendToChatArea("  - ${file.name}\n")
                                // 读取连接文件内容
                                try {
                                    val content = file.readText()
                                    val config = com.google.gson.Gson().fromJson(content, com.google.gson.JsonObject::class.java)
                                    if (config.has("workspaceFolders")) {
                                        val folders = config.getAsJsonArray("workspaceFolders")
                                        if (folders.size() > 0) {
                                            appendToChatArea("    工作目录: ${folders.get(0).asString}\n")
                                        }
                                    }
                                    if (config.has("port")) {
                                        appendToChatArea("    端口: ${config.get("port").asInt}\n")
                                    }
                                } catch (e: Exception) {
                                    appendToChatArea("    读取文件失败: ${e.message}\n")
                                }
                            }
                        } else {
                            appendToChatArea("✗ 未找到有效的连接文件\n")
                        }
                    } else {
                        appendToChatArea("✗ 未找到Claude IDE配置目录\n")
                    }
                    
                    // 检查终端插件
                    val toolWindowManager = ToolWindowManager.getInstance(project)
                    val terminalToolWindow = toolWindowManager.getToolWindow("Terminal")
                    if (terminalToolWindow != null) {
                        appendToChatArea("✓ 终端插件可用\n")
                    } else {
                        appendToChatArea("✗ 终端插件不可用\n")
                    }
                    
                    // 提供解决方案
                    appendToChatArea("\n连接Claude Code CLI的步骤:\n")
                    appendToChatArea("1. 在项目根目录打开终端: ${project.basePath}\n")
                    appendToChatArea("2. 运行: claude-code\n")
                    appendToChatArea("3. 运行: /ide\n")
                    appendToChatArea("4. Claude Code CLI应该能检测到这个IDE实例\n")
                    appendToChatArea("5. 连接成功后可以发送文件和代码\n\n")
                    
                    // 如果目录不匹配，提供具体指导
                    val currentProjectPath = project.basePath
                    if (currentProjectPath != null) {
                        val expectedClaudePath = if (currentProjectPath.matches(Regex("^[A-Za-z]:/.*"))) {
                            "/mnt/" + currentProjectPath.substring(0, 1).lowercase() + currentProjectPath.substring(2).replace("\\", "/")
                        } else {
                            currentProjectPath
                        }
                        appendToChatArea("ℹ️ 如果目录不匹配，请在此目录启动Claude Code:\n")
                        appendToChatArea("   Windows路径: $currentProjectPath\n")
                        appendToChatArea("   Claude期望路径: $expectedClaudePath\n\n")
                    }
                }
                
            } catch (e: Exception) {
                SwingUtilities.invokeLater {
                    appendToChatArea("检查失败: ${e.message}\n\n")
                }
            }
        }.start()
    }
    
    /**
     * 启动Claude Code WebSocket服务器
     */
    private fun startClaudeCodeServer() {
        try {
            appendToChatArea("正在启动Claude Code服务器...\n")
            
            // 启动MCPService
            try {
                appendToChatArea("正在启动MCP服务...\n")
                mcpService.start()
                appendToChatArea("MCP服务已启动\n")
            } catch (e: Exception) {
                appendToChatArea("启动MCP服务失败: ${e.message}\n")
                logger.error("启动MCPService失败", e)
            }
            
            // 延迟显示服务器信息，给服务器启动时间
            Thread {
                Thread.sleep(2000)
                SwingUtilities.invokeLater {
                    refreshConnectionStatus()
                }
            }.start()
            
        } catch (e: Exception) {
            appendToChatArea("启动Claude Code服务器失败: ${e.message}\n")
        }
    }
    
    /**
     * 显示详细的服务器状态
     */
    private fun showServerStatus() {
        val detailedStatus = server.getDetailedStatus()
        appendToChatArea("=== Claude Code 服务器状态 ===\n")
        appendToChatArea(detailedStatus)
        appendToChatArea("=== 状态检查完成 ===\n\n")
    }
    
    /**
     * 刷新连接状态
     */
    private fun refreshConnectionStatus() {
        val serverInfo = server.getServerInfo()
        appendToChatArea("$serverInfo\n")
        
        if (serverInfo.contains("运行在端口")) {
            appendToChatArea("Claude Code CLI现在可以通过 /ide 命令连接到此IDE\n")
            
            // 检查是否有已连接的客户端
            if (server.hasValidConnection()) {
                val authCount = server.authenticatedConnectionCount()
                val initCount = server.getInitializedConnectionCount()
                val totalConnections = authCount + initCount
                appendToChatArea("✓ Claude Code CLI已连接 (总连接数: $totalConnections, 已认证: $authCount, 已初始化: $initCount)\n")
            } else {
                appendToChatArea("提示: 当前没有Claude Code CLI连接\n")
                appendToChatArea("Claude Code CLI 显示 IDE disconnected 时 禁用claude code 官方插件 清掉C:\\Users\\xxx\\.claude\\ide  下的lock 文件重启ide")
            }
        } else {
            appendToChatArea("✗ WebSocket服务器未启动\n")
        }
        appendToChatArea("\n")
        updateStatusLabel()
    }
    
    /**
     * 更新状态标签
     */
    private fun updateStatusLabel() {
        val serverInfo = server.getServerInfo()
        val serviceStatus = service.getConnectionStatus()
        
        if (serverInfo.contains("运行在端口")) {
            // 使用准确的连接状态检查方法
            if (server.hasValidConnection()) {
                val authCount = server.authenticatedConnectionCount()
                val initCount = server.getInitializedConnectionCount()
                val totalValidConnections = authCount + initCount
                statusLabel.text = "状态: 服务器已启动 (已连接: $totalValidConnections)"
            } else {
                statusLabel.text = "状态: 服务器已启动 (无连接)"
            }
        } else {
            statusLabel.text = "状态: 服务器未启动"
        }
    }
    
    /**
     * 打开项目目录
     */
    private fun openProjectDirectory() {
        val projectPath = project.basePath
        if (projectPath != null) {
            try {
                val isWindows = System.getProperty("os.name").lowercase().contains("windows")
                if (isWindows) {
                    // Windows: 使用资源管理器打开
                    ProcessBuilder("explorer", projectPath).start()
                } else {
                    // Linux/Mac: 使用默认文件管理器打开
                    ProcessBuilder("xdg-open", projectPath).start()
                }
                
                appendToChatArea("已打开项目目录: $projectPath\n")
                appendToChatArea("请在此目录的终端中运行: claude-code\n")
                appendToChatArea("然后执行: /ide\n\n")
                
                // 显示Claude期望的路径格式
                val expectedClaudePath = if (projectPath.matches(Regex("^[A-Za-z]:/.*"))) {
                    "/mnt/" + projectPath.substring(0, 1).lowercase() + projectPath.substring(2).replace("\\", "/")
                } else {
                    projectPath
                }
                appendToChatArea("ℹ️ Claude Code CLI期望的路径格式: $expectedClaudePath\n\n")
                
            } catch (e: Exception) {
                appendToChatArea("无法打开项目目录: ${e.message}\n")
                appendToChatArea("项目路径: $projectPath\n\n")
            }
        } else {
            appendToChatArea("无法获取项目路径\n\n")
        }
    }
    
    /**
     * 重新连接WebSocket服务器
     */
    private fun reconnectWebSocketServer() {
        appendToChatArea("正在重新启动WebSocket服务器...\n")
        
        Thread {
            try {
                // 停止现有服务器
                server.stopServer()
                appendToChatArea("已停止现有WebSocket服务器\n")
                
                // 等待一秒
                Thread.sleep(1000)
                
                // 重新启动服务器
                val newServer = ClaudeCodeServer.getInstance()
                Thread.sleep(2000) // 等待服务器启动
                
                SwingUtilities.invokeLater {
                    val serverInfo = newServer.getServerInfo()
                    appendToChatArea("重新启动完成: $serverInfo\n\n")
                    refreshConnectionStatus()
                }
                
            } catch (e: Exception) {
                SwingUtilities.invokeLater {
                    appendToChatArea("重新启动失败: ${e.message}\n\n")
                }
            }
        }.start()
    }
    
    /**
     * 测试WebSocket连接
     */
    private fun testWebSocketConnection() {
        appendToChatArea("开始测试WebSocket连接...\n")
        
        Thread {
            try {
                // 1. 检查端口是否监听
                val serverInfo = server.getServerInfo()
                SwingUtilities.invokeLater {
                    appendToChatArea("服务器状态: $serverInfo\n")
                }
                
                if (!serverInfo.contains("运行在端口")) {
                    SwingUtilities.invokeLater {
                        appendToChatArea("❌ WebSocket服务器未启动\n\n")
                    }
                    return@Thread
                }
                
                // 2. 提取端口号
                val portRegex = Regex("端口 (\\d+)")
                val portMatch = portRegex.find(serverInfo)
                val port = portMatch?.groupValues?.get(1)?.toIntOrNull() ?: 55335
                
                SwingUtilities.invokeLater {
                    appendToChatArea("检测到端口: $port\n")
                }
                
                // 3. 测试端口连接
                try {
                    java.net.Socket("localhost", port).use { socket ->
                        SwingUtilities.invokeLater {
                            appendToChatArea("✅ 端口 $port 可以连接\n")
                        }
                    }
                } catch (e: Exception) {
                    SwingUtilities.invokeLater {
                        appendToChatArea("❌ 端口 $port 连接失败: ${e.message}\n")
                    }
                }
                
                // 4. 检查连接文件
                val claudeDir = java.io.File(System.getProperty("user.home"), ".claude")
                val ideDir = java.io.File(claudeDir, "ide")
                
                if (ideDir.exists()) {
                    val lockFiles = ideDir.listFiles()?.filter { it.name.endsWith(".lock") }
                    SwingUtilities.invokeLater {
                        appendToChatArea("连接文件数量: ${lockFiles?.size ?: 0}\n")
                        lockFiles?.forEach { file ->
                            appendToChatArea("  - ${file.name}\n")
                            try {
                                val content = file.readText()
                                val config = com.google.gson.Gson().fromJson(content, com.google.gson.JsonObject::class.java)
                                if (config.has("port") && config.get("port").asInt == port) {
                                    appendToChatArea("    ✅ 匹配当前端口 $port\n")
                                    if (config.has("workspaceFolders")) {
                                        val folders = config.getAsJsonArray("workspaceFolders")
                                        if (folders.size() > 0) {
                                            appendToChatArea("    工作目录: ${folders.get(0).asString}\n")
                                        }
                                    }
                                }
                            } catch (e: Exception) {
                                appendToChatArea("    读取失败: ${e.message}\n")
                            }
                        }
                    }
                } else {
                    SwingUtilities.invokeLater {
                        appendToChatArea("❌ 连接文件目录不存在\n")
                    }
                }
                
                // 5. 提供诊断建议
                SwingUtilities.invokeLater {
                    appendToChatArea("\n🔧 诊断建议:\n")
                    appendToChatArea("1. 确保在正确目录运行Claude Code CLI\n")
                    appendToChatArea("2. 检查防火墙是否阻止localhost:$port\n")
                    appendToChatArea("3. 验证Claude CLI版本兼容性\n")
                    appendToChatArea("4. 查看Claude CLI详细日志\n\n")
                }
                
            } catch (e: Exception) {
                SwingUtilities.invokeLater {
                    appendToChatArea("测试失败: ${e.message}\n\n")
                }
            }
        }.start()
    }
}
