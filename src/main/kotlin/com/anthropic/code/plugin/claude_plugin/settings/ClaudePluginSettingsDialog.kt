package com.anthropic.code.plugin.claude_plugin.settings

import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.util.ui.FormBuilder
import java.io.File
import java.util.concurrent.TimeUnit
import javax.swing.Box
import javax.swing.BoxLayout
import javax.swing.JButton
import javax.swing.JCheckBox
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.JTextField

class ClaudePluginSettingsDialog(project: Project) : DialogWrapper(project) {
    private val claudePathField = JTextField(30)
    private val codexPathField = JTextField(30)
    private val autoConnectCheckbox = JCheckBox("启动时自动连接Claude")
    private val sendCodeContentCheckbox = JCheckBox("Codex：附带选中代码内容（默认仅发送路径与行号）")

    init {
        title = "Claude Code 插件设置"
        init()
        loadSettings()
    }

    override fun createCenterPanel(): JComponent {
        return FormBuilder.createFormBuilder()
            .addSeparator()
            .addLabeledComponent("Claude 命令路径:", createClaudePathPanel())
            .addComponent(autoConnectCheckbox)
            .addSeparator()
            .addLabeledComponent("Codex 命令路径:", createCodexPathPanel())
            .addComponent(sendCodeContentCheckbox)
            .addComponentFillVertically(JPanel(), 0)
            .panel
    }

    private fun createClaudePathPanel(): JPanel {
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

    private fun createCodexPathPanel(): JPanel {
        val panel = JPanel()
        panel.layout = BoxLayout(panel, BoxLayout.X_AXIS)

        val detectButton = JButton("自动检测")
        detectButton.addActionListener {
            val detectedPath = findCodexCommand()
            codexPathField.text = detectedPath
        }

        panel.add(codexPathField)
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

                    val file = File(fullPath)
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

    private fun findCodexCommand(): String {
        val isWindows = System.getProperty("os.name").lowercase().contains("windows")
        val possibleCommands = if (isWindows) {
            listOf("codex.cmd", "codex.exe", "openai-codex.cmd", "openai-codex.exe", "codex")
        } else {
            listOf("codex", "openai-codex")
        }

        val pathSeparator = System.getProperty("path.separator")
        val pathEnv = System.getenv("PATH") ?: ""

        // 首先尝试直接执行命令（如果在PATH中）
        for (cmd in possibleCommands) {
            if (isValidCodexCommand(cmd)) {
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

                    val file = File(fullPath)
                    if (file.exists() && isValidExecutable(file)) {
                        if (isValidCodexCommand(fullPath)) {
                            return fullPath
                        }
                    }
                }
            }
        }

        return if (isWindows) "codex.cmd" else "codex"
    }

    private fun isValidExecutable(file: File): Boolean {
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

    private fun isValidCodexCommand(command: String): Boolean {
        return try {
            val process = ProcessBuilder(command, "--help")
                .redirectErrorStream(true)
                .start()

            val result = process.waitFor(5, TimeUnit.SECONDS)
            if (!result) {
                process.destroyForcibly()
                return false
            }

            val exitCode = process.exitValue()
            val output = process.inputStream.bufferedReader().use { it.readText() }

            // 检查输出是否包含codex相关信息
            output.lowercase().contains("codex") ||
            output.lowercase().contains("openai") ||
            exitCode == 0
        } catch (e: Exception) {
            false
        }
    }

    private fun loadSettings() {
        val settings = ClaudePluginSettings.getInstance()
        claudePathField.text = settings.claudePath
        codexPathField.text = settings.codexPath
        autoConnectCheckbox.isSelected = settings.autoConnect
        sendCodeContentCheckbox.isSelected = settings.codexSendCodeContent
    }

    override fun doOKAction() {
        val settings = ClaudePluginSettings.getInstance()
        settings.claudePath = claudePathField.text.trim()
        settings.codexPath = codexPathField.text.trim()
        settings.autoConnect = autoConnectCheckbox.isSelected
        settings.codexSendCodeContent = sendCodeContentCheckbox.isSelected

        super.doOKAction()
    }
}
