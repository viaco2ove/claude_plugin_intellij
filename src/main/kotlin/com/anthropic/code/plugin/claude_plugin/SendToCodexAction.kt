package com.anthropic.code.plugin.claude_plugin

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.progress.Task
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.application.ModalityState
import com.intellij.util.concurrency.AppExecutorUtil
import kotlinx.coroutines.runBlocking

class SendToCodexAction : AnAction("发送到codex") {
    private val logger = Logger.getInstance(SendToCodexAction::class.java)
    private val codexService = CodexService.getInstance()

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun actionPerformed(e: AnActionEvent) {
        try {
            val context = extractContext(e)
            val validation = MessageFormatter.validateMessageContent(context)
            if (!validation.isValid()) {
                showError(context, "无效内容", validation.getErrorMessage())
                return
            }

            // 获取Codex工具窗口实例，检查是否有选中的终端
            val codexToolWindow = CodexToolWindow.getInstance(context.project)
            val selectedTerminal = try { codexToolWindow.getSelectedTerminalTitleSafe() } catch (_: Throwable) { codexToolWindow.getSelectedTerminalTitle() }
            
            if (selectedTerminal != null) {
                // 如果有选中终端，直接发送到该终端
                sendToSelectedTerminal(context, selectedTerminal)
            } else {
                // 如果没有选中终端，提示用户先选择终端
                showError(context, "请先选择终端", 
                    "请在Codex工具窗口中选择一个目标终端，然后重试。\n\n" +
                    "操作步骤：\n" +
                    "1. 打开Codex工具窗口\n" +
                    "2. 点击'刷新终端列表'按钮\n" +
                    "3. 从下拉框中选择要发送代码的终端\n" +
                    "4. 重新右键选择'发送到codex'")
            }

        } catch (ex: Exception) {
            logger.error("发送到codex时发生异常", ex)
            val project = e.project ?: return
            Messages.showErrorDialog(project, ex.message ?: "未知错误", "发送到codex失败")
        }
    }
    
    /**
     * 发送到选中的终端
     */
    private fun sendToSelectedTerminal(context: MessageContext, terminalTitle: String) {
        logger.info("发送到选中终端: $terminalTitle")
        
        // 首先在ReadAction中准备消息内容
        com.intellij.openapi.application.ReadAction.nonBlocking<String> {
            MessageFormatter.formatForTerminal(context)
        }.finishOnUiThread(com.intellij.openapi.application.ModalityState.defaultModalityState()) { message ->
            logger.info("格式化的消息: ${message.take(100)}...")
            
            // 在后台线程发送到终端
            com.intellij.openapi.application.ApplicationManager.getApplication().executeOnPooledThread {
                try {
                    // 输出到Codex工具窗口日志
                    val codexToolWindow = CodexToolWindow.getInstance(context.project)
                    codexToolWindow.appendLog("=== 发送到终端: $terminalTitle ===")
                    // 避免日志过长，只打印前200字符
                    codexToolWindow.appendLog("消息预览: ${message.take(200)}...")
                    
                    // 发送到终端
                    val result = try {
                        TerminalHelper.sendToTerminalByTitleSafe(context.project, terminalTitle, message)
                    } catch (_: Throwable) {
                        TerminalHelper.sendToTerminalByTitle(context.project, terminalTitle, message)
                    }
                    
                    // 在EDT线程中更新UI
                    com.intellij.openapi.application.ApplicationManager.getApplication().invokeLater {
                        handleTerminalSendResult(context, terminalTitle, result)
                    }
                    
                } catch (e: Exception) {
                    logger.error("发送到终端时发生异常", e)
                    
                    com.intellij.openapi.application.ApplicationManager.getApplication().invokeLater {
                        showError(context, "发送失败", "发送到终端'$terminalTitle'失败: ${e.message}")
                    }
                }
            }
        }.submit(com.intellij.util.concurrency.AppExecutorUtil.getAppExecutorService())
    }
    
