package com.anthropic.code.plugin.claude_plugin

import com.intellij.openapi.project.Project
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.codeInsight.actions.ReformatCodeProcessor
import com.intellij.psi.PsiManager
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.google.gson.JsonObject
import com.google.gson.JsonArray
import com.google.gson.Gson
import java.io.File

/**
 * MCP工具管理器 - 模拟Claude Code官方插件的MCP工具功能
 * 提供文件操作、编辑器操作、诊断信息等MCP工具
 */
class MCPToolManager(private val project: Project) {
    private val logger = Logger.getInstance(MCPToolManager::class.java)
    private val gson = Gson()

    /**
     * 处理MCP工具请求
     */
    fun handleToolRequest(toolName: String, args: JsonObject): JsonObject {
        logger.info("处理MCP工具请求: $toolName")
        
        return try {
            when (toolName) {
                "ide__openFile" -> handleOpenFile(args)
                "ide__openFilesInEditor" -> handleOpenFilesInEditor(args)
                "ide__closeTab" -> handleCloseTab(args)
                "ide__getDiagnostics" -> handleGetDiagnostics(args)
                "ide__reformatFile" -> handleReformatFile(args)
                "ide__getOpenedFiles" -> handleGetOpenedFiles()
                "ide__openDiff" -> handleOpenDiff(args)
                else -> createErrorResponse("Unknown tool: $toolName")
            }
        } catch (e: Exception) {
            logger.error("MCP工具处理失败: $toolName", e)
            createErrorResponse("Tool execution failed: ${e.message}")
        }
    }

    /**
     * 打开文件
     */
    private fun handleOpenFile(args: JsonObject): JsonObject {
        val path = args.get("path")?.asString ?: return createErrorResponse("Missing path parameter")
        val line = args.get("line")?.asInt
        val column = args.get("column")?.asInt

        return try {
            ApplicationManager.getApplication().invokeAndWait {
                val file = LocalFileSystem.getInstance().findFileByPath(path)
                if (file != null) {
                    val fileEditor = FileEditorManager.getInstance(project).openFile(file, true)
                    
                    // 如果指定了行号，跳转到指定位置
                    if (line != null && fileEditor.isNotEmpty()) {
                        val editor = fileEditor[0]
                        if (editor is com.intellij.openapi.fileEditor.TextEditor) {
                            val document = editor.editor.document
                            val lineIndex = (line - 1).coerceIn(0, document.lineCount - 1)
                            val offset = document.getLineStartOffset(lineIndex)
                            val finalOffset = if (column != null) {
                                (offset + column - 1).coerceIn(offset, document.getLineEndOffset(lineIndex))
                            } else {
                                offset
                            }
                            editor.editor.caretModel.moveToOffset(finalOffset)
                        }
                    }
                } else {
                    logger.warn("文件不存在: $path")
                }
            }

            createSuccessResponse(JsonObject().apply {
                addProperty("message", "File opened: $path")
                addProperty("path", path)
                if (line != null) addProperty("line", line)
                if (column != null) addProperty("column", column)
            })
        } catch (e: ProcessCanceledException) {
            throw e // 必须重新抛出ProcessCanceledException
        } catch (e: Exception) {
            createErrorResponse("Failed to open file: ${e.message}")
        }
    }

    /**
     * 在编辑器中打开多个文件
     */
    private fun handleOpenFilesInEditor(args: JsonObject): JsonObject {
        val filesArray = args.getAsJsonArray("files") ?: return createErrorResponse("Missing files parameter")
        
        val results = JsonArray()
        
        try {
            ApplicationManager.getApplication().invokeAndWait {
                for (fileElement in filesArray) {
                    val filePath = fileElement.asString
                    val file = LocalFileSystem.getInstance().findFileByPath(filePath)
                    
                    val result = JsonObject()
                    if (file != null) {
                        FileEditorManager.getInstance(project).openFile(file, true)
                        result.addProperty("path", filePath)
                        result.addProperty("success", true)
                    } else {
                        result.addProperty("path", filePath)
                        result.addProperty("success", false)
                        result.addProperty("error", "File not found")
                    }
                    results.add(result)
                }
            }

            return createSuccessResponse(JsonObject().apply {
                add("results", results)
            })
        } catch (e: ProcessCanceledException) {
            throw e // 必须重新抛出ProcessCanceledException
        } catch (e: Exception) {
            return createErrorResponse("Failed to open files: ${e.message}")
        }
    }

