package com.anthropic.code.plugin.claude_plugin.codex

import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.ui.components.JBScrollPane
import com.intellij.util.ui.JBUI
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.Font
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import javax.swing.Action
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JOptionPane
import javax.swing.JPanel
import javax.swing.JScrollPane
import javax.swing.JTextArea
import javax.swing.SwingUtilities
import javax.swing.Timer

/**
 * Codex结果显示对话框
 * 用于显示Codex CLI返回的分析结果
 */
class CodexResultDialog(
    private val project: Project,
    private val title: String,
    private val content: String
) : DialogWrapper(project) {

    private lateinit var contentTextArea: JTextArea
    private lateinit var copyButton: JButton

    init {
        init()
        setTitle(title)
        setSize(800, 600)
    }

    override fun createCenterPanel(): JComponent {
        val panel = JPanel(BorderLayout())
        panel.preferredSize = Dimension(800, 600)

        // 创建文本区域显示Codex响应
        contentTextArea = JTextArea(content)
        contentTextArea.isEditable = false
        contentTextArea.lineWrap = true
        contentTextArea.wrapStyleWord = true
        contentTextArea.font = Font(Font.MONOSPACED, Font.PLAIN, 12)
        contentTextArea.border = JBUI.Borders.empty(10)

        // 添加滚动面板
        val scrollPane = JBScrollPane(contentTextArea)
        scrollPane.verticalScrollBarPolicy = JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED
        scrollPane.horizontalScrollBarPolicy = JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED

        // 创建顶部信息面板
        val infoPanel = createInfoPanel()

        panel.add(infoPanel, BorderLayout.NORTH)
        panel.add(scrollPane, BorderLayout.CENTER)

        return panel
    }

    private fun createInfoPanel(): JPanel {
        val panel = JPanel(BorderLayout())
        panel.border = JBUI.Borders.empty(0, 0, 10, 0)

        // 信息标签
        val infoLabel = JLabel("<html><b>Codex分析结果</b> - 点击复制按钮可将结果复制到剪贴板</html>")

        // 复制按钮
        copyButton = JButton("复制到剪贴板")
        copyButton.addActionListener {
            copyToClipboard()
        }

        panel.add(infoLabel, BorderLayout.CENTER)
        panel.add(copyButton, BorderLayout.EAST)

        return panel
    }

    override fun createActions(): Array<Action> {
        return arrayOf(okAction)
    }

    override fun getOKAction(): Action {
        val action = super.getOKAction()
        action.putValue(Action.NAME, "关闭")
        return action
    }

    private fun copyToClipboard() {
        try {
            val clipboard = Toolkit.getDefaultToolkit().systemClipboard
            val stringSelection = StringSelection(content)
            clipboard.setContents(stringSelection, null)

            // 临时改变按钮文字提供反馈
            val originalText = copyButton.text
            copyButton.text = "已复制!"

            Timer(1500) {
                SwingUtilities.invokeLater {
                    copyButton.text = originalText
                }
            }.apply {
                isRepeats = false
                start()
            }

        } catch (e: Exception) {
            JOptionPane.showMessageDialog(
                contentPane,
                "复制失败: ${e.message}",
                "错误",
                JOptionPane.ERROR_MESSAGE
            )
        }
    }

    override fun show() {
        super.show()
        // 对话框显示后，将光标移到文本开头
        SwingUtilities.invokeLater {
            contentTextArea.caretPosition = 0
        }
    }
}