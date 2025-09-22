package com.anthropic.code.plugin.claude_plugin.actions

import com.anthropic.code.plugin.claude_plugin.TerminalHelper
import com.anthropic.code.plugin.claude_plugin.startup.ClaudeCodeServer
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.wm.ToolWindowManager
import org.jetbrains.plugins.terminal.ShellTerminalWidget
import org.jetbrains.plugins.terminal.TerminalToolWindowFactory
import org.jetbrains.plugins.terminal.TerminalView
import java.io.IOException

/**
 * 在终端中打开Claude Code CLI的操作
 * 类似于官方Claude Code插件的OpenClaudeInTerminalAction
 */
class OpenClaudeInTerminalAction : AnAction("在终端中打开Claude Code") {
    private val logger = Logger.getInstance(OpenClaudeInTerminalAction::class.java)

    override fun getActionUpdateThread(): ActionUpdateThread {
        return ActionUpdateThread.BGT
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        
        try {
            logger.info("开始在终端中打开Claude Code CLI")
            
            // 1. 检查MCP服务器状态
            checkMCPServerStatus(project)
            
            // 2. 打开终端并切换到项目目录
            openTerminalInProjectDirectory(project)
            
            // 3. 显示连接指导
            showConnectionGuide(project)
            
        } catch (e: Exception) {
            logger.error("在终端中打开Claude Code失败", e)
            Messages.showErrorDialog(
                project,
                "在终端中打开Claude Code失败：${e.message}",
                "Claude Code"
            )
        }
    }

    /**
     * 检查MCP服务器状态
     */
    private fun checkMCPServerStatus(project: Project) {
        val server = ClaudeCodeServer.getInstance()
        val serverInfo = server.getServerInfo()
        
        if (!serverInfo.contains("运行在端口")) {
            logger.warn("MCP服务器未运行，将尝试启动")
            
            // 显示警告但不阻止操作
            Messages.showWarningDialog(
                project,
                "Claude Code MCP服务器未运行。\n" +
                        "插件将尝试在后台启动服务器。\n" +
                        "如果连接失败，请重启IDE。",
                "MCP服务器状态"
            )
        } else {
            logger.info("MCP服务器状态正常: $serverInfo")
        }
    }

    /**
     * 在项目目录中打开终端
     */
    private fun openTerminalInProjectDirectory(project: Project) {
        ApplicationManager.getApplication().invokeLater {
            try {
                // 1. 激活终端工具窗口
                val toolWindowManager = ToolWindowManager.getInstance(project)
                val terminalToolWindow = toolWindowManager.getToolWindow("Terminal")
                
                if (terminalToolWindow == null) {
                    throw RuntimeException("终端工具窗口不可用")
                }

                // 2. 显示终端窗口
                terminalToolWindow.show {
                    try {
                        // 3. 创建新的终端会话
                        createNewTerminalSession(project)
                    } catch (e: Exception) {
                        logger.error("创建终端会话失败", e)
                        showErrorMessage(project, "创建终端会话失败：${e.message}")
                    }
                }
                
            } catch (e: Exception) {
                logger.error("打开终端失败", e)
                showErrorMessage(project, "打开终端失败：${e.message}")
            }
        }
    }

    /**
     * 创建新的终端会话并切换到项目目录
     */
    private fun createNewTerminalSession(project: Project) {
        try {
            val terminalView = TerminalView.getInstance(project)
            
            // 创建新的终端widget
            val widget = terminalView.createLocalShellWidget(
                project.basePath,  // 工作目录设置为项目根目录
                "Claude Code CLI"  // 终端标题
            )
            
            if (widget is ShellTerminalWidget) {
                // 等待终端准备就绪
                ApplicationManager.getApplication().executeOnPooledThread {
                    Thread.sleep(1000) // 给终端一些时间来初始化
                    
                    ApplicationManager.getApplication().invokeLater {
                        try {
                            // 发送cd命令确保在正确目录
                            val projectPath = project.basePath
                            if (projectPath != null) {
                                val cdCommand = if (System.getProperty("os.name").lowercase().contains("windows")) {
                                    "cd /d \"$projectPath\""
                                } else {
                                    "cd \"$projectPath\""
                                }
                                
                                widget.executeCommand(cdCommand)
                                
                                // 等待一下然后显示提示信息
                                Thread.sleep(500)
                                
                                // 显示Claude Code启动提示
                                showClaudeCodeStartupTips(widget, project)
                            }
                        } catch (e: Exception) {
                            logger.error("设置终端工作目录失败", e)
                        }
                    }
                }
            }
            
            logger.info("终端会话创建成功")
            
        } catch (e: Exception) {
            logger.error("创建终端会话失败", e)
            throw e
        }
    }

