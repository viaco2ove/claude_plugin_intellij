package com.anthropic.code.plugin.claude_plugin.mcp.tools

import com.anthropic.code.plugin.claude_plugin.mcp.models.*
import com.anthropic.code.plugin.claude_plugin.utils.ErrorHandler
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.editor.ScrollType
import com.intellij.openapi.editor.Editor
import io.modelcontextprotocol.kotlin.sdk.server.Server
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlin.coroutines.resume
import java.io.File
import kotlin.collections.listOf

object FileTools {
    private val logger = logger<FileTools>()

    fun addTools(project: Project, mcpServer: Server) {
        logger.info("注册File相关的MCP工具")
        
        // 1. openFile - 打开指定文件
        registerOpenFile(project, mcpServer)
        
        // 2. close_tab - 关闭标签页
        registerCloseTab(project, mcpServer)
        
        // 3. open_files - 批量打开文件
        registerOpenFiles(project, mcpServer)
        
        // 4. get_all_opened_file_paths - 获取所有已打开文件路径
        registerGetOpenedFiles(project, mcpServer)
    }

    private fun registerOpenFile(project: Project, mcpServer: Server) {
        mcpServer.addTool(
            name = "openFile",
            description = "Opens the specified file in the IDE",
            schema = mapOf(
                "type" to "object",
                "properties" to mapOf(
                    "filePath" to mapOf("type" to "string"),
                    "preview" to mapOf("type" to "boolean"),
                    "startText" to mapOf("type" to "string"),
                    "endText" to mapOf("type" to "string"),
                    "selectToEndOfLine" to mapOf("type" to "boolean"),
                    "makeFrontmost" to mapOf("type" to "boolean")
                ),
                "required" to listOf("filePath")
            )
        ) { args ->
            handleOpenFile(project, args as OpenFileArgs)
        }
    }

    private fun registerCloseTab(project: Project, mcpServer: Server) {
        mcpServer.addTool(
            name = "close_tab",
            description = "Closes a tab in the IDE, given either the tab_name used in openDiff or the absolute file path.",
            schema = mapOf(
                "type" to "object",
                "properties" to mapOf(
                    "filePath" to mapOf("type" to "string"),
                    "tab_name" to mapOf("type" to "string")
                ),
                "required" to listOf<String>()
            )
        ) { args ->
            handleCloseTab(project, args as CloseTabToolArgs)
        }
    }

    private fun registerOpenFiles(project: Project, mcpServer: Server) {
        mcpServer.addTool(
            name = "open_files",
            description = "Opens the specified files in the IDE using their absolute file paths.",
            schema = mapOf(
                "type" to "object",
                "properties" to mapOf(
                    "filePaths" to mapOf(
                        "type" to "array",
                        "items" to mapOf("type" to "string")
                    )
                ),
                "required" to listOf("filePaths")
            )
        ) { args ->
            handleOpenFiles(project, args as OpenFilesInEditorArgs)
        }
    }

    private fun registerGetOpenedFiles(project: Project, mcpServer: Server) {
        mcpServer.addTool(
            name = "get_all_opened_file_paths",
            description = "Gets all currently opened file paths in the IDE.",
            schema = mapOf("type" to "object")
        ) { _ ->
            handleGetOpenedFiles(project)
        }
    }

    private fun registerGetOpenedFiles(project: Project, mcpServer: Any) {
        logger.info("注册工具: get_all_opened_file_paths - Gets a list of the absolute file paths that are currently open (usually as tabs) in the IDE.")
    }

