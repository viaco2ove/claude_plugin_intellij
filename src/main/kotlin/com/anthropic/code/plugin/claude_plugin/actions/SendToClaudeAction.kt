package com.anthropic.code.plugin.claude_plugin.actions

import com.anthropic.code.plugin.claude_plugin.startup.ClaudeCodeServer
import com.anthropic.code.plugin.claude_plugin.settings.ClaudePluginSettings
import com.anthropic.code.plugin.claude_plugin.MessageContext
import com.anthropic.code.plugin.claude_plugin.codex.MessageFormatter
import com.anthropic.code.plugin.claude_plugin.TerminalAvailability
import com.anthropic.code.plugin.claude_plugin.TerminalHelper
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.wm.ToolWindowManager
import com.intellij.openapi.application.ApplicationManager
import java.io.File

class SendToClaudeAction : AnAction("发送到Claude Code") {
    private val logger = Logger.getInstance(SendToClaudeAction::class.java)

    override fun getActionUpdateThread(): ActionUpdateThread {
        return ActionUpdateThread.BGT
    }

    override fun actionPerformed(e: AnActionEvent) {
        try {
            // 1. 提取上下文信息
            val context = extractContext(e)
            logger.info("开始处理发送请求: ${context.getDescription()}")

            // 2. 验证消息内容
            val validation = MessageFormatter.validateMessageContent(context)
            if (!validation.isValid()) {
                showErrorMessage(context.project, "无效内容", validation.getErrorMessage())
                return
            }

            // 3. 根据设置选择通信模式
            val settings = ClaudePluginSettings.Companion.getInstance()
            when (settings.defaultMode) {
                "terminal" -> handleTerminalMode(context)
                "panel" -> handlePanelMode(context)
                else -> {
                    logger.warn("未知的通信模式: ${settings.defaultMode}, 使用终端模式")
                    handleTerminalMode(context)
                }
            }

        } catch (ex: Exception) {
            logger.error("处理发送请求时发生异常", ex)
            showErrorMessage(
                e.project ?: return,
                "操作失败",
                "发送到Claude Code时发生异常：${ex.message}\n请查看IDE日志了解详细信息。"
            )
        }
    }

    /**
     * 从事件中提取上下文信息
     */
    private fun extractContext(e: AnActionEvent): MessageContext {
        val project = e.project
            ?: throw IllegalStateException("项目信息不可用")

        val editor: Editor? = e.getData(CommonDataKeys.EDITOR)
        var file: VirtualFile? = e.getData(CommonDataKeys.VIRTUAL_FILE)

        // 如果没有文件信息但有编辑器，尝试从编辑器获取文件
        if (file == null && editor != null) {
            file = FileDocumentManager
                .getInstance().getFile(editor.document)
        }

        val selectedText = editor?.selectionModel?.selectedText

        return MessageContext(
            project = project,
            file = file,
            selectedText = selectedText,
            editor = editor
        )
    }

