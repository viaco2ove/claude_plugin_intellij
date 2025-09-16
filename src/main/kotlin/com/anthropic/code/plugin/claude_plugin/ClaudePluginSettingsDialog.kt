package com.anthropic.code.plugin.claude_plugin

import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.util.ui.FormBuilder
import javax.swing.*

class ClaudePluginSettingsDialog(project: Project) : DialogWrapper(project) {
    private val claudePathField = JTextField(30)
    private val modeComboBox = JComboBox(arrayOf("终端模式", "面板模式"))
    private val autoConnectCheckbox = JCheckBox("启动时自动连接")
    
    init {
        title = "Claude Code 插件设置"
        init()
        loadSettings()
    }
    
    override fun createCenterPanel(): JComponent {
        return FormBuilder.createFormBuilder()
            .addLabeledComponent("Claude 命令路径:", createPathPanel())
            .addLabeledComponent("默认模式:", modeComboBox)
            .addComponent(autoConnectCheckbox)
            .addComponentFillVertically(JPanel(), 0)
            .panel
    }
    
    private fun createPathPanel(): JPanel {
        val panel = JPanel()
        panel.layout = BoxLayout(panel, BoxLayout.X_AXIS)
        
        val detectButton = JButton("自动检测")
        detectButton.addActionListener {
            val detectedPath = findClaudeCommand()
            claudePathField.text = detectedPath
        }
        
        panel.add(claudePathField)
        panel.add(Box.createHorizontalStrut(5))
        panel.add(detectButton)
        
        return panel
    }
    
    private fun findClaudeCommand(): String {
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
    
    private fun loadSettings() {
        val settings = ClaudePluginSettings.getInstance()
        claudePathField.text = settings.claudePath
        modeComboBox.selectedIndex = if (settings.defaultMode == "terminal") 0 else 1
        autoConnectCheckbox.isSelected = settings.autoConnect
    }
    
    override fun doOKAction() {
        val settings = ClaudePluginSettings.getInstance()
        settings.claudePath = claudePathField.text.trim()
        settings.defaultMode = if (modeComboBox.selectedIndex == 0) "terminal" else "panel"
        settings.autoConnect = autoConnectCheckbox.isSelected
        
        super.doOKAction()
    }
}