package com.anthropic.code.plugin.claude_plugin.actions

import com.anthropic.code.plugin.claude_plugin.service.MCPService
import com.anthropic.code.plugin.claude_plugin.service.LockFileUtil
import com.anthropic.code.plugin.claude_plugin.startup.ClaudeCodeServer
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.ui.Messages
import java.io.File

/**
 * MCP服务诊断工具
 * 用于检查和验证MCP服务的状态和工具注册情况
 */
class MCPDiagnosticAction : AnAction("MCP服务诊断") {
    private val logger = Logger.getInstance(MCPDiagnosticAction::class.java)

    override fun getActionUpdateThread(): ActionUpdateThread {
        return ActionUpdateThread.BGT
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project
        if (project == null) {
            Messages.showErrorDialog("无法获取项目信息", "MCP诊断")
            return
        }

        try {
            val diagnosticReport = generateDiagnosticReport(project)
            
            // 显示诊断报告
            Messages.showInfoMessage(
                project,
                diagnosticReport,
                "MCP服务诊断报告"
            )
            
            // 同时记录到日志
            logger.info("MCP诊断报告:")
            logger.info(diagnosticReport)
            
        } catch (e: Exception) {
            logger.error("生成MCP诊断报告失败", e)
            Messages.showErrorDialog(
                project,
                "生成诊断报告时出错：${e.message}",
                "MCP诊断失败"
            )
        }
    }

    private fun generateDiagnosticReport(project: com.intellij.openapi.project.Project): String {
        return buildString {
            appendLine("🔧 MCP服务诊断报告")
            appendLine("==================================================")
            appendLine()

            // 1. 基本信息
            appendLine("📋 基本信息:")
            appendLine("   项目名称: ${project.name}")
            appendLine("   项目路径: ${project.basePath ?: "未知"}")
            appendLine("   当前时间: ${java.time.LocalDateTime.now()}")
            appendLine()

            // 2. ClaudeCodeServer状态
            appendLine("🌐 ClaudeCodeServer状态:")
            try {
                val claudeCodeServer = ClaudeCodeServer.getInstance()
                val serverPort = claudeCodeServer.getServerPort()
                val serverInfo = claudeCodeServer.getServerInfo()
                val detailedStatus = claudeCodeServer.getDetailedStatus()
                
                appendLine("   服务器端口: ${if (serverPort > 0) serverPort else "未启动"}")
                appendLine("   服务器信息: $serverInfo")
                appendLine("   详细状态: $detailedStatus")
                appendLine("   连接数量: ${claudeCodeServer.authenticatedConnectionCount()}")
            } catch (e: Exception) {
                appendLine("   ❌ 获取ClaudeCodeServer状态失败: ${e.message}")
            }
            appendLine()

            // 3. MCPService状态
            appendLine("🛠️ MCPService状态:")
            try {
                val mcpService = project.getService(MCPService::class.java)
                if (mcpService != null) {
                    appendLine("   服务实例: ✅ 已创建")
                    appendLine("   共享端口: ${mcpService.getSharedPort()}")
                    appendLine("   连接就绪: ${if (mcpService.isReadyForConnections()) "✅" else "❌"}")
                    appendLine("   MCP服务器数量: ${mcpService.mcpServerInfos.size}")
                    
                    // 详细服务状态
                    val serviceStatus = mcpService.getServiceStatus()
                    appendLine(serviceStatus)
                } else {
                    appendLine("   ❌ MCPService未创建")
                }
            } catch (e: Exception) {
                appendLine("   ❌ 获取MCPService状态失败: ${e.message}")
            }
            appendLine()

            // 4. 工具注册验证
            appendLine("🔍 工具注册验证:")
            try {
                val mcpService = project.getService(MCPService::class.java)
                if (mcpService != null) {
                    val validationResult = mcpService.validateToolRegistration()
                    val allTools = mcpService.getAllRegisteredTools()
                    
                    appendLine("   注册的工具总数: ${allTools.size}")
                    appendLine("   所有已注册工具: ${allTools.joinToString(", ")}")
                    appendLine()
                    appendLine("   预期工具验证:")
                    validationResult.forEach { (tool, registered) ->
                        val status = if (registered) "✅" else "❌"
                        appendLine("     $status $tool")
                    }
                    
                    val registeredCount = validationResult.values.count { it }
                    val totalExpected = validationResult.size
                    appendLine("   注册完成率: $registeredCount/$totalExpected (${(registeredCount * 100 / totalExpected)}%)")
                } else {
                    appendLine("   ❌ 无法验证：MCPService未创建")
                }
            } catch (e: Exception) {
                appendLine("   ❌ 工具注册验证失败: ${e.message}")
            }
            appendLine()

            // 5. Lock文件检查
            appendLine("🔒 Lock文件检查:")
            try {
                val homeDir = System.getProperty("user.home")
                val lockFileDir = File(homeDir, ".claude/ide")
                
                appendLine("   Lock文件目录: ${lockFileDir.absolutePath}")
                appendLine("   目录存在: ${if (lockFileDir.exists()) "✅" else "❌"}")
                
                if (lockFileDir.exists()) {
                    val lockFiles = lockFileDir.listFiles { file -> file.name.endsWith(".lock") }
                    appendLine("   Lock文件数量: ${lockFiles?.size ?: 0}")
                    
                    lockFiles?.forEach { file ->
                        val portNum = file.nameWithoutExtension.toIntOrNull()
                        val isValid = if (portNum != null) {
                            LockFileUtil.validateLockFile(portNum)
                        } else false
                        
                        val status = if (isValid) "✅" else "❌"
                        appendLine("     $status ${file.name}")
                    }
                }
            } catch (e: Exception) {
                appendLine("   ❌ Lock文件检查失败: ${e.message}")
            }
            appendLine()

            // 6. 推荐操作
            appendLine("💡 推荐操作:")
            val mcpService = try {
                project.getService(MCPService::class.java)
            } catch (e: Exception) {
                null
            }
            
            if (mcpService == null) {
                appendLine("   1. 重启IDE以重新初始化MCPService")
            } else if (!mcpService.isReadyForConnections()) {
                appendLine("   1. 检查ClaudeCodeServer是否正常启动")
                appendLine("   2. 尝试重新启动MCP服务")
            } else {
                val toolValidation = try {
                    mcpService.validateToolRegistration()
                } catch (e: Exception) {
                    emptyMap()
                }
                
                val missingTools = toolValidation.filter { !it.value }.keys
                if (missingTools.isNotEmpty()) {
                    appendLine("   1. 以下工具未注册，可能需要检查工具管理器:")
                    missingTools.forEach { tool ->
                        appendLine("      - $tool")
                    }
                } else {
                    appendLine("   ✅ 所有系统都正常运行")
                    appendLine("   可以尝试在Claude Code CLI中使用 /ide 命令连接")
                }
            }
        }
    }

    override fun update(e: AnActionEvent) {
        val project = e.project
        e.presentation.isEnabled = project != null
        e.presentation.isVisible = true
    }
}