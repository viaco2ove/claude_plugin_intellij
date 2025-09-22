package com.anthropic.code.plugin.claude_plugin.utils

import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 统一的错误处理工具类
 * 提供一致的错误处理、日志记录和用户通知功能
 */
object ErrorHandler {
    
    /**
     * 处理MCP工具调用错误
     */
    fun handleMCPToolError(
        logger: Logger,
        operation: String,
        error: Throwable,
        additionalContext: Map<String, Any> = emptyMap()
    ): JsonObject {
        // 1. 记录详细日志
        logError(logger, operation, error, additionalContext)
        
        // 2. 分类错误类型
        val errorInfo = categorizeError(error)
        
        // 3. 返回标准MCP错误响应
        return createMCPErrorResponse(errorInfo.code, errorInfo.message, errorInfo.details)
    }

    /**
     * 处理UI操作错误
     */
    fun handleUIError(
        project: Project,
        logger: Logger,
        operation: String,
        error: Throwable,
        showDialog: Boolean = true
    ) {
        // 1. 记录日志
        logError(logger, operation, error)
        
        // 2. 如果需要，显示用户友好的错误对话框
        if (showDialog) {
            val errorInfo = categorizeError(error)
            showUserErrorDialog(project, operation, errorInfo)
        }
    }

    /**
     * 处理连接相关错误
     */
    fun handleConnectionError(
        logger: Logger,
        operation: String,
        error: Throwable,
        connectionType: String = "Claude Code CLI"
    ): String {
        logError(logger, operation, error)
        
        return when {
            isConnectionRefused(error) -> 
                "$connectionType 连接被拒绝。请检查服务是否正在运行。"
            isTimeout(error) -> 
                "$connectionType 连接超时。请检查网络连接和服务状态。"
            isAuthenticationError(error) -> 
                "$connectionType 认证失败。请重新启动服务并重新连接。"
            else -> 
                "$connectionType 连接失败: ${error.message}"
        }
    }

    /**
     * 记录详细错误信息
     */
    private fun logError(
        logger: Logger,
        operation: String,
        error: Throwable,
        additionalContext: Map<String, Any> = emptyMap()
    ) {
        val contextInfo = if (additionalContext.isNotEmpty()) {
            additionalContext.entries.joinToString(", ") { "${it.key}=${it.value}" }
        } else {
            "无额外上下文"
        }
        
        logger.error("操作失败: $operation", error)
        logger.info("错误上下文: $contextInfo")
        
        // 记录堆栈跟踪的前几层，用于快速诊断
        val stackTrace = error.stackTrace.take(5).joinToString("\n") { "  at $it" }
        logger.debug("错误堆栈跟踪:\n$stackTrace")
    }

    /**
     * 错误分类信息
     */
    private data class ErrorInfo(
        val code: Int,
        val message: String,
        val details: String? = null,
        val userMessage: String = message
    )

    /**
     * 对错误进行分类
     */
    private fun categorizeError(error: Throwable): ErrorInfo {
        return when {
            // 连接相关错误
            isConnectionRefused(error) -> ErrorInfo(
                code = -32001,
                message = "Connection refused",
                details = error.message,
                userMessage = "无法连接到服务。请确保Claude Code CLI正在运行。"
            )
            
            isTimeout(error) -> ErrorInfo(
                code = -32002,
                message = "Request timeout",
                details = error.message,
                userMessage = "请求超时。请检查网络连接或稍后重试。"
            )
            
            isAuthenticationError(error) -> ErrorInfo(
                code = -32003,
                message = "Authentication failed",
                details = error.message,
                userMessage = "认证失败。请重新启动Claude Code CLI并重新连接。"
            )
            
            // 文件操作错误
            isFileNotFound(error) -> ErrorInfo(
                code = -32004,
                message = "File not found",
                details = error.message,
                userMessage = "找不到指定的文件。请检查文件路径是否正确。"
            )
            
            isPermissionDenied(error) -> ErrorInfo(
                code = -32005,
                message = "Permission denied",
                details = error.message,
                userMessage = "权限不足。请检查文件权限或以管理员身份运行。"
            )
            
            // 语法和解析错误
            isParseError(error) -> ErrorInfo(
                code = -32700,
                message = "Parse error",
                details = error.message,
                userMessage = "数据解析失败。请检查输入格式。"
            )
            
            // 参数错误
            isInvalidParameter(error) -> ErrorInfo(
                code = -32602,
                message = "Invalid params",
                details = error.message,
                userMessage = "参数无效。请检查输入参数是否正确。"
            )
            
            // 通用内部错误
            else -> ErrorInfo(
                code = -32603,
                message = "Internal error",
                details = error.message,
                userMessage = "内部错误：${error.message ?: "未知错误"}"
            )
        }
    }