    /**
     * 使用原有的Codex服务发送
     */
    private fun sendToCodexService(context: MessageContext) {
        // 检查Codex是否可用
        if (!codexService.isCodexAvailable()) {
            val errorMessage = buildString {
                appendLine("Codex CLI不可用，请检查以下几点：")
                appendLine()
                appendLine("1. 安装方法：")
                appendLine("   npm install -g @openai/codex")
                appendLine()
                appendLine("2. 验证安装：")
                appendLine("   在终端运行: codex --version")
                appendLine()
                appendLine("3. 如果已安装但仍然出错：")
                appendLine("   - 确保命令在PATH环境变量中")
                appendLine("   - 尝试重启IDE")
                appendLine("   - 使用Tools菜单中的'调试Codex检测'工具")
                appendLine()
                appendLine("当前系统: ${System.getProperty("os.name")}")
            }
            
            showError(context, "Codex不可用", errorMessage)
            return
        }

        // 静默执行，不显示进度条
        com.intellij.openapi.application.ApplicationManager.getApplication().executeOnPooledThread {
            try {
                val message = codexService.formatCodeMessage(context)
                logger.info("静默发送消息到Codex: ${message.take(100)}...")
                
                // 输出调试信息到 Codex 工具窗口
                codexService.logToCodexWindow(context.project, "=== 发送到 Codex ===")
                codexService.logToCodexWindow(context.project, "消息内容: $message")
                
                val response = runBlocking {
                    codexService.sendToCodexQuiet(message, context.project)
                }
                
                // 在EDT线程中更新UI
                com.intellij.openapi.application.ApplicationManager.getApplication().invokeLater {
                    handleCodexResponse(context, response)
                }
                
            } catch (e: Exception) {
                logger.error("发送到Codex时发生异常", e)
                codexService.logToCodexWindow(context.project, "错误: ${e.message}")
                
                com.intellij.openapi.application.ApplicationManager.getApplication().invokeLater {
                    showError(context, "发送失败", "Codex通信异常: ${e.message}")
                }
            }
        }
    }
    
    /**
     * 处理终端发送结果
     */
    private fun handleTerminalSendResult(context: MessageContext, terminalTitle: String, result: TerminalResult) {
        val codexToolWindow = CodexToolWindow.getInstance(context.project)
        
        when {
            result.isSuccess() -> {
                val fileInfo = context.getFileName() ?: "代码"
                val selectionInfo = if (context.hasSelection()) " (选中代码)" else ""
                showInfo(context, "发送成功", "已成功发送 $fileInfo$selectionInfo 到终端 '$terminalTitle'")
                codexToolWindow.appendLog("发送成功到终端: $terminalTitle")
            }
            else -> {
                showError(context, "发送失败", result.getErrorMessage())
                codexToolWindow.appendLog("发送失败: ${result.getErrorMessage()}")
            }
        }
    }
    
    

    override fun update(e: AnActionEvent) {
        val project = e.project
        val editor: Editor? = e.getData(CommonDataKeys.EDITOR)
        var file: VirtualFile? = e.getData(CommonDataKeys.VIRTUAL_FILE)
        if (file == null && editor != null) {
            file = com.intellij.openapi.fileEditor.FileDocumentManager.getInstance().getFile(editor.document)
        }
        val hasSelection = editor?.selectionModel?.hasSelection() == true
        e.presentation.isVisible = project != null
        e.presentation.isEnabled = (hasSelection || file != null)
        e.presentation.text = if (hasSelection) "发送到codex（选中内容）" else "发送到codex（文件）"
        e.presentation.description = if (hasSelection) "发送选中的代码片段到codex进行分析" else "发送整个文件到codex进行分析"
    }

    private fun extractContext(e: AnActionEvent): MessageContext {
        val project = e.project ?: throw IllegalStateException("项目信息不可用")
        val editor: Editor? = e.getData(CommonDataKeys.EDITOR)
        var file: VirtualFile? = e.getData(CommonDataKeys.VIRTUAL_FILE)
        if (file == null && editor != null) {
            file = com.intellij.openapi.fileEditor.FileDocumentManager.getInstance().getFile(editor.document)
        }
        val selectedText = editor?.selectionModel?.selectedText
        return MessageContext(project = project, file = file, selectedText = selectedText, editor = editor)
    }

    private fun handleCodexResponse(context: MessageContext, response: CodexResponse) {
        when (response) {
            is CodexResponse.Success -> {
                val content = response.getResponseContent()
                if (content.isNotBlank()) {
                    // 显示Codex的响应
                    showCodexResult(context, content)
                } else {
                    showError(context, "响应为空", "Codex返回了空的响应")
                }
            }
            is CodexResponse.Error -> {
                showError(context, "Codex错误", response.getErrorMessage())
            }
        }
    }

    private fun showCodexResult(context: MessageContext, content: String) {
        val fileInfo = context.getFileName() ?: "代码"
        val selectionInfo = if (context.hasSelection()) " (选中代码)" else ""
        val title = "Codex分析结果: $fileInfo$selectionInfo"
        
        // 创建一个可滚动的对话框显示结果
        val dialog = CodexResultDialog(context.project, title, content)
        dialog.show()
    }

    private fun showInfo(context: MessageContext, title: String, message: String) {
        Messages.showInfoMessage(context.project, message, title)
    }

    private fun showError(context: MessageContext, title: String, message: String) {
        Messages.showErrorDialog(context.project, message, title)
    }
}
