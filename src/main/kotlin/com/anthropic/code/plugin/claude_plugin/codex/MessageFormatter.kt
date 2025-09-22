package com.anthropic.code.plugin.claude_plugin.codex

import com.anthropic.code.plugin.claude_plugin.MessageContext
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.application.ReadAction
import com.google.gson.JsonObject
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * 增强的消息格式化器
 * 支持终端模式和IDE模式的消息格式化
 */
object MessageFormatter {
    private val logger = Logger.getInstance(MessageFormatter::class.java)
    
    /**
     * 为终端模式格式化消息
     * 生成符合Claude Code CLI标准的@路径格式
     */
    fun formatForTerminal(context: MessageContext): String {
        logger.info("为终端模式格式化消息: ${context.getDescription()}")
        
        val file = context.file
            ?: throw IllegalArgumentException("终端模式需要文件信息")
        
        // 获取项目相对路径
        val relativePath = getRelativePath(context.project, file)
        
        return when {
            context.hasSelection() -> {
                // 有选中内容：根据设置决定是否附加代码正文
                val lineRange = getSelectedLineRange(context.editor, context.selectedText!!)
                val pathWithRange = if (lineRange.isNotEmpty()) {
                    "@$relativePath:$lineRange"
                } else {
                    "@$relativePath"
                }
                val settings = com.anthropic.code.plugin.claude_plugin.settings.ClaudePluginSettings.getInstance()
                if (settings.codexSendCodeContent) {
                    val sanitized = sanitizeSelectedText(context.selectedText!!)
                    if (sanitized.isNotEmpty()) "$pathWithRange\n\n$sanitized" else pathWithRange
                } else {
                    pathWithRange
                }
            }
            else -> {
                // 无选中内容：只发送文件路径
                "@$relativePath"
            }
        }.also { result ->
            logger.info("终端模式格式化结果: ${result.take(100)}...")
        }
    }
    
    /**
     * 为IDE模式格式化消息
     * 生成结构化的JSON消息格式
     */
    fun formatForIDE(context: MessageContext): JsonObject {
        logger.info("为IDE模式格式化消息: ${context.getDescription()}")
        
        return JsonObject().apply {
            addProperty("type", "code_analysis")
            addProperty("timestamp", formatTimestamp(context.timestamp))
            
            // 文件信息
            context.file?.let { file ->
                add("file", createFileInfo(context, file))
            }
            
            // 选中内容信息
            if (context.hasSelection()) {
                add("selection", createSelectionInfo(context))
            }
            
            // 项目上下文信息
            add("context", createContextInfo(context))
        }.also { result ->
            logger.info("IDE模式格式化完成: ${result.keySet()}")
        }
    }
    
    /**
     * 获取项目相对路径
     * 确保使用正斜杠，符合Claude Code标准
     */
    private fun getRelativePath(project: Project, file: VirtualFile): String {
        return try {
            val projectPath = project.basePath ?: return file.name
            val projectFile = File(projectPath).canonicalFile
            val fileCanonical = File(file.path).canonicalFile
            
            val relativePath = projectFile.toURI().relativize(fileCanonical.toURI()).path
            
            // 确保使用正斜杠，符合Claude Code标准
            relativePath.replace('\\', '/').also { result ->
                logger.debug("路径转换: ${file.path} -> $result")
            }
        } catch (e: Exception) {
            logger.warn("路径解析失败，使用文件名", e)
            file.name
        }
    }
    
    /**
     * 获取选中文本的行号范围
     * 返回格式："10" 或 "10-15"
     */
    private fun getSelectedLineRange(editor: Editor?, selectedText: String): String {
        if (editor == null || selectedText.isEmpty()) {
            return ""
        }
        
        return try {
            ReadAction.compute<String, Exception> {
                val selectionModel = editor.selectionModel
                val document = editor.document
                
                val startOffset = selectionModel.selectionStart
                val endOffset = selectionModel.selectionEnd
                
                val startLine = document.getLineNumber(startOffset) + 1 // 转为1-based
                val endLine = document.getLineNumber(endOffset) + 1
                
                if (startLine == endLine) {
                    startLine.toString()
                } else {
                    "$startLine-$endLine"
                }
            }
        } catch (e: Exception) {
            logger.warn("获取行号范围失败", e)
            ""
        }
    }

    /**
     * 移除选中文本末尾的换行符（保留内部换行）
     */
    private fun sanitizeSelectedText(text: String): String {
        var t = text
        while (t.endsWith("\n") || t.endsWith("\r")) {
            t = t.dropLast(1)
        }
        return t
    }
    