    /**
     * 创建标准MCP错误响应
     */
    private fun createMCPErrorResponse(code: Int, message: String, details: String? = null): JsonObject {
        val errorObject = mutableMapOf<String, JsonPrimitive>(
            "code" to JsonPrimitive(code),
            "message" to JsonPrimitive(message)
        )
        
        if (details != null) {
            errorObject["data"] = JsonPrimitive(details)
        }
        
        return JsonObject(mapOf(
            "jsonrpc" to JsonPrimitive("2.0"),
            "error" to JsonObject(errorObject)
        ))
    }

    /**
     * 显示用户友好的错误对话框
     */
    private fun showUserErrorDialog(project: Project, operation: String, errorInfo: ErrorInfo) {
        val title = "操作失败: $operation"
        val message = "${errorInfo.userMessage}\n\n" +
                "错误代码: ${errorInfo.code}\n" +
                if (errorInfo.details != null) "详细信息: ${errorInfo.details}" else ""
        
        when (errorInfo.code) {
            in -32003..-32001 -> {
                // 连接相关错误，显示为警告
                Messages.showWarningDialog(project, message, title)
            }
            in -32005..-32004 -> {
                // 文件相关错误，显示为错误
                Messages.showErrorDialog(project, message, title)
            }
            else -> {
                // 其他错误，显示为信息
                Messages.showInfoMessage(project, message, title)
            }
        }
    }

    // 错误类型检测方法
    private fun isConnectionRefused(error: Throwable): Boolean {
        val message = error.message?.lowercase() ?: ""
        return message.contains("connection refused") || 
               message.contains("connect") ||
               error is java.net.ConnectException
    }

    private fun isTimeout(error: Throwable): Boolean {
        val message = error.message?.lowercase() ?: ""
        return message.contains("timeout") || 
               message.contains("timed out") ||
               error is java.net.SocketTimeoutException
    }

    private fun isAuthenticationError(error: Throwable): Boolean {
        val message = error.message?.lowercase() ?: ""
        return message.contains("auth") || 
               message.contains("unauthorized") ||
               message.contains("forbidden")
    }

    private fun isFileNotFound(error: Throwable): Boolean {
        val message = error.message?.lowercase() ?: ""
        return message.contains("file not found") || 
               message.contains("no such file") ||
               error is java.io.FileNotFoundException
    }

    private fun isPermissionDenied(error: Throwable): Boolean {
        val message = error.message?.lowercase() ?: ""
        return message.contains("permission denied") || 
               message.contains("access denied") ||
               error is java.nio.file.AccessDeniedException
    }

    private fun isParseError(error: Throwable): Boolean {
        val message = error.message?.lowercase() ?: ""
        return message.contains("parse") || 
               message.contains("json") ||
               message.contains("format") ||
               error is kotlinx.serialization.SerializationException
    }

    private fun isInvalidParameter(error: Throwable): Boolean {
        val message = error.message?.lowercase() ?: ""
        return message.contains("invalid") || 
               message.contains("illegal") ||
               error is IllegalArgumentException
    }

    /**
     * 创建成功响应的工具方法
     */
    fun createSuccessResponse(result: Any): JsonObject {
        return JsonObject(mapOf(
            "jsonrpc" to JsonPrimitive("2.0"),
            "result" to when (result) {
                is String -> JsonPrimitive(result)
                is Number -> JsonPrimitive(result)
                is Boolean -> JsonPrimitive(result)
                else -> JsonPrimitive(result.toString())
            }
        ))
    }

    /**
     * 安全执行操作的包装方法
     */
    fun <T> safeExecute(
        logger: Logger,
        operation: String,
        additionalContext: Map<String, Any> = emptyMap(),
        action: () -> T
    ): Result<T> {
        return try {
            Result.success(action())
        } catch (e: Exception) {
            logError(logger, operation, e, additionalContext)
            Result.failure(e)
        }
    }
}