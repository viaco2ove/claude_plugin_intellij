package com.anthropic.code.plugin.claude_plugin

import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.ui.content.ContentFactory
import javax.swing.JLabel
import javax.swing.JPanel
import java.awt.BorderLayout

class ClaudeDiffToolWindowFactory : ToolWindowFactory {
    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        // 创建初始的空面板
        val panel = JPanel(BorderLayout())
        panel.add(JLabel("Claude Code差异对比将在此处显示"), BorderLayout.CENTER)
        
        val content = ContentFactory.getInstance().createContent(panel, "Diff", false)
        toolWindow.contentManager.addContent(content)
    }
}