    suspend fun handleOpenFile(project: Project, args: OpenFileArgs): JsonObject {
        return suspendCancellableCoroutine { continuation ->
            ApplicationManager.getApplication().invokeLater {
                val result = ErrorHandler.safeExecute(
                    logger, 
                    "openFile",
                    mapOf("filePath" to args.filePath, "preview" to args.preview)
                ) {
                    val (absPath, lineStart, lineEnd) = resolveFilePathSpec(project, args.filePath)
                    val virtualFile = LocalFileSystem.getInstance().findFileByPath(absPath)
                        ?: throw java.io.FileNotFoundException("File not found: ${args.filePath}")

                    val fileEditorManager = FileEditorManager.getInstance(project)
                    val editors = fileEditorManager.openFile(virtualFile, !args.preview)

                    // 处理行号定位或文本定位
                    if (lineStart != null) {
                        val textEditor = fileEditorManager.getSelectedTextEditor()
                        textEditor?.let { ed ->
                            selectLineRange(ed, lineStart, lineEnd ?: lineStart)
                        }
                    } else if (args.startText != null || args.endText != null) {
                        val selectedTextEditors = fileEditorManager.getSelectedTextEditor()
                        
                        selectedTextEditors?.let { textEditor ->
                            val document = textEditor.document
                            val text = document.text
                            
                            var startOffset = 0
                            var endOffset = text.length

                            args.startText?.let { startText ->
                                val index = text.indexOf(startText)
                                if (index != -1) {
                                    startOffset = index
                                }
                            }

                            args.endText?.let { endText ->
                                val index = text.indexOf(endText, startOffset)
                                if (index != -1) {
                                    endOffset = if (args.selectToEndOfLine) {
                                        val lineEnd = text.indexOf('\n', index)
                                        if (lineEnd != -1) lineEnd else text.length
                                    } else {
                                        index + endText.length
                                    }
                                }
                            }

                            if (startOffset < endOffset) {
                                textEditor.selectionModel.setSelection(startOffset, endOffset)
                                textEditor.caretModel.moveToOffset(startOffset)
                                textEditor.scrollingModel.scrollToCaret(ScrollType.CENTER)
                            }
                        }
                    }

                    if (args.makeFrontmost) {
                        // 将窗口置于前台
                        ApplicationManager.getApplication().invokeLater {
                            val frame = project.let { 
                                com.intellij.openapi.wm.WindowManager.getInstance().getFrame(it)
                            }
                            frame?.toFront()
                        }
                    }

                    "File opened successfully: ${absPath}"
                }

                continuation.resume(
                    result.fold(
                        onSuccess = { ErrorHandler.createSuccessResponse(it) },
                        onFailure = { ErrorHandler.handleMCPToolError(logger, "openFile", it) }
                    )
                )
            }
        }
    }

    suspend fun handleCloseTab(project: Project, args: CloseTabToolArgs): JsonObject {
        return suspendCancellableCoroutine { continuation ->
            ApplicationManager.getApplication().invokeLater {
                try {
                    when {
                        args.filePath != null -> {
                            // 关闭普通文件标签页
                            val (absPath, _, _) = resolveFilePathSpec(project, args.filePath)
                            val virtualFile = LocalFileSystem.getInstance().findFileByPath(absPath)
                            if (virtualFile != null) {
                                val fileEditorManager = FileEditorManager.getInstance(project)
                                fileEditorManager.closeFile(virtualFile)
                                continuation.resume(createSuccessResponse("Tab closed successfully: ${absPath}"))
                            } else {
                                continuation.resume(createErrorResponse("File not found: ${args.filePath}"))
                            }
                        }
                        args.tab_name != null -> {
                            // 关闭diff标签页
                            kotlinx.coroutines.GlobalScope.launch {
                                val result = DiffTools.handleCloseTabByName(project, args.tab_name)
                                continuation.resume(result)
                            }
                        }
                        else -> {
                            continuation.resume(createErrorResponse("Either filePath or tab_name must be provided"))
                        }
                    }
                } catch (e: Exception) {
                    logger.error("Error closing tab: ${args.filePath ?: args.tab_name}", e)
                    continuation.resume(createErrorResponse("Error closing tab: ${e.message}"))
                }
            }
        }
    }

