package com.anthropic.code.plugin.claude_plugin.mcp.tools

import com.anthropic.code.plugin.claude_plugin.mcp.models.ReformatFileArgs
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.psi.PsiManager
import com.intellij.psi.codeStyle.CodeStyleManager
import io.modelcontextprotocol.kotlin.sdk.server.Server
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.coroutines.resume

object EditorTools {
    private val logger = logger<EditorTools>()

    fun addTools(project: Project, mcpServer: Server) {
        logger.info("注册Editor相关的MCP工具")
        registerReformatFile(project, mcpServer)
    }

    private fun registerReformatFile(project: Project, mcpServer: Server) {
        mcpServer.addTool(
            name = "reformat_file",
            description = "Reformats the specified file (entire file) in the IDE given an absolute file path.",
            schema = mapOf(
                "type" to "object",
                "properties" to mapOf(
                    "filePath" to mapOf("type" to "string")
                ),
                "required" to listOf("filePath")
            )
        ) { args ->
            handleReformatFile(project, args as ReformatFileArgs)
        }
    }

    suspend fun handleReformatFile(project: Project, args: ReformatFileArgs): JsonObject {
        return suspendCancellableCoroutine { continuation ->
            ApplicationManager.getApplication().invokeLater {
                try {
                    val virtualFile = LocalFileSystem.getInstance().findFileByPath(args.filePath)
                    if (virtualFile == null) {
                        continuation.resume(createErrorResponse("File not found: ${args.filePath}"))
                        return@invokeLater
                    }

                    val psiFile = PsiManager.getInstance(project).findFile(virtualFile)
                    if (psiFile == null) {
                        continuation.resume(createErrorResponse("Could not create PSI file for: ${args.filePath}"))
                        return@invokeLater
                    }

                    WriteCommandAction.runWriteCommandAction(project) {
                        try {
                            val codeStyleManager = CodeStyleManager.getInstance(project)
                            codeStyleManager.reformat(psiFile)
                            continuation.resume(createSuccessResponse("File reformatted successfully: ${args.filePath}"))
                        } catch (e: Exception) {
                            logger.error("Error during reformatting: ${args.filePath}", e)
                            continuation.resume(createErrorResponse("Error during reformatting: ${e.message}"))
                        }
                    }
                } catch (e: Exception) {
                    logger.error("Error reformatting file: ${args.filePath}", e)
                    continuation.resume(createErrorResponse("Error reformatting file: ${e.message}"))
                }
            }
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
}