    /**
     * 在终端中显示Claude Code启动提示
     */
    private fun showClaudeCodeStartupTips(widget: ShellTerminalWidget, project: Project) {
        try {
            val server = ClaudeCodeServer.getInstance()
            val port = server.getServerPort()
            val projectName = project.name
            
            // 显示分隔线和提示信息
            widget.executeCommand("echo \"\"")
            widget.executeCommand("echo \"=== Claude Code CLI 启动指南 ===\"")
            widget.executeCommand("echo \"项目: $projectName\"")
            widget.executeCommand("echo \"MCP服务器端口: $port\"")
            widget.executeCommand("echo \"\"")
            widget.executeCommand("echo \"启动Claude Code CLI:\"")
            widget.executeCommand("echo \"  claude-code\"")
            widget.executeCommand("echo \"\"")
            widget.executeCommand("echo \"连接到IDE:\"")
            widget.executeCommand("echo \"  /ide\"")
            widget.executeCommand("echo \"\"")
            widget.executeCommand("echo \"开始聊天:\"")
            widget.executeCommand("echo \"  Hello Claude! @README.md\"")
            widget.executeCommand("echo \"\"")
            widget.executeCommand("echo \"=================================\"")
            widget.executeCommand("echo \"\"")
            
            logger.info("Claude Code启动提示已显示")
            
        } catch (e: Exception) {
            logger.warn("显示Claude Code启动提示失败", e)
        }
    }

    /**
     * 显示连接指导
     */
    private fun showConnectionGuide(project: Project) {
        val server = ClaudeCodeServer.getInstance()
        val connectionCount = server.authenticatedConnectionCount() + server.getInitializedConnectionCount()
        
        if (connectionCount == 0) {
            ApplicationManager.getApplication().invokeLater {
                val projectPath = project.basePath ?: "项目目录"
                
                Messages.showInfoMessage(
                    project,
                    "终端已打开在项目目录中。\n\n" +
                            "下一步操作：\n" +
                            "1. 在终端中运行: claude-code\n" +
                            "2. 使用命令: /ide\n" +
                            "3. 选择当前IDE实例连接\n" +
                            "4. 开始与Claude聊天!\n\n" +
                            "项目路径: $projectPath",
                    "Claude Code - 连接指南"
                )
            }
        } else {
            logger.info("检测到已有 $connectionCount 个Claude Code连接，跳过连接指导")
        }
    }

    /**
     * 显示错误消息
     */
    private fun showErrorMessage(project: Project, message: String) {
        ApplicationManager.getApplication().invokeLater {
            Messages.showErrorDialog(project, message, "Claude Code 错误")
        }
    }

    override fun update(e: AnActionEvent) {
        val project = e.project
        
        // 基本检查：需要有项目
        val isEnabled = project != null
        
        e.presentation.isEnabled = isEnabled
        e.presentation.isVisible = true
        
        // 更新描述文本
        if (project != null) {
            val server = ClaudeCodeServer.getInstance()
            val connectionCount = server.authenticatedConnectionCount() + server.getInitializedConnectionCount()
            
            if (connectionCount > 0) {
                e.presentation.text = "在终端中打开Claude Code (已连接 $connectionCount)"
                e.presentation.description = "在新终端会话中启动Claude Code CLI (当前有活跃连接)"
            } else {
                e.presentation.text = "在终端中打开Claude Code"
                e.presentation.description = "在新终端会话中启动Claude Code CLI并连接到IDE"
            }
        }
    }
}