    suspend fun handleOpenFiles(project: Project, args: OpenFilesInEditorArgs): JsonObject {
        return suspendCancellableCoroutine { continuation ->
            ApplicationManager.getApplication().invokeLater {
                try {
                    val successfullyOpened = mutableListOf<String>()
                    val fileEditorManager = FileEditorManager.getInstance(project)

                    args.filePaths.forEach { filePath ->
                        val (absPath, _, _) = resolveFilePathSpec(project, filePath)
                        val virtualFile = LocalFileSystem.getInstance().findFileByPath(absPath)
                        if (virtualFile != null) {
                            fileEditorManager.openFile(virtualFile, true)
                            successfullyOpened.add(absPath)
                        }
                    }

                    val result = buildJsonArray {
                        successfullyOpened.forEach { add(JsonPrimitive(it)) }
                    }

                    continuation.resume(JsonObject(mapOf(
                        "jsonrpc" to JsonPrimitive("2.0"),
                        "result" to result
                    )))
                } catch (e: Exception) {
                    logger.error("Error opening files", e)
                    continuation.resume(createErrorResponse("Error opening files: ${e.message}"))
                }
            }
        }
    }

    suspend fun handleGetOpenedFiles(project: Project): JsonObject {
        return suspendCancellableCoroutine { continuation ->
            ApplicationManager.getApplication().invokeLater {
                try {
                    val fileEditorManager = FileEditorManager.getInstance(project)
                    val openFiles = fileEditorManager.openFiles
                    val filePaths = openFiles.mapNotNull { it.path }
                    val result = filePaths.joinToString("\n")

                    continuation.resume(JsonObject(mapOf(
                        "jsonrpc" to JsonPrimitive("2.0"),
                        "result" to JsonPrimitive(result)
                    )))
                } catch (e: Exception) {
                    logger.error("Error getting opened files", e)
                    continuation.resume(createErrorResponse("Error getting opened files: ${e.message}"))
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

    /**
     * 解析来自 CLI 的文件规范（支持前缀 '@' 和 '#Lstart[-end]' 行号范围），
     * 并将相对路径解析为相对于项目根目录的绝对路径。
     */
    private fun resolveFilePathSpec(project: Project, raw: String): Triple<String, Int?, Int?> {
        var pathSpec = raw.trim()
        if (pathSpec.startsWith("@")) pathSpec = pathSpec.removePrefix("@")

        var startLine: Int? = null
        var endLine: Int? = null

        val marker = "#L"
        val hashIndex = pathSpec.indexOf(marker, ignoreCase = true)
        if (hashIndex >= 0) {
            val base = pathSpec.substring(0, hashIndex)
            val linePart = pathSpec.substring(hashIndex + marker.length)
            val parts = linePart.trim().split("-", limit = 2)
            startLine = parts.getOrNull(0)?.trim()?.toIntOrNull()
            endLine = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: startLine
            pathSpec = base
        }

        val normalized = pathSpec.replace('\\', File.separatorChar).replace('/', File.separatorChar)
        val fileObj = File(normalized)
        val absFile = if (fileObj.isAbsolute) fileObj else {
            val base = project.basePath?.let { File(it) }
            if (base != null) File(base, normalized) else fileObj
        }
        val absPath = try { absFile.canonicalPath } catch (_: Exception) { absFile.absolutePath }

        return Triple(absPath, startLine, endLine)
    }

    /**
     * 在编辑器中选中指定的行范围（1-based），并滚动到可视区域。
     */
    private fun selectLineRange(editor: Editor, startLine1: Int, endLine1: Int) {
        val document = editor.document
        val maxLine = document.lineCount
        val start = startLine1.coerceIn(1, maxLine)
        val end = endLine1.coerceIn(start, maxLine)

        val startOffset = document.getLineStartOffset(start - 1)
        val endOffset = document.getLineEndOffset(end - 1)

        editor.selectionModel.setSelection(startOffset, endOffset)
        editor.caretModel.moveToOffset(startOffset)
        editor.scrollingModel.scrollToCaret(ScrollType.CENTER)
    }

}
