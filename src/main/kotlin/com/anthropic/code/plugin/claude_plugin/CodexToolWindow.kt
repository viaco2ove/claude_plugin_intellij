package com.anthropic.code.plugin.claude_plugin

import com.intellij.openapi.project.Project
import javax.swing.*
import java.awt.BorderLayout
import java.awt.FlowLayout

class CodexToolWindow(private val project: Project) {
    private val statusLabel = JLabel("状态: 就绪")
    private val tips = JTextArea(12, 50)
    private val input = JTextField(50)
    private val sendBtn = JButton("发送到codex")

    init {
        tips.isEditable = false
        tips.lineWrap = true
        tips.wrapStyleWord = true
        tips.text = buildString {
            appendLine("欢迎使用 Codex 集成面板")
            appendLine()
            appendLine("使用方法：")
            appendLine("- 在编辑器右键选择 ‘发送到codex’。")
            appendLine("  · 有选中内容：发送代码片段")
            appendLine("  · 未选中：发送整个文件 (@相对路径)")
            appendLine()
            appendLine("提示：若终端中已运行 codex CLI，本面板下方的输入框也可直发纯文本到终端。")
        }
    }

    fun getContent(): JComponent {
        val panel = JPanel(BorderLayout())
        val top = JPanel(FlowLayout(FlowLayout.LEFT))
        top.add(statusLabel)

        val center = JScrollPane(tips)

        val bottom = JPanel(BorderLayout())
        bottom.add(input, BorderLayout.CENTER)
        bottom.add(sendBtn, BorderLayout.EAST)

        sendBtn.addActionListener {
            val text = input.text.trim()
            if (text.isNotEmpty()) {
                try {
                    val res = TerminalHelper.sendToActiveTerminal(project, text)
                    if (res.isSuccess()) {
                        JOptionPane.showMessageDialog(panel, "已发送到codex终端", "发送成功", JOptionPane.INFORMATION_MESSAGE)
                        input.text = ""
                    } else {
                        JOptionPane.showMessageDialog(panel, res.getErrorMessage(), "发送失败", JOptionPane.ERROR_MESSAGE)
                    }
                } catch (e: Exception) {
                    JOptionPane.showMessageDialog(panel, e.message ?: "未知错误", "发送失败", JOptionPane.ERROR_MESSAGE)
                }
            }
        }

        panel.add(top, BorderLayout.NORTH)
        panel.add(center, BorderLayout.CENTER)
        panel.add(bottom, BorderLayout.SOUTH)
        return panel
    }
}

