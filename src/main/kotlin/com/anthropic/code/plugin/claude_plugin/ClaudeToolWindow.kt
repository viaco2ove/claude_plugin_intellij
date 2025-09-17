package com.anthropic.code.plugin.claude_plugin

import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.ui.content.ContentFactory
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.wm.ToolWindowManager
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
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
        val contentCodex = ContentFactory.getInstance().createContent(codex.getContent(), "Codex", false)
        toolWindow.contentManager.addContent(contentCodex)
    }
}

class ClaudeToolWindow(private val project: Project) {
    private val service = ClaudeCodeService.getInstance()
    private val server = ClaudeCodeServer.getInstance()
    private val coroutineScope = CoroutineScope(Dispatchers.Main)
    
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
    private val modeComboBox = JComboBox(arrayOf("终端模式", "面板模式"))
    private val statusLabel = JLabel("状态: 未验证")
    private val chatArea = JTextArea(20, 50)
    private val inputField = JTextField(50)
    private val sendButton = JButton("发送")

    init {
        setupUI()
        setupListeners()
        disconnectButton.isEnabled = false
        sendButton.isEnabled = false
        
        // 启动Claude Code WebSocket服务器
        startClaudeCodeServer()
        
        // 初始化MCP工具管理器
        initializeMCPToolManager()
        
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
        statusPanel.add(JLabel(" | 模式:"))
        statusPanel.add(modeComboBox)
        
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
        
        // 输入区域
        val bottomPanel = JPanel(BorderLayout())
        bottomPanel.add(inputField, BorderLayout.CENTER)
        bottomPanel.add(sendButton, BorderLayout.EAST)
        
        panel.add(topContainer, BorderLayout.NORTH)
        panel.add(scrollPane, BorderLayout.CENTER)
        panel.add(bottomPanel, BorderLayout.SOUTH)

        hideSomeBtn()
        return panel
    }

    private fun setupUI() {
        chatArea.text = "欢迎使用Claude Code插件!\n\n"
        
        // 启动时显示服务器状态
        refreshConnectionStatus()
    }

