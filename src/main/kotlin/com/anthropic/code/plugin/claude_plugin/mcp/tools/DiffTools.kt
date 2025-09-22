package com.anthropic.code.plugin.claude_plugin.mcp.tools

import com.anthropic.code.plugin.claude_plugin.mcp.models.OpenDiffToolArgs
import com.anthropic.code.plugin.claude_plugin.service.MCPService
import com.intellij.diff.DiffContentFactory
import com.intellij.diff.DiffDialogHints
import com.intellij.diff.DiffManager
import com.intellij.diff.DiffRequestPanel
import com.intellij.diff.contents.DiffContent
import com.intellij.diff.requests.SimpleDiffRequest
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.editor.Document
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileTypes.FileTypeManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowManager
import com.intellij.ui.components.JBPanel
import com.intellij.ui.content.ContentFactory
import com.intellij.util.ui.JBUI
import javax.swing.*
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.FlowLayout
import io.modelcontextprotocol.kotlin.sdk.server.Server
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellableContinuation

object DiffTools {
    private val logger = logger<DiffTools>()

    fun addTools(project: Project, mcpServer: Server, mcpService: MCPService) {
        logger.info("注册Diff相关的MCP工具")
        registerOpenDiff(project, mcpServer, mcpService)
        registerCloseAllDiffTabs(project, mcpServer)
    }

    private fun registerOpenDiff(project: Project, mcpServer: Server, mcpService: MCPService) {
        mcpServer.addTool(
            name = "openDiff",
            description = "Opens a diff in the IDE",
            schema = mapOf(
                "type" to "object",
                "properties" to mapOf(
                    "filePath" to mapOf("type" to "string"),
                    "originalContent" to mapOf("type" to "string"),
                    "modifiedContent" to mapOf("type" to "string"),
                    "tabName" to mapOf("type" to "string")
                ),
                "required" to listOf("filePath", "originalContent", "modifiedContent")
            )
        ) { args ->
            handleOpenDiff(project, args as OpenDiffToolArgs)
        }
    }

    private fun registerCloseAllDiffTabs(project: Project, mcpServer: Server) {
        mcpServer.addTool(
            name = "closeAllDiffTabs",
            description = "Closes all diff tabs in the IDE",
            schema = mapOf(
                "type" to "object",
                "properties" to mapOf<String, Any>()
            )
        ) { _ ->
            handleCloseAllDiffTabs(project)
        }
    }

    suspend fun handleOpenDiff(project: Project, args: OpenDiffToolArgs): JsonObject {
        logger.info("开始处理openDiff调用: filePath=${args.filePath}, tabName=${args.tabName}")
        return suspendCancellableCoroutine { continuation ->
            ApplicationManager.getApplication().invokeLater {
                try {
                    logger.info("在EDT中执行openDiff，查找文件: ${args.filePath}")
                    val virtualFile = LocalFileSystem.getInstance().findFileByPath(args.filePath)
                    logger.info("找到虚拟文件: ${virtualFile?.path ?: "null"}")
                    
                    // 创建自定义diff面板并显示，传入continuation来处理响应
                    showCustomDiffPanel(project, args, virtualFile, continuation)
                    
                } catch (e: Exception) {
                    logger.error("Error opening diff for: ${args.filePath}", e)
                    continuation.resume(createErrorResponse("Error opening diff: ${e.message}"))
                }
            }
        }
    }
    