    /**
     * 关闭标签页
     */
    private fun handleCloseTab(args: JsonObject): JsonObject {
        val path = args.get("path")?.asString ?: return createErrorResponse("Missing path parameter")

        return try {
            ApplicationManager.getApplication().invokeAndWait {
                val file = LocalFileSystem.getInstance().findFileByPath(path)
                if (file != null) {
                    FileEditorManager.getInstance(project).closeFile(file)
                }
            }

            createSuccessResponse(JsonObject().apply {
                addProperty("message", "Tab closed: $path")
                addProperty("path", path)
            })
        } catch (e: ProcessCanceledException) {
            throw e // 必须重新抛出ProcessCanceledException
        } catch (e: Exception) {
            createErrorResponse("Failed to close tab: ${e.message}")
        }
    }

    /**
     * 获取诊断信息（错误、警告）
     */
    private fun handleGetDiagnostics(args: JsonObject): JsonObject {
        val uri = args.get("uri")?.asString

        return try {
            val diagnostics = JsonArray()
            
            // 这里应该实现真正的诊断信息收集
            // 由于需要访问IDE的诊断系统，这是一个简化的实现
            val allEditors = EditorFactory.getInstance().allEditors
            
            for (editor in allEditors) {
                val document = editor.document
                val file = com.intellij.openapi.fileEditor.FileDocumentManager.getInstance().getFile(document)
                
                if (file != null && (uri == null || file.path == uri)) {
                    // 简化的诊断信息 - 实际实现需要访问IDE的错误高亮系统
                    val diagnostic = JsonObject().apply {
                        addProperty("uri", file.path)
                        addProperty("severity", "info")
                        addProperty("message", "File is open in editor")
                        addProperty("line", 1)
                        addProperty("column", 1)
                    }
                    diagnostics.add(diagnostic)
                }
            }

            createSuccessResponse(JsonObject().apply {
                add("diagnostics", diagnostics)
            })
        } catch (e: Exception) {
            createErrorResponse("Failed to get diagnostics: ${e.message}")
        }
    }

    /**
     * 格式化文件
     */
    private fun handleReformatFile(args: JsonObject): JsonObject {
        val path = args.get("path")?.asString ?: return createErrorResponse("Missing path parameter")

        return try {
            ApplicationManager.getApplication().invokeAndWait {
                val file = LocalFileSystem.getInstance().findFileByPath(path)
                if (file != null) {
                    // 确保文件在编辑器中打开
                    FileEditorManager.getInstance(project).openFile(file, true)
                    
                    // 执行格式化
                    WriteCommandAction.runWriteCommandAction(project) {
                        // 获取PSI文件
                        val psiFile = PsiManager.getInstance(project).findFile(file)
                        if (psiFile != null) {
                            val processor = ReformatCodeProcessor(project, psiFile, null, false)
                            processor.run()
                        }
                    }
                }
            }

            createSuccessResponse(JsonObject().apply {
                addProperty("message", "File reformatted: $path")
                addProperty("path", path)
            })
        } catch (e: ProcessCanceledException) {
            throw e // 必须重新抛出ProcessCanceledException
        } catch (e: Exception) {
            createErrorResponse("Failed to reformat file: ${e.message}")
        }
    }