    /**
     * 创建文件信息JSON
     */
    private fun createFileInfo(context: MessageContext, file: VirtualFile): JsonObject {
        return JsonObject().apply {
            addProperty("path", getRelativePath(context.project, file))
            addProperty("name", file.name)
            addProperty("extension", file.extension ?: "")
            addProperty("language", getLanguageFromExtension(file.extension))
            addProperty("encoding", "utf-8")
            addProperty("size", file.length)
        }
    }
    
    /**
     * 创建选中内容信息JSON
     */
    private fun createSelectionInfo(context: MessageContext): JsonObject {
        return JsonObject().apply {
            addProperty("text", context.selectedText)
            addProperty("length", context.selectedText?.length ?: 0)
            addProperty("lines", context.getSelectionLineCount())
            
            // 添加行号信息
            context.editor?.let { editor ->
                val lineRange = getSelectedLineRange(editor, context.selectedText ?: "")
                if (lineRange.isNotEmpty()) {
                    addProperty("lineRange", lineRange)
                    
                    // 解析起始和结束行号
                    val parts = lineRange.split("-")
                    if (parts.isNotEmpty()) {
                        addProperty("startLine", parts[0].toIntOrNull() ?: 1)
                        if (parts.size > 1) {
                            addProperty("endLine", parts[1].toIntOrNull() ?: 1)
                        }
                    }
                }
            }
        }
    }
    
    /**
     * 创建项目上下文信息JSON
     */
    private fun createContextInfo(context: MessageContext): JsonObject {
        return JsonObject().apply {
            addProperty("ide", "IntelliJ IDEA")
            add("project", JsonObject().apply {
                addProperty("name", context.project.name)
                addProperty("root", context.getProjectRoot())
            })
            addProperty("timestamp", formatTimestamp(context.timestamp))
        }
    }
    
    /**
     * 格式化时间戳为ISO格式
     */
    private fun formatTimestamp(timestamp: Long): String {
        return Instant.ofEpochMilli(timestamp)
            .atOffset(ZoneOffset.UTC)
            .format(DateTimeFormatter.ISO_INSTANT)
    }
    
    /**
     * 根据文件扩展名确定编程语言
     */
    private fun getLanguageFromExtension(extension: String?): String {
        return when (extension?.lowercase()) {
            "java" -> "java"
            "kt", "kts" -> "kotlin"
            "js", "jsx" -> "javascript"
            "ts", "tsx" -> "typescript"
            "py" -> "python"
            "cpp", "cc", "cxx", "c++" -> "cpp"
            "c" -> "c"
            "cs" -> "csharp"
            "php" -> "php"
            "rb" -> "ruby"
            "go" -> "go"
            "rs" -> "rust"
            "swift" -> "swift"
            "scala" -> "scala"
            "sh", "bash", "zsh" -> "bash"
            "ps1" -> "powershell"
            "sql" -> "sql"
            "html", "htm" -> "html"
            "css", "scss", "sass", "less" -> "css"
            "xml" -> "xml"
            "json" -> "json"
            "yaml", "yml" -> "yaml"
            "toml" -> "toml"
            "md", "markdown" -> "markdown"
            "txt" -> "text"
            "dockerfile" -> "dockerfile"
            "gradle" -> "gradle"
            "maven", "pom" -> "maven"
            "properties" -> "properties"
            "conf", "config" -> "config"
            else -> extension ?: "text"
        }
    }
    
    /**
     * 验证消息内容的有效性
     */
    fun validateMessageContent(context: MessageContext): ValidationResult {
        return when {
            !context.hasValidContent() -> 
                ValidationResult.Invalid("没有可发送的内容，请选择文件或代码片段")
                
            context.file?.isDirectory == true ->
                ValidationResult.Invalid("不能发送目录，请选择具体的文件")
                
            context.selectedText?.length ?: 0 > 50000 ->
                ValidationResult.Invalid("选中的文本过长（超过50,000字符），请选择较小的代码片段")
                
            else -> ValidationResult.Valid
        }
    }
}

/**
 * 消息验证结果
 */
sealed class ValidationResult {
    object Valid : ValidationResult()
    data class Invalid(val message: String) : ValidationResult()
    
    fun isValid(): Boolean = this is Valid
    fun getErrorMessage(): String = when (this) {
        is Valid -> ""
        is Invalid -> message
    }
}