    private fun showCustomDiffPanel(project: Project, args: OpenDiffToolArgs, virtualFile: VirtualFile?, continuation: CancellableContinuation<JsonObject>) {
        val disposable = Disposer.newDisposable("ClaudeDiffPanel")
        
        try {
            val fileType = if (virtualFile != null) {
                virtualFile.fileType
            } else {
                FileTypeManager.getInstance().getFileTypeByFileName(args.filePath)
            }
            
            val contentFactory = DiffContentFactory.getInstance()
            val originalContent: DiffContent = contentFactory.create(project, args.originalContent, fileType)
            val modifiedContent: DiffContent = contentFactory.create(project, args.modifiedContent, fileType)

            val diffRequest = SimpleDiffRequest(
                args.tabName ?: "Claude Code Diff: ${args.filePath}",
                originalContent,
                modifiedContent,
                "Original",
                "Modified"
            )
            
            // 创建自定义的diff面板
            val diffPanel = DiffManager.getInstance().createRequestPanel(project, disposable, null)
            diffPanel.setRequest(diffRequest)
            
            // 创建带有按钮的容器面板（先不传入dialog参数）
            val containerPanel = createDiffContainerPanel(project, diffPanel, virtualFile, args.modifiedContent, disposable)
            
            // 发送diff已打开的成功响应（立即返回）
            continuation.resume(createSuccessResponse("Diff opened successfully for: ${args.filePath}"))
            
            // 使用模态对话框显示（异步操作，不需要响应）
            showDiffInDialog(project, diffPanel, virtualFile, args.modifiedContent, args.tabName ?: "Claude Diff", disposable)
            
        } catch (e: Exception) {
            logger.error("创建自定义diff面板失败", e)
            Disposer.dispose(disposable)
            // 如果自定义面板失败，使用默认的diff显示
            showFallbackDiff(project, args, virtualFile)
            continuation.resume(createErrorResponse("Failed to create custom diff panel"))
        }
    }
    
    private fun createDiffContainerPanel(project: Project, diffPanel: DiffRequestPanel, virtualFile: VirtualFile?, newContent: String, disposable: Disposable, dialog: DialogWrapper? = null): JComponent {
        val containerPanel = JBPanel<JBPanel<*>>(BorderLayout())
        
        // 添加diff面板
        containerPanel.add(diffPanel.component, BorderLayout.CENTER)
        
        // 创建按钮面板
        val buttonPanel = JPanel(FlowLayout(FlowLayout.LEFT))
        buttonPanel.border = JBUI.Borders.empty(8)
        
        // 创建接受按钮
        val applyButton = JButton("Accept")
        applyButton.addActionListener {
            logger.info("Accept按钮被点击")
            try {
                applyChanges(project, virtualFile, newContent)
                // 应用修改后关闭对话框
                dialog?.close(DialogWrapper.OK_EXIT_CODE)
                Disposer.dispose(disposable)
                logger.info("diff对话框已关闭，修改已应用")
            } catch (ex: Exception) {
                logger.error("Accept按钮处理异常", ex)
                Messages.showErrorDialog(project, "处理Accept操作时发生错误: ${ex.message}", "Claude Code")
            }
        }
        
        // 创建拒绝按钮
        val rejectButton = JButton("Reject")
        rejectButton.addActionListener {
            logger.info("Reject按钮被点击")
            try {
                rejectChanges(project, disposable)
                // 拒绝修改后关闭对话框
                dialog?.close(DialogWrapper.CANCEL_EXIT_CODE)
                Disposer.dispose(disposable)
                logger.info("diff对话框已关闭，修改已拒绝")
            } catch (ex: Exception) {
                logger.error("Reject按钮处理异常", ex)
                Messages.showErrorDialog(project, "处理Reject操作时发生错误: ${ex.message}", "Claude Code")
            }
        }
        
        buttonPanel.add(applyButton)
        buttonPanel.add(rejectButton)
        
        // 添加按钮面板到容器的底部
        containerPanel.add(buttonPanel, BorderLayout.SOUTH)
        
        return containerPanel
    }
    
