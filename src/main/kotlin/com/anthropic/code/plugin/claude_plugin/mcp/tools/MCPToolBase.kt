package com.anthropic.code.plugin.claude_plugin.mcp.tools

import com.anthropic.code.plugin.claude_plugin.utils.ErrorHandler
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import io.modelcontextprotocol.kotlin.sdk.server.Server
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.JsonObject
import kotlin.coroutines.resume

/**
 * MCP工具的基础类
 * 提供统一的错误处理、响应格式和常用功能
 */
abstract class MCPToolBase {
    protected abstract val logger: Logger

    /**
     * 安全执行MCP工具操作
     */
    protected suspend fun <T> safeExecuteToolOperation(
        project: Project,
        operation: String,
        args: Any,
        block: () -> T
    ): JsonObject {
        return suspendCancellableCoroutine { continuation ->
            ApplicationManager.getApplication().invokeLater {
                val result = ErrorHandler.safeExecute(
                    logger,
                    operation,
                    mapOf("project" to project.name, "args" to args.toString())
                ) {
                    block()
                }

                continuation.resume(
                    result.fold(
                        onSuccess = { ErrorHandler.createSuccessResponse(it.toString()) },
                        onFailure = { ErrorHandler.handleMCPToolError(logger, operation, it) }
                    )
                )
            }
        }
    }

    /**
     * 注册MCP工具的通用方法
     */
    protected fun registerTool(
        server: Server,
        name: String,
        description: String,
        schema: Map<String, Any>,
        handler: suspend (Any) -> JsonObject
    ) {
        try {
            server.addTool(name, description, schema) { args ->
                handler(args)
            }
            logger.info("成功注册MCP工具: $name")
        } catch (e: Exception) {
            logger.error("注册MCP工具失败: $name", e)
            throw e
        }
    }

    /**
     * 验证必需的参数
     */
    protected fun validateRequiredArgs(args: Map<String, Any?>, vararg requiredKeys: String) {
        for (key in requiredKeys) {
            if (args[key] == null) {
                throw IllegalArgumentException("Missing required parameter: $key")
            }
        }
    }

    /**
     * 检查项目状态
     */
    protected fun validateProject(project: Project) {
        if (project.isDisposed) {
            throw IllegalStateException("Project is disposed")
        }
    }

    /**
     * 获取工具执行的统计信息
     */
    protected fun logToolExecution(toolName: String, startTime: Long, success: Boolean) {
        val duration = System.currentTimeMillis() - startTime
        val status = if (success) "SUCCESS" else "FAILED"
        logger.info("工具执行完成: $toolName - $status (${duration}ms)")
    }

    /**
     * 创建标准的工具schema
     */
    protected fun createToolSchema(
        type: String = "object",
        properties: Map<String, Map<String, Any>>,
        required: List<String> = emptyList()
    ): Map<String, Any> {
        return mapOf(
            "type" to type,
            "properties" to properties,
            "required" to required
        )
    }

    /**
     * 创建属性定义
     */
    protected fun createProperty(
        type: String,
        description: String? = null,
        default: Any? = null
    ): Map<String, Any> {
        val property = mutableMapOf<String, Any>("type" to type)
        description?.let { property["description"] = it }
        default?.let { property["default"] = it }
        return property
    }

    /**
     * 创建数组属性定义
     */
    protected fun createArrayProperty(
        itemType: String,
        description: String? = null
    ): Map<String, Any> {
        val property = mutableMapOf<String, Any>(
            "type" to "array",
            "items" to mapOf("type" to itemType)
        )
        description?.let { property["description"] = it }
        return property
    }
}