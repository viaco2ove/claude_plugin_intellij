package com.anthropic.code.plugin.claude_plugin.mcp.tools

import com.anthropic.code.plugin.claude_plugin.mcp.models.GetDiagnosticsArgs
import com.anthropic.code.plugin.claude_plugin.service.MCPService
import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer
import com.intellij.codeInsight.daemon.impl.DaemonCodeAnalyzerImpl
import com.intellij.codeInsight.daemon.impl.HighlightInfo
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.editor.Document
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import io.modelcontextprotocol.kotlin.sdk.server.Server
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.*
import kotlin.coroutines.resume

object DiagnosticTools {
    private val logger = logger<DiagnosticTools>()

    fun addTools(project: Project, mcpServer: Server, mcpService: MCPService) {
        logger.info("注册Diagnostic相关的MCP工具")
        registerGetDiagnostics(project, mcpServer, mcpService)
    }

    private fun registerGetDiagnostics(project: Project, mcpServer: Server, mcpService: MCPService) {
        mcpServer.addTool(
            name = "getDiagnostics",
            description = "Gets diagnostic info.",
            schema = mapOf(
                "type" to "object",
                "properties" to mapOf(
                    "uri" to mapOf("type" to "string")
                )
            )
        ) { args ->
            handleGetDiagnostics(project, args as GetDiagnosticsArgs)
        }
    }

    suspend fun handleGetDiagnostics(project: Project, args: GetDiagnosticsArgs): JsonObject {
        return suspendCancellableCoroutine { continuation ->
            ApplicationManager.getApplication().invokeLater {
                try {
                    val diagnostics = mutableListOf<JsonObject>()
                    logger.info("开始获取诊断信息，URI: ${args.uri}")

                    if (args.uri != null) {
                        // 获取特定文件的诊断信息
                        val filePath = if (args.uri.startsWith("file://")) {
                            args.uri.substring(7)
                        } else {
                            args.uri
                        }
                        
                        val virtualFile = LocalFileSystem.getInstance().findFileByPath(filePath)
                        if (virtualFile != null) {
                            logger.info("获取文件诊断信息: ${virtualFile.path}")
                            val fileDiagnostics = getFileDiagnostics(project, virtualFile)
                            diagnostics.addAll(fileDiagnostics)
                        } else {
                            logger.warn("找不到文件: $filePath")
                        }
                    } else {
                        // 获取所有打开文件的诊断信息
                        logger.info("获取所有打开文件的诊断信息")
                        val openFiles = FileEditorManager.getInstance(project).openFiles
                        
                        for (virtualFile in openFiles) {
                            try {
                                val fileDiagnostics = getFileDiagnostics(project, virtualFile)
                                diagnostics.addAll(fileDiagnostics)
                            } catch (e: Exception) {
                                logger.warn("获取文件诊断信息失败: ${virtualFile.path}", e)
                            }
                        }
                    }

                    logger.info("诊断信息收集完成，共 ${diagnostics.size} 条")
                    val result = buildJsonArray {
                        diagnostics.forEach { add(it) }
                    }

                    continuation.resume(JsonObject(mapOf(
                        "jsonrpc" to JsonPrimitive("2.0"),
                        "result" to result
                    )))
                } catch (e: Exception) {
                    logger.error("Error getting diagnostics", e)
                    continuation.resume(createErrorResponse("Error getting diagnostics: ${e.message}"))
                }
            }
        }
    }