    /**
     * 处理终端模式
     * 不要直接操作终端。是跟claude code cli 通信
     * 第一步检查是否连上了 claude code cli 没有连上就直接提示用户
     * 连上了就发送给claude code cli ，整个流程终端不会直接参与
     */
    private fun handleTerminalMode(context: MessageContext) {
        logger.info("使用终端模式处理 - 检查Claude Code CLI连接状态")

        try {
            // 1. 检查是否连接到Claude Code CLI
            val server = ClaudeCodeServer.Companion.getInstance()
            val cliConnectionStatus = checkClaudeCodeCLIConnection(server, context.project)

            if (!cliConnectionStatus.isConnected) {
                // CLI未连接，提示用户
                showCLIConnectionGuide(context.project, cliConnectionStatus.message)
                return
            }

            // 2. 格式化消息
            val message = try {
                formatMessageForTerminal(context)
            } catch (e: Exception) {
                logger.error("格式化终端模式消息失败", e)
                showErrorMessage(context.project, "格式化错误", "无法格式化消息: ${e.message}")
                return
            }
            logger.info("终端模式消息格式化完成: ${message.length} 个字符")

            // 3. 异步发送消息到Claude Code CLI（而非直接终端）
            ApplicationManager.getApplication().executeOnPooledThread {
                try {
                    logger.info("开始发送消息到Claude Code CLI...")
                    val success = server.sendMessageToClaudeCode(message)

                    ApplicationManager.getApplication().invokeLater {
                        if (success) {
                            logger.info("消息已成功发送到Claude Code CLI")
                            showSuccessMessage(context, "Claude Code CLI")
                        } else {
                            logger.warn("发送到Claude Code CLI失败")
                            showErrorMessage(
                                context.project,
                                "发送失败",
                                "发送到Claude Code CLI失败。\n请检查：\n" +
                                        "1. Claude Code CLI是否仍在运行\n" +
                                        "2. 使用 /ide 命令重新连接\n" +
                                        "3. 确认工作目录匹配"
                            )
                        }
                    }
                } catch (e: Exception) {
                    logger.error("发送到Claude Code CLI时发生异常", e)
                    ApplicationManager.getApplication().invokeLater {
                        showErrorMessage(
                            context.project,
                            "发送异常",
                            "发送到Claude Code CLI时发生异常：${e.message}"
                        )
                    }
                }
            }

        } catch (e: Exception) {
            logger.error("终端模式处理失败", e)
            showErrorMessage(
                context.project,
                "终端模式错误",
                "终端模式处理时发生异常：${e.message}"
            )
        }
    }

    /**
     * CLI连接状态数据类
     */
    private data class CLIConnectionStatus(
        val isConnected: Boolean,
        val message: String,
        val projectPath: String? = null,
        val authenticatedConnections: Int = 0
    )

    /**
     * 检查Claude Code CLI连接状态
     */
    private fun checkClaudeCodeCLIConnection(server: ClaudeCodeServer, project: Project): CLIConnectionStatus {
        return try {
            // 1. 检查WebSocket服务器是否运行
            val serverInfo = server.getServerInfo()
            if (!serverInfo.contains("运行在端口")) {
                return CLIConnectionStatus(
                    isConnected = false,
                    message = "WebSocket服务器未启动。请重启IDE或检查插件状态。"
                )
            }

            // 2. 检查是否有已认证的连接
            val detailedStatus = server.getDetailedStatus()
            val authenticatedConnections = extractAuthenticatedConnectionCount(detailedStatus)

            if (authenticatedConnections == 0) {
                val projectPath = project.basePath
                val workingDirectoryGuide = if (projectPath != null) {
                    "请在终端中切换到项目目录：\ncd \"$projectPath\""
                } else {
                    "请在终端中切换到项目根目录"
                }

                return CLIConnectionStatus(
                    isConnected = false,
                    message = "Claude Code CLI未连接到IDE。\n\n连接步骤：\n1. ${workingDirectoryGuide}\n2. 运行: claude-code\n3. 使用命令: /ide\n4. 选择当前IDE实例连接",
                    projectPath = projectPath,
                    authenticatedConnections = authenticatedConnections
                )
            }

            // 3. 连接正常
            logger.info("Claude Code CLI连接状态正常，已认证连接数: $authenticatedConnections")
            return CLIConnectionStatus(
                isConnected = true,
                message = "Claude Code CLI已连接",
                projectPath = project.basePath,
                authenticatedConnections = authenticatedConnections
            )

        } catch (e: Exception) {
            logger.error("检查Claude Code CLI连接状态失败", e)
            return CLIConnectionStatus(
                isConnected = false,
                message = "检查CLI连接状态时发生错误：${e.message}"
            )
        }
    }

