package com.anthropic.code.plugin.claude_plugin

import com.intellij.openapi.editor.Editor
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile

/**
 * 消息上下文数据类
 * 统一管理发送到Claude Code的消息相关信息
 */
data class MessageContext(
    val project: Project,
    val file: VirtualFile? = null,
    val selectedText: String? = null,
    val editor: Editor? = null,
    val timestamp: Long = System.currentTimeMillis()
) {
    
    /**
     * 检查是否有有效的发送内容
     */
    fun hasValidContent(): Boolean {
        return file != null || !selectedText.isNullOrEmpty()
    }
    
    /**
     * 获取文件扩展名
     */
    fun getFileExtension(): String? {
        return file?.extension
    }
    
    /**
     * 获取文件名
     */
    fun getFileName(): String? {
        return file?.name
    }
    
    /**
     * 检查是否有选中的文本
     */
    fun hasSelection(): Boolean {
        return !selectedText.isNullOrEmpty()
    }
    
    /**
     * 获取选中文本的行数
     */
    fun getSelectionLineCount(): Int {
        return selectedText?.lines()?.size ?: 0
    }
    
    /**
     * 获取项目根路径
     */
    fun getProjectRoot(): String {
        return project.basePath ?: ""
    }
    
    /**
     * 获取文件内容
     */
    fun getFileContent(): String? {
        return try {
            file?.let { virtualFile ->
                // 使用VirtualFile的方式读取内容
                com.intellij.openapi.fileEditor.FileDocumentManager.getInstance()
                    .getDocument(virtualFile)?.text
            }
        } catch (e: Exception) {
            null
        }
    }
    
    /**
     * 生成上下文描述信息（用于日志）
     */
    fun getDescription(): String {
        return buildString {
            append("MessageContext(")
            append("project=${project.name}")
            file?.let { append(", file=${it.name}") }
            selectedText?.let { append(", selection=${it.length}chars") }
            append(")")
        }
    }
}