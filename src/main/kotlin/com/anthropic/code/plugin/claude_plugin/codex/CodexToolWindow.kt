package com.anthropic.code.plugin.claude_plugin.codex

import com.anthropic.code.plugin.claude_plugin.settings.ClaudePluginSettingsDialog
import com.anthropic.code.plugin.claude_plugin.TerminalAvailability
import com.anthropic.code.plugin.claude_plugin.TerminalHelper
import com.anthropic.code.plugin.claude_plugin.service.CodexDetectionResult
import com.anthropic.code.plugin.claude_plugin.service.CodexService
import com.intellij.openapi.project.Project
import com.intellij.openapi.application.ApplicationManager
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.FlowLayout
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import javax.swing.JButton
import javax.swing.JComboBox
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JOptionPane
import javax.swing.JPanel
import javax.swing.JScrollPane
import javax.swing.JSplitPane
import javax.swing.JTextArea
import javax.swing.SwingUtilities
import javax.swing.Timer

class CodexToolWindow(private val project: Project) {
    private val statusLabel = JLabel("状态: 检测中...")
    private val openTerminalButton = JButton("打开Codex终端")
    private val settingsButton = JButton("设置")
    private val refreshButton = JButton("重新检测")
    private val clearLogButton = JButton("清空日志")
    private val tips = JTextArea(15, 50)
    private val logArea = JTextArea(10, 50)
    private val codexService = CodexService.Companion.getInstance()

    // 终端选择相关组件
    private val terminalComboBox = JComboBox<String>()
    private val refreshTerminalsButton = JButton("刷新终端列表")
    private val selectedTerminalLabel = JLabel("目标终端: 无")

    companion object {
        @Volatile
        private var instances: MutableMap<Project, CodexToolWindow> = ConcurrentHashMap()

        fun setInstance(project: Project, instance: CodexToolWindow) {
            instances[project] = instance
        }

        fun getInstance(project: Project): CodexToolWindow {
            return instances[project] ?: synchronized(this) {
                instances[project] ?: CodexToolWindow(project).also { created ->
                    instances[project] = created
                }
            }
        }
    }

    init {
        tips.isEditable = false
        tips.lineWrap = true
        tips.wrapStyleWord = true
        tips.text = "正在检测Codex CLI..."

        logArea.isEditable = false
        logArea.lineWrap = true
        logArea.wrapStyleWord = true
        logArea.text = "=== Codex 通信日志 ===\n"

        // 初始化终端选择组件
        setupTerminalSelection()

        // 启动时进行检测
        performCodexDetection()

        // 初始化时刷新终端列表
        refreshTerminalList()
    }

    fun getContent(): JComponent {
        val panel = JPanel(BorderLayout())

        // 顶部按钮区域
        val top = JPanel(FlowLayout(FlowLayout.LEFT))
        top.add(statusLabel)
        top.add(openTerminalButton)
        top.add(settingsButton)
        top.add(refreshButton)
        top.add(clearLogButton)

        // 终端选择区域
        val terminalPanel = JPanel(FlowLayout(FlowLayout.LEFT))
        terminalPanel.add(JLabel("目标终端:"))
        terminalPanel.add(terminalComboBox)
        terminalPanel.add(refreshTerminalsButton)
        terminalPanel.add(selectedTerminalLabel)

        // 合并顶部区域
        val topContainer = JPanel(BorderLayout())
        topContainer.add(top, BorderLayout.NORTH)
        topContainer.add(terminalPanel, BorderLayout.SOUTH)

        // 创建分割面板：上面是检测信息，下面是通信日志
        val splitPane = JSplitPane(JSplitPane.VERTICAL_SPLIT)
        splitPane.topComponent = JScrollPane(tips)
        splitPane.bottomComponent = JScrollPane(logArea)
        splitPane.resizeWeight = 0.6
        splitPane.dividerLocation = 300

        // 设置按钮事件监听器
        openTerminalButton.addActionListener {
            openCodexTerminal()
        }

        settingsButton.addActionListener {
            openSettings()
        }

        refreshButton.addActionListener {
            performCodexDetection()
        }

        clearLogButton.addActionListener {
            clearLog()
        }

        refreshTerminalsButton.addActionListener {
            refreshTerminalList()
        }

        panel.add(topContainer, BorderLayout.NORTH)
        panel.add(splitPane, BorderLayout.CENTER)
        return panel
    }

    /**
     * 设置终端选择组件
     */
    private fun setupTerminalSelection() {
        terminalComboBox.preferredSize = Dimension(200, 25)
        terminalComboBox.toolTipText = "选择要发送代码的目标终端"

        // 添加选择监听器
        terminalComboBox.addActionListener {
            val selectedTerminal = terminalComboBox.selectedItem as? String
            selectedTerminalLabel.text = "目标终端: ${selectedTerminal ?: "无"}"
            appendLog("选择终端: ${selectedTerminal ?: "无"}")
        }

        refreshTerminalsButton.toolTipText = "刷新可用终端列表"
    }