    private fun applyChanges(project: Project, virtualFile: VirtualFile?, newContent: String) {
        logger.info("开始应用代码修改")
        try {
            if (virtualFile != null && virtualFile.isValid) {
                logger.info("虚拟文件有效: ${virtualFile.path}")
                val document: Document? = FileDocumentManager.getInstance().getDocument(virtualFile)
                if (document != null) {
                    logger.info("获取文档对象成功，开始写入内容")
                    WriteCommandAction.runWriteCommandAction(project) {
                        document.setText(newContent)
                        FileDocumentManager.getInstance().saveDocument(document)
                    }
                    logger.info("代码修改应用成功")
                    Messages.showInfoMessage(project, "Code changes applied successfully!", "Claude Code")
                } else {
                    val errorMsg = "无法获取文档对象: ${virtualFile.path}"
                    logger.error(errorMsg)
                    Messages.showErrorDialog(project, "Cannot get document object", "Apply Changes Failed")
                }
            } else {
                val errorMsg = "虚拟文件不存在或无效: ${virtualFile?.path ?: "null"}"
                logger.error(errorMsg)
                Messages.showErrorDialog(project, "File does not exist or is invalid", "Apply Changes Failed")
            }
        } catch (ex: Exception) {
            val errorMsg = "应用修改时发生错误: ${ex.message}"
            logger.error(errorMsg, ex)
            Messages.showErrorDialog(project, "Error applying changes: ${ex.message}", "Apply Changes Failed")
        }
    }
    
    private fun rejectChanges(project: Project, disposable: Disposable) {
        logger.info("用户拒绝了代码修改")
        Messages.showInfoMessage(project, "Code changes rejected", "Claude Code")
    }
    
    private fun closeDiffPanel(project: Project, disposable: Disposable) {
        try {
            // 关闭tool window中的当前content
            val toolWindowManager = ToolWindowManager.getInstance(project)
            val toolWindow: ToolWindow? = toolWindowManager.getToolWindow("Claude Code Diff")
            
            if (toolWindow != null) {
                val contentManager = toolWindow.contentManager
                val selectedContent = contentManager.selectedContent
                if (selectedContent != null) {
                    contentManager.removeContent(selectedContent, true)
                    logger.info("已关闭diff面板")
                }
            }
            
            // 清理disposable资源
            Disposer.dispose(disposable)
        } catch (e: Exception) {
            logger.error("关闭diff面板时发生错误", e)
        }
    }
    
    private fun showFallbackDiff(project: Project, args: OpenDiffToolArgs, virtualFile: VirtualFile?) {
        val fileType = if (virtualFile != null) {
            virtualFile.fileType
        } else {
            FileTypeManager.getInstance().getFileTypeByFileName(args.filePath)
        }
        
        val contentFactory = DiffContentFactory.getInstance()
        val originalContent: DiffContent = contentFactory.create(project, args.originalContent, fileType)
        val modifiedContent: DiffContent = contentFactory.create(project, args.modifiedContent, fileType)

        val diffRequest = SimpleDiffRequest(
            args.tabName ?: "Claude Code Diff: ${args.filePath}",
            originalContent,
            modifiedContent,
            "Original",
            "Modified"
        )
        
        DiffManager.getInstance().showDiff(project, diffRequest, DiffDialogHints.DEFAULT)
    }
    
    private fun showDiffInDialog(project: Project, diffPanel: DiffRequestPanel, virtualFile: VirtualFile?, newContent: String, title: String, disposable: Disposable) {
        val dialog = object : DialogWrapper(project) {
            init {
                this.title = title
                isModal = true
                init()
                setSize(1000, 600)
            }
            
            override fun createCenterPanel(): JComponent {
                // 创建带有自定义按钮的容器面板
                return createDiffContainerPanel(project, diffPanel, virtualFile, newContent, disposable, this)
            }
            
            override fun createActions(): Array<Action> {
                // 不显示默认的OK/Cancel按钮，因为我们有自定义的Accept/Reject按钮
                return arrayOf()
            }
            
            override fun dispose() {
                super.dispose()
                Disposer.dispose(disposable)
            }
        }
        
        dialog.show()
    }
    
    private fun showDiffInToolWindow(project: Project, component: JComponent, title: String, disposable: Disposable) {
        val toolWindowManager = ToolWindowManager.getInstance(project)
        val toolWindow: ToolWindow? = toolWindowManager.getToolWindow("Claude Code Diff")
        
        if (toolWindow != null) {
            val content = ContentFactory.getInstance().createContent(component, title, false)
            content.isCloseable = true
            
            // 在content被关闭时清理disposable
            content.setDisposer(disposable)
            
            toolWindow.contentManager.addContent(content)
            toolWindow.contentManager.setSelectedContent(content)
            toolWindow.activate(null)
        } else {
            // 如果没有tool window，使用默认的diff显示
            logger.warn("Claude Code Diff tool window not found, using default diff display")
            Disposer.dispose(disposable)
        }
    }