    /**
     * 从详细状态中提取已认证连接数
     * 现在支持检查多种连接状态：authenticated 和 initialized
     */
    private fun extractAuthenticatedConnectionCount(detailedStatus: String): Int {
        return try {
            // 首先尝试匹配已认证连接
            val authRegex = Regex("已认证连接: (\\d+)")
            val authMatch = authRegex.find(detailedStatus)
            val authCount = authMatch?.groupValues?.get(1)?.toIntOrNull() ?: 0

            // 如果没有已认证连接，检查是否有初始化完成的连接
            if (authCount == 0) {
                // 直接从服务器获取连接状态，支持 MCP 初始化完成的连接
                val server = ClaudeCodeServer.Companion.getInstance()
                val validConnections = server.authenticatedConnectionCount() +
                                     server.getInitializedConnectionCount()
                logger.info("检测到有效连接数: $validConnections (已认证: ${server.authenticatedConnectionCount()}, 已初始化: ${server.getInitializedConnectionCount()})")
                return validConnections
            }

            authCount
        } catch (e: Exception) {
            logger.warn("解析认证连接数失败", e)
            0
        }
    }

    /**
     * 显示CLI连接引导
     */
    private fun showCLIConnectionGuide(project: Project, message: String) {
        logger.info("显示CLI连接引导")
        showWarningMessage(
            project,
            "Claude Code CLI未连接",
            message
        )
    }

    /**
     * 为终端模式格式化消息 - 生成at-mention引用
     */
    private fun formatMessageForTerminal(context: MessageContext): String {
        val file = context.file ?: throw IllegalArgumentException("需要文件信息")

        val projectPath = context.project.basePath ?: ""
        val relativePath = getRelativePath(projectPath, file.path)

        return when {
            context.hasSelection() -> {
                // 有选中内容：生成带行号的at-mention引用
                val editor = context.editor
                val lineRange = if (editor != null && context.selectedText != null) {
                    getSelectedLineRange(editor, context.selectedText)
                } else {
                    ""
                }

                if (lineRange.isNotEmpty()) {
//                    命令行显示的是"@${relativePath}#L${lineRange}",但是@不需要发送
                    "${relativePath}#L${lineRange}"
                } else {
//                      命令行显示的是"@${relativePath}"
                    "${relativePath}"
                }
            }
            else -> {
                // 无选中内容：生成文件引用
                //命令行显示的是"@${relativePath}",但是@不需要发送
                "${relativePath}"
            }
        }
    }

    /**
     * 处理终端不可用的情况
     */
    private fun handleTerminalNotReady(context: MessageContext, availability: TerminalAvailability) {
        logger.warn("终端不可用: $availability")

        when (availability) {
            TerminalAvailability.NOT_AVAILABLE -> {
                // 尝试激活终端窗口
                val activated = TerminalHelper.activateTerminalWindow(context.project)
                if (activated) {
                    showInfoMessage(
                        context.project,
                        "需要终端会话",
                        "已激活终端窗口。请创建新的终端会话，然后重新尝试。"
                    )
                } else {
                    showErrorMessage(context.project, "终端不可用", availability.getHelpMessage())
                }
            }
            else -> {
                showErrorMessage(context.project, "终端不可用", availability.getHelpMessage())
            }
        }
    }