    private fun setupListeners() {
        connectButton.addActionListener {
            val settings = ClaudePluginSettings.getInstance()
            
            if (settings.isPanelMode()) {
                // 面板模式：检查WebSocket服务器状态
                appendToChatArea("检查WebSocket服务器状态...\n")
                
                Thread {
                    val serverInfo = server.getServerInfo()
                    SwingUtilities.invokeLater {
                        if (serverInfo.contains("运行在端口")) {
                            connectButton.isEnabled = false
                            disconnectButton.isEnabled = true
                            sendButton.isEnabled = true
                            statusLabel.text = "状态: WebSocket已就绪"
                            appendToChatArea("WebSocket服务器运行正常！\n")
                            appendToChatArea("等待Claude Code CLI连接（使用 /ide 命令）...\n\n")
                        } else {
                            appendToChatArea("WebSocket服务器未启动，请重启IDE\n\n")
                        }
                    }
                }.start()
            } else {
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
                            sendButton.isEnabled = true
                            statusLabel.text = "状态: 已验证"
                            appendToChatArea("Claude Code验证成功！现在可以发送消息。\n\n")
                        } else {
                            appendToChatArea("验证失败，请确保已安装Claude Code并添加到PATH环境变量\n\n")
                        }
                    }
                }.start()
            }
        }

        disconnectButton.addActionListener {
            service.stopClaudeCode()
            connectButton.isEnabled = true
            disconnectButton.isEnabled = false
            sendButton.isEnabled = false
            statusLabel.text = "状态: 未验证"
            appendToChatArea("已重置Claude Code状态\n\n")
        }

        sendButton.addActionListener {
            val message = inputField.text.trim()
            if (message.isNotEmpty()) {
                sendMessage(message)
                inputField.text = ""
            }
        }

        inputField.addActionListener {
            sendButton.doClick()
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
        
        // 从设置中加载默认模式
        val settings = ClaudePluginSettings.getInstance()
        modeComboBox.selectedIndex = if (settings.defaultMode == "terminal") 0 else 1
        
        // 当模式改变时更新设置
        modeComboBox.addActionListener {
            val newMode = if (modeComboBox.selectedIndex == 0) "terminal" else "panel"
            settings.defaultMode = newMode
        }
    }

    private fun sendMessage(message: String) {
        appendToChatArea("你: $message\n")
        
        val settings = ClaudePluginSettings.getInstance()
        
        if (settings.isPanelMode()) {
            // 面板模式：直接通过WebSocket发送给已连接的Claude Code CLI
            Thread {
                try {
                    val success = server.sendMessageToClaudeCode(message)
                    SwingUtilities.invokeLater {
                        if (success) {
                            appendToChatArea("✓ 消息已发送到Claude Code CLI\n\n")
                        } else {
                            appendToChatArea("✗ 发送失败：没有连接的Claude Code CLI\n请确保Claude Code CLI已通过/ide命令连接\n\n")
                        }
                    }
                } catch (e: Exception) {
                    SwingUtilities.invokeLater {
                        appendToChatArea("错误: ${e.message}\n\n")
                    }
                }
            }.start()
        } else {
            // 终端模式：使用Claude Code Service
            Thread {
                try {
                    // 同步调用
                    val response = runBlocking { service.sendMessage(message) }
                    SwingUtilities.invokeLater {
                        if (response != null) {
                            appendToChatArea("Claude: $response\n\n")
                        } else {
                            appendToChatArea("Claude: [发送失败]\n\n")
                        }
                    }
                } catch (e: Exception) {
                    SwingUtilities.invokeLater {
                        appendToChatArea("错误: ${e.message}\n\n")
                    }
                }
            }.start()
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
            
            appendToChatArea("✅ 终端可用，正在打开并执行命令...\n")
            
            // 使用协程执行终端操作，保留详细的调试信息
            coroutineScope.launch {
                try {
                    // 异步激活终端窗口
                    appendToChatArea("📋 步骤1: 激活终端窗口\n")
                    val activated = TerminalHelper.activateTerminalWindowAsync(project)
                    
                    SwingUtilities.invokeLater {
                        appendToChatArea("✅ 终端激活结果: $activated\n")
                    }
                    
                    if (!activated) {
                        SwingUtilities.invokeLater {
                            appendToChatArea("❌ 无法激活终端窗口\n")
                            appendToChatArea("💾 命令已复制到剪贴板: $claudePath\n")
                            appendToChatArea("📝 请手动打开终端并粘贴执行\n\n")
                            
                            // 复制到剪贴板作为备用
                            try {
                                val clipboard = java.awt.Toolkit.getDefaultToolkit().systemClipboard
                                val stringSelection = java.awt.datatransfer.StringSelection(claudePath)
                                clipboard.setContents(stringSelection, null)
                            } catch (e: Exception) {
                                appendToChatArea("⚠️ 复制到剪贴板失败: ${e.message}\n")
                            }
                        }
                        return@launch
                    }
                    
                    // 等待终端完全初始化
                    delay(1000)
                    
                    // 发送命令到终端
                    SwingUtilities.invokeLater {
                        appendToChatArea("📋 步骤2: 发送Claude命令到终端\n")
                    }
                    
                    val result = TerminalHelper.sendToActiveTerminalAsync(project, claudePath)
                    
                    // 在EDT线程中更新UI
                    SwingUtilities.invokeLater {
                        appendToChatArea("📊 命令发送结果: $result\n")
                        appendToChatArea("✅ 发送成功: ${result.isSuccess()}\n")
                        
                        if (result.isSuccess()) {
                            appendToChatArea("🎉 成功在终端中执行: $claudePath\n")
                            appendToChatArea("📺 Claude Code应该正在启动，请查看终端输出\n")
                            appendToChatArea("💡 启动后使用 /ide 命令连接到IDE\n\n")
                        } else {
                            appendToChatArea("❌ 自动执行失败: ${result.getErrorMessage()}\n")
                            appendToChatArea("💾 已将命令复制到剪贴板: $claudePath\n")
                            appendToChatArea("📝 请手动在终端中粘贴 (Ctrl+V) 并回车\n\n")
                            
                            // 备用方案：复制到剪贴板
                            try {
                                val clipboard = java.awt.Toolkit.getDefaultToolkit().systemClipboard
                                val stringSelection = java.awt.datatransfer.StringSelection(claudePath)
                                clipboard.setContents(stringSelection, null)
                            } catch (e: Exception) {
                                appendToChatArea("⚠️ 复制到剪贴板失败: ${e.message}\n")
                            }
                        }
                    }
                } catch (e: Exception) {
                    SwingUtilities.invokeLater {
                        appendToChatArea("💥 终端操作异常: ${e.message}\n")
                        appendToChatArea("📝 请手动打开终端并执行: $claudePath\n\n")
                    }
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
            val detailedStatus = server.getDetailedStatus()
            if (detailedStatus.contains("已认证连接: 0")) {
                appendToChatArea("提示: 当前没有Claude Code CLI连接\n")
            } else {
                appendToChatArea("✓ Claude Code CLI已连接\n")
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
            val detailedStatus = server.getDetailedStatus()
            if (detailedStatus.contains("已认证连接: 0")) {
                statusLabel.text = "状态: 服务器已启动 (无连接)"
            } else {
                statusLabel.text = "状态: 服务器已启动 (已连接)"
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
    
    /**
     * 初始化MCP工具管理器
     */
    private fun initializeMCPToolManager() {
        try {
            val mcpToolManager = MCPToolManager(project)
            server.setMCPToolManager(mcpToolManager)
            appendToChatArea("✅ MCP工具管理器已初始化\n")
            appendToChatArea("支持的工具: 文件操作、编辑器操作、诊断信息等\n")
        } catch (e: Exception) {
            appendToChatArea("⚠️ MCP工具管理器初始化失败: ${e.message}\n")
        }
    }
}
