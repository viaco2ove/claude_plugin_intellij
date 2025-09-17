package com.anthropic.code.plugin.claude_plugin

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.vfs.VirtualFile

class SendToCodexAction : AnAction("发送到codex") {
    private val logger = Logger.getInstance(SendToCodexAction::class.java)

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun actionPerformed(e: AnActionEvent) {
        try {
            val context = extractContext(e)
            val validation = MessageFormatter.validateMessageContent(context)
            if (!validation.isValid()) {
                showError(context, "无效内容", validation.getErrorMessage())
                return
            }

            val message = MessageFormatter.formatForTerminal(context)
            // 优先通过终端注入到 codex CLI
            val result = TerminalHelper.sendToActiveTerminal(context.project, message)
            if (result.isSuccess()) {
                showInfo(context, "发送成功", successLabel(context))
            } else {
                showError(context, "发送失败", result.getErrorMessage())
            }

        } catch (ex: Exception) {
            logger.error("发送到codex时发生异常", ex)
            val project = e.project ?: return
            Messages.showErrorDialog(project, ex.message ?: "未知错误", "发送到codex失败")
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
        e.presentation.description = if (hasSelection) "发送选中的代码片段到codex" else "发送整个文件到codex"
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

    private fun successLabel(context: MessageContext): String {
        val fileInfo = context.getFileName() ?: "内容"
        val selectionInfo = if (context.hasSelection()) " (选中代码)" else ""
        return "已发送到codex: $fileInfo$selectionInfo"
    }

    private fun showInfo(context: MessageContext, title: String, message: String) {
        Messages.showInfoMessage(context.project, message, title)
    }

    private fun showError(context: MessageContext, title: String, message: String) {
        Messages.showErrorDialog(context.project, message, title)
    }
}