    /**
     * 刷新终端列表
     */
    private fun refreshTerminalList() {
        Thread {
            try {
                val terminalTitles = TerminalHelper.getAllTerminalTitles(project)

                SwingUtilities.invokeLater {
                    terminalComboBox.removeAllItems()

                    if (terminalTitles.isEmpty()) {
                        terminalComboBox.addItem("(无可用终端)")
                        selectedTerminalLabel.text = "目标终端: 无"
                        appendLog("刷新终端列表: 未找到可用终端")
                    } else {
                        terminalTitles.keys.forEach { title ->
                            terminalComboBox.addItem(title)
                        }

                        // 默认选择第一个终端
                        if (terminalComboBox.itemCount > 0) {
                            terminalComboBox.selectedIndex = 0
                            val firstTerminal = terminalComboBox.selectedItem as String
                            selectedTerminalLabel.text = "目标终端: $firstTerminal"
                        }

                        appendLog("刷新终端列表: 找到 ${terminalTitles.size} 个终端")
                    }
                }

            } catch (e: Exception) {
                SwingUtilities.invokeLater {
                    terminalComboBox.removeAllItems()
                    terminalComboBox.addItem("(刷新失败)")
                    selectedTerminalLabel.text = "目标终端: 错误"
                    appendLog("刷新终端列表失败: ${e.message}")
                }
            }
        }.start()
    }

    /**
     * 获取当前选中的终端标题
     */
    fun getSelectedTerminalTitle(): String? {
        val selected = terminalComboBox.selectedItem as? String
        // 只排除明确的提示文本，允许真实的终端标题（包括带编号的）
        return if (selected != null &&
                   !selected.startsWith("(无") &&
                   !selected.startsWith("(刷新失败") &&
                   selected.trim().isNotEmpty()) {
            selected
        } else {
            null
        }
    }

    /**
     * 执行Codex检测
     */
    private fun performCodexDetection() {
        statusLabel.text = "状态: 检测中..."
        tips.text = "正在检测Codex CLI，请稍候...\n"

        Thread {
            try {
                val result = codexService.detectCodexDetailed()

                SwingUtilities.invokeLater {
                    updateUIWithDetectionResult(result)
                }
            } catch (e: Exception) {
                SwingUtilities.invokeLater {
                    statusLabel.text = "状态: 检测失败"
                    tips.text = "检测过程发生异常: ${e.message}\n\n请检查系统环境或使用设置手动指定Codex路径。"
                }
            }
        }.start()
    }

    /**
     * 根据检测结果更新UI
     */
    private fun updateUIWithDetectionResult(result: CodexDetectionResult) {
        statusLabel.text = if (result.isAvailable) "状态: ✅ 可用" else "状态: ❌ 不可用"

        tips.text = buildString {
            append(result.getDetailedReport())
            appendLine()
            appendLine("=== 使用方法 ===")
            if (result.isAvailable) {
                appendLine("✅ Codex已准备就绪！")
                appendLine()
                appendLine("使用方法：")
                appendLine("1. 点击'打开Codex终端'启动codex CLI")
                appendLine("2. 在编辑器右键选择'发送到codex'")
                appendLine("   · 有选中内容：发送代码片段进行分析")
                appendLine("   · 未选中：发送整个文件进行分析")
            } else {
                appendLine("❌ Codex不可用")
                appendLine()
                appendLine("解决方案：")
                appendLine("1. 安装Codex CLI: npm install -g @openai/codex")
                appendLine("2. 或点击'设置'按钮手动指定Codex路径")
                appendLine("3. 安装后点击'重新检测'按钮")
            }
        }

        // 根据检测结果启用/禁用终端按钮
        openTerminalButton.isEnabled = result.isAvailable
    }

    /**
     * 打开设置对话框
     */
    private fun openSettings() {
        val dialog = ClaudePluginSettingsDialog(project)
        dialog.show()

        // 设置对话框关闭后重新检测
        if (dialog.isOK) {
            performCodexDetection()
        }
    }