    private fun createSuccessResponse(message: String): JsonObject {
        return JsonObject(mapOf(
            "jsonrpc" to JsonPrimitive("2.0"),
            "result" to JsonPrimitive(message)
        ))
    }

    private fun createErrorResponse(message: String): JsonObject {
        return JsonObject(mapOf(
            "jsonrpc" to JsonPrimitive("2.0"),
            "error" to JsonObject(mapOf(
                "code" to JsonPrimitive(-1),
                "message" to JsonPrimitive(message)
            ))
        ))
    }

    suspend fun handleCloseAllDiffTabs(project: Project): JsonObject {
        logger.info("开始关闭所有diff标签页")
        return suspendCancellableCoroutine { continuation ->
            ApplicationManager.getApplication().invokeLater {
                try {
                    val toolWindowManager = ToolWindowManager.getInstance(project)
                    val diffToolWindow = toolWindowManager.getToolWindow("Claude Code Diff")
                    
                    var closedCount = 0
                    if (diffToolWindow != null) {
                        val contentManager = diffToolWindow.contentManager
                        val contents = contentManager.contents
                        
                        logger.info("找到 ${contents.size} 个diff内容标签")
                        
                        // 关闭所有内容
                        contents.forEach { content ->
                            try {
                                contentManager.removeContent(content, true)
                                closedCount++
                                logger.info("关闭diff标签: ${content.displayName}")
                            } catch (e: Exception) {
                                logger.warn("关闭diff标签失败: ${content.displayName}", e)
                            }
                        }
                        
                        logger.info("成功关闭 $closedCount 个diff标签页")
                    } else {
                        logger.info("未找到Claude Code Diff工具窗口")
                    }
                    
                    continuation.resume(createSuccessResponse("Successfully closed $closedCount diff tabs"))
                    
                } catch (e: Exception) {
                    logger.error("关闭所有diff标签页失败", e)
                    continuation.resume(createErrorResponse("Failed to close diff tabs: ${e.message}"))
                }
            }
        }
    }
    
    suspend fun handleCloseTabByName(project: Project, tabName: String): JsonObject {
        return suspendCancellableCoroutine { continuation ->
            ApplicationManager.getApplication().invokeLater {
                try {
                    logger.info("开始根据tab_name关闭标签页: $tabName")
                    
                    val toolWindowManager = ToolWindowManager.getInstance(project)
                    val diffToolWindow = toolWindowManager.getToolWindow("Claude Code Diff")
                    
                    var found = false
                    if (diffToolWindow != null) {
                        val contentManager = diffToolWindow.contentManager
                        val contents = contentManager.contents
                        
                        logger.info("在 ${contents.size} 个diff内容中查找匹配的标签页")
                        
                        // 查找匹配的标签页
                        for (content in contents) {
                            if (content.displayName == tabName || content.tabName == tabName) {
                                try {
                                    contentManager.removeContent(content, true)
                                    found = true
                                    logger.info("成功关闭diff标签页: ${content.displayName}")
                                    break
                                } catch (e: Exception) {
                                    logger.warn("关闭diff标签页失败: ${content.displayName}", e)
                                }
                            }
                        }
                    }
                    
                    if (found) {
                        continuation.resume(createSuccessResponse("Successfully closed tab: $tabName"))
                    } else {
                        logger.warn("未找到匹配的标签页: $tabName")
                        continuation.resume(createErrorResponse("Tab not found: $tabName"))
                    }
                    
                } catch (e: Exception) {
                    logger.error("根据名称关闭标签页失败: $tabName", e)
                    continuation.resume(createErrorResponse("Failed to close tab: ${e.message}"))
                }
            }
        }
    }
}