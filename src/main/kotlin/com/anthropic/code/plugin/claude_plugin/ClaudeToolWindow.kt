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
        val myToolWindow = ClaudeToolWindow(project)
        val content = ContentFactory.getInstance().createContent(myToolWindow.getContent(), "", false)
        toolWindow.contentManager.addContent(content)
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
    private val refreshButton = JButton("刷新")
    private val openProjectButton = JButton("打开项目目录")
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
        
        // 定期刷新状态
        Timer(10000) { // 每10秒刷新一次
            if (statusLabel.text.contains("已验证") || server.getServerInfo().contains("运行")) {
                SwingUtilities.invokeLater {
                    updateStatusLabel()
                }
            }
        }.start()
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
        controlPanel.add(terminalButton)
        controlPanel.add(ideCheckButton)
        controlPanel.add(serverStatusButton)
        controlPanel.add(refreshButton)
        controlPanel.add(openProjectButton)
        
        // 合并顶部面板
        val topContainer = JPanel(BorderLayout())
        topContainer.add(statusPanel, BorderLayout.NORTH)
        topContainer.add(controlPanel, BorderLayout.SOUTH)
        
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
        
        return panel
    }

    private fun setupUI() {
        chatArea.text = "欢迎使用Claude Code插件!\n\n"
        
        // 启动时显示服务器状态
        refreshConnectionStatus()
    }

    private fun setupListeners() {
        connectButton.addActionListener {
            appendToChatArea("正在验证Claude Code可用性...\n")
            
            // 使用后台线程处理验证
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
        
        // 使用后台线程处理消息发送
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
        try {
            val claudePath = findClaudeCommand()
            
            // 检查终端可用性
            val availability = TerminalHelper.checkTerminalAvailability(project)
            appendToChatArea("终端可用性检查: $availability\n")
            if (availability != TerminalAvailability.READY) {
                appendToChatArea("终端不可用: ${availability.getHelpMessage()}\n\n")
                return
            }
            
            appendToChatArea("正在启动Claude Code终端...\n")
            
            // 使用协程执行所有终端操作
            coroutineScope.launch {
                try {
                    // 异步激活终端窗口
                    val activated = TerminalHelper.activateTerminalWindowAsync(project)
                    
                    SwingUtilities.invokeLater {
                        appendToChatArea("终端激活结果: $activated\n")
                    }
                    
                    if (!activated) {
                        SwingUtilities.invokeLater {
                            appendToChatArea("无法激活终端窗口\n\n")
                        }
                        return@launch
                    }
                    
                    // 使用协程延迟确保终端完全激活
                    delay(1000)  // 增加延迟时间，确保终端会话完全初始化
                    
                    // 使用异步方法，避免阻塞EDT线程
                    val result = TerminalHelper.sendToActiveTerminalAsync(project, claudePath)
                    
                    // 在EDT线程中更新UI
                    SwingUtilities.invokeLater {
                        // 详细打印result调试信息
                        appendToChatArea("发送命令结果: $result\n")
                        appendToChatArea("结果类型: ${result::class.simpleName}\n")
                        appendToChatArea("是否成功: ${result.isSuccess()}\n")
                        
                        if (result.isSuccess()) {
                            appendToChatArea("✓ 成功在终端中执行: $claudePath\n")
                            appendToChatArea("Claude Code应该正在启动，请在终端中查看输出\n\n")
                        } else {
                            appendToChatArea("✗ 自动执行失败: ${result.getErrorMessage()}\n")
                            appendToChatArea("已将命令复制到剪贴板: $claudePath\n")
                            appendToChatArea("请手动在终端中粘贴 (Ctrl+V) 并回车\n\n")
                            
                            // 备用方案：复制到剪贴板
                            val clipboard = java.awt.Toolkit.getDefaultToolkit().systemClipboard
                            val stringSelection = java.awt.datatransfer.StringSelection(claudePath)
                            clipboard.setContents(stringSelection, null)
                        }
                    }
                } catch (e: Exception) {
                    SwingUtilities.invokeLater {
                        appendToChatArea("执行失败: ${e.message}\n\n")
                    }
                }
            }
            
        } catch (e: Exception) {
            appendToChatArea("操作失败: ${e.message}\n\n")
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
}