    /**
     * 打开Codex终端
     */
    private fun openCodexTerminal() {
        try {
            val codexCommand = "codex"

            // 检查终端可用性
            val availability = TerminalHelper.checkTerminalAvailability(project)
            if (availability != TerminalAvailability.READY) {
                JOptionPane.showMessageDialog(
                    null,
                    "终端不可用: ${availability.getHelpMessage()}",
                    "终端错误",
                    JOptionPane.ERROR_MESSAGE
                )
                return
            }

            // 使用EDT线程创建Codex终端，避免协程问题
            ApplicationManager.getApplication().invokeLater {
                try {
                    // 创建专门的Codex终端
                    val terminalWidget = TerminalHelper.createNewTerminalWithCommand(project, codexCommand, "Codex Terminal")

                    if (terminalWidget != null) {
                        // 刷新终端列表
                        refreshTerminalList()

                        // 延迟选中新创建的Codex终端
                        Timer(1000) { // 1秒后执行
                            selectCodexTerminalInComboBox()
                        }.apply {
                            isRepeats = false
                            start()
                        }

                        JOptionPane.showMessageDialog(
                            null,
                            "Codex终端已启动！\n新的终端标签页: 'Codex Terminal'\n已自动选中此终端作为发送目标",
                            "成功",
                            JOptionPane.INFORMATION_MESSAGE
                        )
                    } else {
                        // 尝试fallback方案
                        try {
                            val toolWindowManager = com.intellij.openapi.wm.ToolWindowManager.getInstance(project)
                            val terminalToolWindow = toolWindowManager.getToolWindow("Terminal")
                            if (terminalToolWindow != null) {
                                terminalToolWindow.show(null)
                                
                                // 等待终端初始化后尝试发送命令
                                Timer(1500) {
                                    val result = TerminalHelper.sendToTerminalByTitleSafe(project, "Terminal", codexCommand)
                                    if (result.isSuccess()) {
                                        JOptionPane.showMessageDialog(
                                            null,
                                            "✅ Codex命令已自动发送到Terminal窗口！\n执行的命令: $codexCommand",
                                            "Fallback成功",
                                            JOptionPane.INFORMATION_MESSAGE
                                        )
                                        refreshTerminalList()
                                    } else {
                                        JOptionPane.showMessageDialog(
                                            null,
                                            "检测到IntelliJ 2025.1+终端兼容性问题\n\n" +
                                            "已自动打开Terminal窗口\n" +
                                            "请手动执行: $codexCommand",
                                            "需要手动操作",
                                            JOptionPane.WARNING_MESSAGE
                                        )
                                    }
                                }.apply {
                                    isRepeats = false
                                    start()
                                }
                            } else {
                                JOptionPane.showMessageDialog(
                                    null,
                                    "无法创建Codex终端，请手动打开终端并执行: $codexCommand",
                                    "错误",
                                    JOptionPane.ERROR_MESSAGE
                                )
                            }
                        } catch (fallbackException: Exception) {
                            JOptionPane.showMessageDialog(
                                null,
                                "终端API兼容性问题\n请手动打开终端并执行: $codexCommand",
                                "兼容性问题",
                                JOptionPane.ERROR_MESSAGE
                            )
                        }
                    }

                } catch (e: Exception) {
                    JOptionPane.showMessageDialog(
                        null,
                        "启动Codex终端失败: ${e.message}\n\n请手动打开终端并执行: $codexCommand",
                        "错误",
                        JOptionPane.ERROR_MESSAGE
                    )
                }
            }

        } catch (e: Exception) {
            JOptionPane.showMessageDialog(
                null,
                "打开Codex终端失败: ${e.message}",
                "错误",
                JOptionPane.ERROR_MESSAGE
            )
        }
    }

    /**
     * 在下拉框中自动选中Codex终端
     */
    private fun selectCodexTerminalInComboBox() {
        try {
            val itemCount = terminalComboBox.itemCount
            for (i in 0 until itemCount) {
                val item = terminalComboBox.getItemAt(i)
                if (item != null && item.contains("Codex", ignoreCase = true)) {
                    terminalComboBox.selectedIndex = i
                    selectedTerminalLabel.text = "目标终端: $item"
                    appendLog("自动选中Codex终端: $item")
                    break
                }
            }
        } catch (e: Exception) {
            appendLog("自动选中Codex终端失败: ${e.message}")
        }
    }

    /**
     * 添加日志到日志区域
     */
    fun appendLog(message: String) {
        SwingUtilities.invokeLater {
            val timestamp = LocalDateTime.now().format(
                DateTimeFormatter.ofPattern("HH:mm:ss")
            )
            logArea.append("[$timestamp] $message\n")
            logArea.caretPosition = logArea.document.length
        }
    }

    /**
     * 清空日志
     */
    private fun clearLog() {
        logArea.text = "=== Codex 通信日志 ===\n"
    }

    /**
     * 更健壮的终端选择获取：仅排除明确的占位项
     */
    fun getSelectedTerminalTitleSafe(): String? {
        val text = (terminalComboBox.selectedItem as? String)?.trim() ?: return null
        if (text.isEmpty()) return null
        val placeholders = setOf("(无可用终端)", "(刷新失败)")
        return if (placeholders.contains(text)) null else text
    }
}