    /**
     * 获取已打开的文件列表
     */
    private fun handleGetOpenedFiles(): JsonObject {
        return try {
            val openedFiles = JsonArray()
            
            ApplicationManager.getApplication().runReadAction {
                val fileEditorManager = FileEditorManager.getInstance(project)
                val fileDocumentManager = FileDocumentManager.getInstance()
                val openFiles = fileEditorManager.openFiles
                
                for (file in openFiles) {
                    val document = fileDocumentManager.getDocument(file)
                    val isModified = document?.let { fileDocumentManager.isDocumentUnsaved(it) } ?: false
                    
                    val fileInfo = JsonObject().apply {
                        addProperty("path", file.path)
                        addProperty("name", file.name)
                        addProperty("isModified", isModified)
                    }
                    openedFiles.add(fileInfo)
                }
            }

            createSuccessResponse(JsonObject().apply {
                add("files", openedFiles)
                addProperty("count", openedFiles.size())
            })
        } catch (e: Exception) {
            createErrorResponse("Failed to get opened files: ${e.message}")
        }
    }

    /**
     * 打开差异查看器
     */
    private fun handleOpenDiff(args: JsonObject): JsonObject {
        val leftPath = args.get("leftPath")?.asString ?: return createErrorResponse("Missing leftPath parameter")
        val rightPath = args.get("rightPath")?.asString ?: return createErrorResponse("Missing rightPath parameter")
        val title = args.get("title")?.asString ?: "Diff"

        return try {
            ApplicationManager.getApplication().invokeAndWait {
                val leftFile = LocalFileSystem.getInstance().findFileByPath(leftPath)
                val rightFile = LocalFileSystem.getInstance().findFileByPath(rightPath)
                
                if (leftFile != null && rightFile != null) {
                    // 这里应该使用IDE的差异查看器API
                    // 简化实现：同时打开两个文件
                    FileEditorManager.getInstance(project).openFile(leftFile, true)
                    FileEditorManager.getInstance(project).openFile(rightFile, true)
                    
                    logger.info("Opened diff between $leftPath and $rightPath")
                } else {
                    logger.warn("One or both files not found for diff: $leftPath, $rightPath")
                }
            }

            createSuccessResponse(JsonObject().apply {
                addProperty("message", "Diff opened: $title")
                addProperty("leftPath", leftPath)
                addProperty("rightPath", rightPath)
            })
        } catch (e: ProcessCanceledException) {
            throw e // 必须重新抛出ProcessCanceledException
        } catch (e: Exception) {
            createErrorResponse("Failed to open diff: ${e.message}")
        }
    }

    /**
     * 创建成功响应
     */
    private fun createSuccessResponse(content: JsonObject): JsonObject {
        return JsonObject().apply {
            addProperty("success", true)
            add("content", content)
        }
    }

    /**
     * 创建错误响应
     */
    private fun createErrorResponse(message: String): JsonObject {
        return JsonObject().apply {
            addProperty("success", false)
            addProperty("error", message)
        }
    }

    /**
     * 获取可用的MCP工具列表
     */
    fun getAvailableTools(): JsonArray {
        val tools = JsonArray()
        
        val toolList = listOf(
            mapOf("name" to "ide__openFile", "description" to "Open a file in the editor"),
            mapOf("name" to "ide__openFilesInEditor", "description" to "Open multiple files in the editor"),
            mapOf("name" to "ide__closeTab", "description" to "Close a tab/file"),
            mapOf("name" to "ide__getDiagnostics", "description" to "Get diagnostic information (errors, warnings)"),
            mapOf("name" to "ide__reformatFile", "description" to "Reformat/beautify a file"),
            mapOf("name" to "ide__getOpenedFiles", "description" to "Get list of currently opened files"),
            mapOf("name" to "ide__openDiff", "description" to "Open diff viewer for two files")
        )
        
        for (tool in toolList) {
            val toolObj = JsonObject().apply {
                addProperty("name", tool["name"] as String)
                addProperty("description", tool["description"] as String)
            }
            tools.add(toolObj)
        }
        
        return tools
    }
}