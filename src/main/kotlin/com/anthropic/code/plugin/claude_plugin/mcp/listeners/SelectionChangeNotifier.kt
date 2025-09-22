package com.anthropic.code.plugin.claude_plugin.mcp.listeners

import com.anthropic.code.plugin.claude_plugin.startup.ClaudeCodeServer
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.event.SelectionEvent
import com.intellij.openapi.editor.event.SelectionListener
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.google.gson.Gson
import com.google.gson.JsonObject
import kotlinx.coroutines.*

/**
 * 编辑器选择变更通知器
 * 当用户在编辑器中改变选择时，发送通知到Claude Code CLI
 */
class SelectionChangeNotifier(private val project: Project) : SelectionListener {
    private val logger = logger<SelectionChangeNotifier>()
    private val gson = Gson()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    
    override fun selectionChanged(e: SelectionEvent) {
        try {
            val editor = e.editor
            val virtualFile = FileDocumentManager.getInstance().getFile(editor.document)
            
            if (virtualFile == null) {
                logger.debug("编辑器没有关联的虚拟文件，跳过选择通知")
                return
            }

            // 异步发送通知，避免阻塞UI
            scope.launch {
                sendSelectionChangedNotification(editor, virtualFile.path)
            }
            
        } catch (ex: Exception) {
            logger.warn("发送选择变更通知失败", ex)
        }
    }

    /**
     * 发送选择变更通知到Claude Code CLI
     */
    private fun sendSelectionChangedNotification(editor: Editor, filePath: String) {
        try {
            val selectionModel = editor.selectionModel
            val document = editor.document
            
            val hasSelection = selectionModel.hasSelection()
            val startOffset = if (hasSelection) selectionModel.selectionStart else editor.caretModel.offset
            val endOffset = if (hasSelection) selectionModel.selectionEnd else editor.caretModel.offset
            
            // 计算行号和列号
            val startLine = document.getLineNumber(startOffset)
            val endLine = document.getLineNumber(endOffset)
            val startColumn = startOffset - document.getLineStartOffset(startLine)
            val endColumn = endOffset - document.getLineStartOffset(endLine)
            
            // 构建通知消息
            val notification = JsonObject().apply {
                addProperty("jsonrpc", "2.0")
                addProperty("method", "selection_changed")
                
                val params = JsonObject().apply {
                    addProperty("filePath", filePath)
                    addProperty("hasSelection", hasSelection)
                    addProperty("timestamp", System.currentTimeMillis())
                    
                    val selection = JsonObject().apply {
                        val start = JsonObject().apply {
                            addProperty("line", startLine)
                            addProperty("character", startColumn)
                        }
                        val end = JsonObject().apply {
                            addProperty("line", endLine)
                            addProperty("character", endColumn)
                        }
                        add("start", start)
                        add("end", end)
                    }
                    add("selection", selection)
                    
                    // 如果有选中文本，包含选中的内容（限制长度）
                    if (hasSelection) {
                        val selectedText = selectionModel.selectedText
                        if (selectedText != null) {
                            val truncatedText = if (selectedText.length > 1000) {
                                selectedText.substring(0, 1000) + "..."
                            } else {
                                selectedText
                            }
                            addProperty("selectedText", truncatedText)
                        }
                    }
                }
                add("params", params)
            }

            // 发送到Claude Code Server
            val server = ClaudeCodeServer.getInstance()
            val jsonMessage = gson.toJson(notification)
            
            // 只在有有效连接时发送
            if (server.hasValidConnection()) {
                val success = server.sendMessageToClaudeCode(jsonMessage)
                if (success) {
                    logger.debug("选择变更通知已发送: $filePath")
                } else {
                    logger.debug("选择变更通知发送失败，没有有效连接")
                }
            }
            
        } catch (e: Exception) {
            logger.warn("构建选择变更通知失败", e)
        }
    }

    /**
     * 清理资源
     */
    fun dispose() {
        try {
            scope.cancel()
        } catch (e: Exception) {
            logger.warn("清理SelectionChangeNotifier资源失败", e)
        }
    }
}