    /**
     * 获取特定文件的真实诊断信息
     */
    private fun getFileDiagnostics(project: Project, virtualFile: VirtualFile): List<JsonObject> {
        val diagnostics = mutableListOf<JsonObject>()
        
        try {
            // 1. 获取PSI文件
            val psiFile = PsiManager.getInstance(project).findFile(virtualFile)
            if (psiFile == null) {
                logger.warn("无法获取PSI文件: ${virtualFile.path}")
                return diagnostics
            }

            // 2. 获取文档
            val document = PsiDocumentManager.getInstance(project).getDocument(psiFile)
            if (document == null) {
                logger.warn("无法获取文档: ${virtualFile.path}")
                return diagnostics
            }

            // 3. 确保代码分析已完成
            val analyzer = DaemonCodeAnalyzer.getInstance(project)
            if (analyzer is DaemonCodeAnalyzerImpl) {
                // 强制重新分析文件以获取最新的诊断信息
                analyzer.restart(psiFile)
                
                // 等待分析完成（简单等待，实际应该用更好的方式）
                Thread.sleep(100)
                
                // 4. 获取高亮信息
                val highlightInfos = analyzer.getFileLevelHighlights(project, psiFile)
                
                logger.info("文件 ${virtualFile.name} 有 ${highlightInfos.size} 个高亮信息")
                
                for (highlightInfo in highlightInfos) {
                    try {
                        val diagnostic = convertHighlightInfoToDiagnostic(highlightInfo, document, virtualFile)
                        if (diagnostic != null) {
                            diagnostics.add(diagnostic)
                        }
                    } catch (e: Exception) {
                        logger.warn("转换高亮信息失败", e)
                    }
                }
            }

            // 5. 检查语法错误和编译错误
            addCompilationDiagnostics(project, psiFile, document, diagnostics)
            
        } catch (e: Exception) {
            logger.error("获取文件诊断信息失败: ${virtualFile.path}", e)
        }

        return diagnostics
    }

    /**
     * 将IntelliJ的HighlightInfo转换为MCP诊断格式
     */
    private fun convertHighlightInfoToDiagnostic(
        highlightInfo: HighlightInfo,
        document: Document,
        virtualFile: VirtualFile
    ): JsonObject? {
        try {
            val startOffset = highlightInfo.startOffset
            val endOffset = highlightInfo.endOffset
            
            // 确保偏移量有效
            if (startOffset < 0 || endOffset < 0 || startOffset > document.textLength || endOffset > document.textLength) {
                return null
            }

            val startLine = document.getLineNumber(startOffset)
            val endLine = document.getLineNumber(endOffset)
            val startColumn = startOffset - document.getLineStartOffset(startLine)
            val endColumn = endOffset - document.getLineStartOffset(endLine)

            val severity = when (highlightInfo.severity) {
                HighlightSeverity.ERROR -> 1 // Error
                HighlightSeverity.WARNING -> 2 // Warning  
                HighlightSeverity.WEAK_WARNING -> 2 // Warning
                HighlightSeverity.INFO, HighlightSeverity.INFORMATION -> 3 // Information
                else -> 4 // Hint
            }

            val message = highlightInfo.description ?: "Code issue detected"
            
            return JsonObject(mapOf(
                "uri" to JsonPrimitive("file://${virtualFile.path}"),
                "range" to JsonObject(mapOf(
                    "start" to JsonObject(mapOf(
                        "line" to JsonPrimitive(startLine),
                        "character" to JsonPrimitive(startColumn)
                    )),
                    "end" to JsonObject(mapOf(
                        "line" to JsonPrimitive(endLine),
                        "character" to JsonPrimitive(endColumn)
                    ))
                )),
                "severity" to JsonPrimitive(severity),
                "message" to JsonPrimitive(message),
                "source" to JsonPrimitive("IntelliJ IDEA")
            ))
        } catch (e: Exception) {
            logger.warn("转换HighlightInfo失败", e)
            return null
        }
    }

    /**
     * 添加编译和语法诊断信息
     */
    private fun addCompilationDiagnostics(
        project: Project,
        psiFile: PsiFile,
        document: Document,
        diagnostics: MutableList<JsonObject>
    ) {
        try {
            // 检查文件是否有未保存的更改
            val fileDocumentManager = FileDocumentManager.getInstance()
            val virtualFile = psiFile.virtualFile
            
            if (virtualFile != null && fileDocumentManager.isDocumentUnsaved(document)) {
                diagnostics.add(JsonObject(mapOf(
                    "uri" to JsonPrimitive("file://${virtualFile.path}"),
                    "range" to JsonObject(mapOf(
                        "start" to JsonObject(mapOf(
                            "line" to JsonPrimitive(0),
                            "character" to JsonPrimitive(0)
                        )),
                        "end" to JsonObject(mapOf(
                            "line" to JsonPrimitive(0),
                            "character" to JsonPrimitive(0)
                        ))
                    )),
                    "severity" to JsonPrimitive(3), // Information
                    "message" to JsonPrimitive("File has unsaved changes"),
                    "source" to JsonPrimitive("IntelliJ IDEA")
                )))
            }

            // 可以在这里添加更多编译相关的诊断信息
            // 例如：检查import语句、检查语法结构等
            
        } catch (e: Exception) {
            logger.warn("添加编译诊断信息失败", e)
        }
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