    /**
     * 处理IDE模式（面板模式）
     */
    private fun handlePanelMode(context: MessageContext) {
        logger.info("使用IDE模式处理")

        // 1. 检查WebSocket服务器状态
        val server = ClaudeCodeServer.Companion.getInstance()
        val serverInfo = server.getServerInfo()

        if (!serverInfo.contains("运行在端口")) {
            showWarningMessage(
                context.project,
                "服务器未启动",
                "Claude Code WebSocket服务器未启动。\n请重启IDE或检查插件状态。"
            )
            return
        }

        // 2. 激活工具窗口
        val toolWindow = ToolWindowManager.Companion.getInstance(context.project).getToolWindow("Claude Code")
        toolWindow?.activate(null)

        // 3. 格式化消息
        val message = try {
            formatMessageForPanel(context)
        } catch (e: Exception) {
            logger.error("格式化IDE模式消息失败", e)
            showErrorMessage(context.project, "格式化错误", "无法格式化消息: ${e.message}")
            return
        }

        // 4. 异步发送消息到Claude Code（通过WebSocket连接的客户端）
        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                // 直接发送到已连接的Claude Code客户端
                val success = server.sendMessageToClaudeCode(message)
                ApplicationManager.getApplication().invokeLater {
                    if (success) {
                        showSuccessMessage(context, "Claude Code")
                    } else {
                        showErrorMessage(
                            context.project,
                            "发送失败",
                            "发送失败。请确保：\n" +
                                    "1. Claude Code CLI已连接到IDE\n" +
                                    "2. 使用/ide命令连接到正确的项目目录\n" +
                                    "3. WebSocket连接正常"
                        )
                    }
                }
            } catch (e: Exception) {
                logger.error("IDE模式发送异常", e)
                val errorMsg = getDetailedErrorMessage(e)
                ApplicationManager.getApplication().invokeLater {
                    showErrorMessage(context.project, "发送异常", errorMsg)
                }
            }
        }
    }

    /**
     * 为IDE面板模式格式化消息
     */
    private fun formatMessageForPanel(context: MessageContext): String {
        val file = context.file ?: throw IllegalArgumentException("需要文件信息")

        val projectPath = context.project.basePath ?: ""
        val relativePath = getRelativePath(projectPath, file.path)
        val language = getLanguageFromExtension(file.extension)

        return when {
            context.hasSelection() -> {
                // 有选中内容：提供文件上下文和代码片段
                val editor = context.editor
                val lineRange = if (editor != null && context.selectedText != null) {
                    getSelectedLineRange(editor, context.selectedText)
                } else {
                    ""
                }
                val locationInfo = if (lineRange.isNotEmpty()) {
                    "文件 `$relativePath` 第 $lineRange 行:"
                } else {
                    "文件 `$relativePath`:"
                }

                "$locationInfo\n\n```$language\n${context.selectedText}\n```"
            }
            else -> {
                // 无选中内容：只提供文件路径
                "请分析文件: `$relativePath`"
            }
        }
    }

    /**
     * 获取项目相对路径
     */
    private fun getRelativePath(projectPath: String, filePath: String): String {
        return try {
            val projectFile = File(projectPath).canonicalFile
            val file = File(filePath).canonicalFile

            val relativePath = projectFile.toURI().relativize(file.toURI()).path
            // 确保使用正斜杠
            relativePath.replace('\\', '/')
        } catch (e: Exception) {
            logger.warn("路径解析失败", e)
            // 降级到文件名
            File(filePath).name
        }
    }

    /**
     * 获取选中行号范围
     */
    private fun getSelectedLineRange(editor: Editor?, selectedText: String?): String {
        if (editor == null || selectedText.isNullOrEmpty()) return ""

        return try {
            val selectionModel = editor.selectionModel
            val document = editor.document

            val startOffset = selectionModel.selectionStart
            val endOffset = selectionModel.selectionEnd

            val startLine = document.getLineNumber(startOffset) + 1 // 1-based
            val endLine = document.getLineNumber(endOffset) + 1

            if (startLine == endLine) {
                startLine.toString()
            } else {
                "$startLine-$endLine"
            }
        } catch (e: Exception) {
            logger.warn("获取行号范围失败", e)
            ""
        }
    }

    /**
     * 根据文件扩展名获取语言
     */
    private fun getLanguageFromExtension(extension: String?): String {
        return when (extension?.lowercase()) {
            "java" -> "java"
            "kt", "kts" -> "kotlin"
            "js", "jsx" -> "javascript"
            "ts", "tsx" -> "typescript"
            "py" -> "python"
            "cpp", "cc", "cxx" -> "cpp"
            "c" -> "c"
            "cs" -> "csharp"
            "php" -> "php"
            "rb" -> "ruby"
            "go" -> "go"
            "rs" -> "rust"
            "swift" -> "swift"
            "scala" -> "scala"
            "sh", "bash" -> "bash"
            "sql" -> "sql"
            "html", "htm" -> "html"
            "css" -> "css"
            "xml" -> "xml"
            "json" -> "json"
            "yaml", "yml" -> "yaml"
            "md" -> "markdown"
            "txt" -> "text"
            else -> ""
        }
    }

    /**
     * 获取详细的错误信息
     */
    private fun getDetailedErrorMessage(error: Throwable): String {
        return when {
            error.message?.contains("connection", true) == true ||
                    error.message?.contains("connect", true) == true ->
                "连接失败。请检查Claude Code是否正在运行。\n错误: ${error.message}"
            error.message?.contains("timeout", true) == true ->
                "请求超时。Claude Code可能响应缓慢。\n错误: ${error.message}"
            error.message?.contains("auth", true) == true ->
                "认证失败。请重启Claude Code并重新连接。\n错误: ${error.message}"
            else ->
                "发送异常：${error.message}\n请查看IDE日志了解详细信息。"
        }
    }

    /**
     * 显示成功消息
     */
    private fun showSuccessMessage(context: MessageContext, mode: String) {
        val fileInfo = context.getFileName() ?: "内容"
        val selectionInfo = if (context.hasSelection()) " (选中代码)" else ""
        showInfoMessage(
            context.project,
            "发送成功",
            "已发送到$mode: $fileInfo$selectionInfo"
        )
    }

    /**
     * 显示信息消息
     */
    private fun showInfoMessage(project: Project, title: String, message: String) {
        Messages.showInfoMessage(project, message, title)
    }

    /**
     * 显示警告消息
     */
    private fun showWarningMessage(project: Project, title: String, message: String) {
        Messages.showWarningDialog(project, message, title)
    }

    /**
     * 显示错误消息
     */
    private fun showErrorMessage(project: Project, title: String, message: String) {
        Messages.showErrorDialog(project, message, title)
    }

    override fun update(e: AnActionEvent) {
        val project = e.project
        val editor = e.getData(CommonDataKeys.EDITOR)
        var file = e.getData(CommonDataKeys.VIRTUAL_FILE)

        // 如果没有文件信息但有编辑器，尝试从编辑器获取文件
        if (file == null && editor != null) {
            file = FileDocumentManager.getInstance().getFile(editor.document)
        }

        val hasSelection = editor?.selectionModel?.hasSelection() == true

        // 基本可见性：有项目就显示
        val isVisible = project != null

        // 判断是否可用
        val isEnabled = when {
            hasSelection -> true // 有选中文本始终可用
            file != null -> isValidFileType(file) // 有文件且文件类型有效
            else -> false
        }

        // 更新显示文本和描述
        when {
            hasSelection -> {
                e.presentation.text = "发送选中代码到Claude Code"
                e.presentation.description = "发送选中的代码片段到Claude Code进行分析"
            }
            file != null -> {
                e.presentation.text = "发送文件到Claude Code"
                e.presentation.description = "发送整个文件到Claude Code进行分析"
            }
            else -> {
                e.presentation.text = "发送到Claude Code"
                e.presentation.description = "发送内容到Claude Code进行分析"
            }
        }

        e.presentation.isVisible = isVisible
        e.presentation.isEnabled = isEnabled
    }

    private fun isValidFileType(file: VirtualFile): Boolean {
        // 排除二进制文件和一些不适合分析的文件类型
        val name = file.name.lowercase()
        val extension = file.extension?.lowercase()

        // 排除的文件类型
        val excludedExtensions = setOf(
            "class", "jar", "war", "ear", // Java字节码
            "exe", "dll", "so", "dylib", // 可执行文件和库
            "png", "jpg", "jpeg", "gif", "bmp", "svg", // 图像文件
            "mp3", "mp4", "wav", "avi", "mov", // 媒体文件
            "zip", "rar", "7z", "tar", "gz", // 压缩文件
            "pdf", "doc", "docx", "xls", "xlsx" // 办公文档
        )

        return extension !in excludedExtensions && !file.isDirectory
    }
}