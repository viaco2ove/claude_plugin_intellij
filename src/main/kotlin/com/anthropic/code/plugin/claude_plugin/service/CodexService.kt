package com.anthropic.code.plugin.claude_plugin.service

import com.anthropic.code.plugin.claude_plugin.settings.ClaudePluginSettings
import com.anthropic.code.plugin.claude_plugin.codex.CodexToolWindow
import com.anthropic.code.plugin.claude_plugin.MessageContext
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import kotlinx.coroutines.*
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

/**
 * Codex服务类 - 实现与Codex CLI的真正通信
 * 使用JSON-RPC 2.0协议通过进程的stdin/stdout进行通信
 */
@Service(Service.Level.APP)
class CodexService {
    private val logger = Logger.getInstance(CodexService::class.java)
    private val gson = Gson()
    private var codexProcess: Process? = null
    private var processWriter: BufferedWriter? = null
    private var processReader: BufferedReader? = null
    private val coroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    
    companion object {
        fun getInstance(): CodexService {
            return ApplicationManager.getApplication().getService(CodexService::class.java)
        }
    }
    
    /**
     * 检查Codex CLI是否可用
     */
    fun isCodexAvailable(): Boolean {
        return try {
            val codexCommand = getConfiguredCodexCommand()
            logger.info("检测Codex命令: $codexCommand")
            
            val process = ProcessBuilder(codexCommand, "--version")
                .redirectErrorStream(true)
                .start()
            
            val result = process.waitFor(10, TimeUnit.SECONDS)
            val exitCode = if (result) process.exitValue() else -1
            
            // 读取输出用于调试
            val output = process.inputStream.bufferedReader().use { it.readText() }
            logger.info("Codex版本检测结果 - 退出码: $exitCode, 输出: ${output.take(200)}")
            
            result && exitCode == 0
        } catch (e: Exception) {
            logger.warn("Codex可用性检查失败: ${e.message}")
            false
        }
    }
    
    /**
     * 获取配置的Codex命令路径
     */
    private fun getConfiguredCodexCommand(): String {
        val settings = ClaudePluginSettings.Companion.getInstance()
        val configuredPath = settings.codexPath.trim()
        
        // 如果设置了自定义路径且不是默认值，使用自定义路径
        if (configuredPath.isNotEmpty() && configuredPath != "codex") {
            logger.info("使用配置的Codex路径: $configuredPath")
            return configuredPath
        }
        
        // 否则使用自动检测逻辑
        return findCodexCommand()
    }
    
    /**
     * 查找Codex命令
     * 参考Claude Code的查找逻辑
     */
    private fun findCodexCommand(): String {
        val isWindows = System.getProperty("os.name").lowercase().contains("windows")
        val possibleCommands = if (isWindows) {
            // Windows下可能的命令名称
            listOf("codex.cmd", "codex.exe", "openai-codex.cmd", "openai-codex.exe")
        } else {
            // Unix/Linux/Mac下可能的命令名称
            listOf("codex", "openai-codex")
        }
        
        // 首先尝试直接执行命令（如果在PATH中）
        for (cmd in possibleCommands) {
            if (isValidCodexCommand(cmd)) {
                logger.info("找到有效的Codex命令: $cmd")
                return cmd
            }
        }
        
        // 如果直接执行失败，搜索PATH目录
        val pathSeparator = System.getProperty("path.separator")
        val pathEnv = System.getenv("PATH") ?: ""
        
        for (pathDir in pathEnv.split(pathSeparator)) {
            if (pathDir.isNotEmpty()) {
                for (cmd in possibleCommands) {
                    val fullPath = if (pathDir.endsWith("\\") || pathDir.endsWith("/")) {
                        pathDir + cmd
                    } else {
                        pathDir + System.getProperty("file.separator") + cmd
                    }
                    
                    val file = File(fullPath)
                    if (file.exists() && file.canExecute()) {
                        if (isValidCodexCommand(fullPath)) {
                            logger.info("在PATH中找到Codex: $fullPath")
                            return fullPath
                        }
                    }
                }
            }
        }
        
        // 默认返回codex，让系统去查找
        return if (isWindows) "codex.cmd" else "codex"
    }
    
    /**
     * 验证是否是有效的Codex命令
     */
    private fun isValidCodexCommand(command: String): Boolean {
        return try {
            val process = ProcessBuilder(command, "--help")
                .redirectErrorStream(true)
                .start()
            
            val result = process.waitFor(5, TimeUnit.SECONDS)
            if (!result) {
                process.destroyForcibly()
                return false
            }
            
            val exitCode = process.exitValue()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            
            // 检查输出是否包含codex相关信息
            val isCodex = output.lowercase().contains("codex") || 
                         output.lowercase().contains("openai") ||
                         exitCode == 0
                         
            logger.debug("命令验证: $command, 退出码: $exitCode, 是否Codex: $isCodex")
            isCodex
            
        } catch (e: Exception) {
            logger.debug("命令验证失败: $command - ${e.message}")
            false
        }
    }
    
    /**
     * 使用安静模式发送消息到Codex
     * 注意：此方法已部分废弃，推荐使用终端发送方式
     */
    suspend fun sendToCodexQuiet(message: String, project: Project? = null): CodexResponse = withContext(Dispatchers.IO) {
        try {
            logger.info("=== 传统 Codex 通信方式 ===")
            logger.info("注意：建议使用Codex工具窗口的终端选择功能")
            logger.info("发送消息长度: ${message.length} 字符")
            logger.info("消息预览: ${message.take(200)}...")
            
            logToCodexWindow(project, "=== 传统 Codex 通信方式 ===")
            logToCodexWindow(project, "⚠️ 建议：请使用Codex工具窗口的终端选择功能")
            logToCodexWindow(project, "发送消息长度: ${message.length} 字符")
            logToCodexWindow(project, "消息预览: ${message.take(200)}...")
            
            // 返回建议信息
            val suggestion = buildString {
                appendLine("建议使用新的终端发送方式：")
                appendLine("1. 在Codex工具窗口选择目标终端")
                appendLine("2. 在编辑器右键选择'发送到codex'")
                appendLine("3. 代码将以 @filename 格式直接发送到终端")
                appendLine()
                appendLine("这样可以实现真正的交互式对话！")
            }
            
            logToCodexWindow(project, suggestion)
            CodexResponse.Success(suggestion)
            
        } catch (e: Exception) {
            logger.error("Codex调用失败", e)
            CodexResponse.Error("建议使用终端发送方式: ${e.message}")
        }
    }
    
    /**
     * 废弃：现在使用终端标题发送方式，不再需要 exec 通信
     */
    @Deprecated("已废弃，现在使用终端发送方式")
    private suspend fun tryDifferentCodexMethods(project: Project?, codexCommand: String, message: String): CodexResponse {
        logToCodexWindow(project, "注意：此方法已废弃，现在请使用终端发送功能")
        return CodexResponse.Error("此通信方式已废弃，请使用Codex工具窗口的终端选择功能")
    }
    
    /**
     * 废弃：codex exec 一次性执行方式不符合当前业务需求
     */
    @Deprecated("已废弃，codex exec 不支持持续对话")
    private suspend fun tryExecMethod(project: Project?, codexCommand: String, message: String): CodexResponse {
        logToCodexWindow(project, "codex exec 方式已废弃，请使用终端发送")
        return CodexResponse.Error("codex exec 方式已废弃")
    }
    
    /**
     * 废弃：这种参数传递方式不是真正的交互模式
     */
    @Deprecated("已废弃，不是真正的交互模式")
    private suspend fun tryInteractiveMethod(project: Project?, codexCommand: String, message: String): CodexResponse {
        logToCodexWindow(project, "伪交互模式已废弃，请使用真正的终端交互")
        return CodexResponse.Error("伪交互模式已废弃")
    }
    
    
    /**
     * 废弃：处理进程响应的方法，现在用终端直接交互
     */
    @Deprecated("已废弃，现在用终端直接交互")
    private suspend fun processCodexResponse(project: Project?, process: Process, method: String): CodexResponse {
        logToCodexWindow(project, "$method 响应处理已废弃")
        return CodexResponse.Error("响应处理方式已废弃")
    }
    
    /**
     * 启动持久的Codex进程用于JSON-RPC通信
     */
    suspend fun startCodexProcess(): Boolean = withContext(Dispatchers.IO) {
        try {
            if (codexProcess?.isAlive == true) {
                logger.info("Codex进程已在运行")
                return@withContext true
            }
            
            logger.info("启动Codex进程...")
            
            val codexCommand = getConfiguredCodexCommand()
            val process = ProcessBuilder(codexCommand)
                .redirectErrorStream(false)
                .start()
            
            codexProcess = process
            processWriter = BufferedWriter(OutputStreamWriter(process.outputStream, StandardCharsets.UTF_8))
            processReader = BufferedReader(InputStreamReader(process.inputStream, StandardCharsets.UTF_8))
            
            logger.info("Codex进程启动成功")
            true
            
        } catch (e: Exception) {
            logger.error("启动Codex进程失败", e)
            false
        }
    }
    
    /**
     * 停止Codex进程
     */
    fun stopCodexProcess() {
        try {
            processWriter?.close()
            processReader?.close()
            
            codexProcess?.let { process ->
                if (process.isAlive) {
                    // 先尝试优雅关闭
                    process.destroy()
                    
                    // 等待5秒，如果还没关闭就强制终止
                    if (!process.waitFor(5, TimeUnit.SECONDS)) {
                        process.destroyForcibly()
                    }
                }
            }
            
            codexProcess = null
            processWriter = null
            processReader = null
            
            logger.info("Codex进程已停止")
            
        } catch (e: Exception) {
            logger.error("停止Codex进程时出错", e)
        }
    }
    
    /**
     * 通过持久连接发送JSON-RPC消息
     */
    suspend fun sendJsonRpcMessage(request: JsonObject): CodexResponse = withContext(Dispatchers.IO) {
        try {
            val writer = processWriter ?: throw CodexException("Codex进程未启动")
            val reader = processReader ?: throw CodexException("Codex进程未启动")
            
            // 发送JSON-RPC消息
            val jsonString = gson.toJson(request)
            logger.info("发送JSON-RPC: $jsonString")
            
            writer.write(jsonString)
            writer.newLine()
            writer.flush()
            
            // 读取响应
            val response = withTimeoutOrNull(15000) {
                reader.readLine()
            } ?: throw CodexException("读取响应超时")
            
            logger.info("接收JSON-RPC响应: ${response.take(200)}...")
            
            parseCodexResponse(response)
            
        } catch (e: Exception) {
            logger.error("JSON-RPC通信失败", e)
            CodexResponse.Error("JSON-RPC通信失败: ${e.message}")
        }
    }
    
    /**
     * 解析Codex的响应
     */
    private fun parseCodexResponse(responseText: String): CodexResponse {
        return try {
            // 首先尝试解析为JSON
            val jsonElement = JsonParser.parseString(responseText.trim())
            
            if (jsonElement.isJsonObject) {
                val jsonObj = jsonElement.asJsonObject
                
                // 检查是否是JSON-RPC响应
                if (jsonObj.has("jsonrpc")) {
                    if (jsonObj.has("error")) {
                        val error = jsonObj.getAsJsonObject("error")
                        val message = error.get("message")?.asString ?: "未知JSON-RPC错误"
                        CodexResponse.Error("JSON-RPC错误: $message")
                    } else if (jsonObj.has("result")) {
                        val result = jsonObj.get("result").asString
                        CodexResponse.Success(result)
                    } else {
                        CodexResponse.Error("无效的JSON-RPC响应格式")
                    }
                } else {
                    // 普通JSON响应
                    val message = jsonObj.get("message")?.asString 
                        ?: jsonObj.get("content")?.asString
                        ?: jsonObj.toString()
                    CodexResponse.Success(message)
                }
            } else {
                // 简单文本响应
                CodexResponse.Success(responseText)
            }
            
        } catch (e: Exception) {
            logger.warn("解析Codex响应失败，返回原始文本", e)
            // 如果JSON解析失败，返回原始文本
            CodexResponse.Success(responseText)
        }
    }
    
    /**
     * 格式化代码发送消息
     */
    fun formatCodeMessage(context: MessageContext): String {
        return when {
            context.hasSelection() -> {
                val fileName = context.getFileName() ?: "代码片段"
                val relativePath = context.file?.let { 
                    getRelativePath(context.project, it) 
                } ?: fileName
                
                "请分析这段代码:\n\n文件: $relativePath\n\n```\n${context.selectedText}\n```"
            }
            context.file != null -> {
                val relativePath = getRelativePath(context.project, context.file!!)
                "请分析文件: @$relativePath"
            }
            else -> {
                throw IllegalArgumentException("没有可发送的代码内容")
            }
        }
    }
    
    /**
     * 获取项目相对路径
     */
    private fun getRelativePath(project: Project, file: VirtualFile): String {
        return try {
            val projectPath = project.basePath ?: return file.name
            val projectFile = File(projectPath).canonicalFile
            val fileCanonical = File(file.path).canonicalFile
            
            val relativePath = projectFile.toURI().relativize(fileCanonical.toURI()).path
            relativePath.replace('\\', '/')
        } catch (e: Exception) {
            file.name
        }
    }
    
    /**
     * 详细检测Codex CLI
     * 返回包含所有检测信息的结果
     */
    fun detectCodexDetailed(): CodexDetectionResult {
        val attemptedCommands = mutableListOf<String>()
        val searchPaths = mutableListOf<String>()
        var foundCommand: String? = null
        var versionInfo: String? = null
        var errorMessage: String? = null
        
        try {
            // 首先检查设置中的自定义路径
            val settings = ClaudePluginSettings.Companion.getInstance()
            if (settings.codexPath.isNotEmpty() && settings.codexPath != "codex") {
                attemptedCommands.add(settings.codexPath)
                
                val customResult = testCodexCommand(settings.codexPath)
                if (customResult.isSuccess) {
                    foundCommand = settings.codexPath
                    versionInfo = customResult.output
                    logger.info("使用设置中的Codex路径: $foundCommand")
                    
                    return CodexDetectionResult(
                        isAvailable = true,
                        commandFound = foundCommand,
                        searchPaths = listOf("用户设置"),
                        attemptedCommands = attemptedCommands,
                        errorMessage = null,
                        versionInfo = versionInfo
                    )
                } else {
                    errorMessage = "设置中的路径无效: ${customResult.error}"
                }
            }
            
            val isWindows = System.getProperty("os.name").lowercase().contains("windows")
            val possibleCommands = if (isWindows) {
                listOf("codex.cmd", "codex.exe", "openai-codex.cmd", "openai-codex.exe", "codex")
            } else {
                listOf("codex", "openai-codex")
            }
            
            attemptedCommands.addAll(possibleCommands)
            
            // 首先尝试PATH中的命令
            for (cmd in possibleCommands) {
                val result = testCodexCommand(cmd)
                if (result.isSuccess) {
                    foundCommand = cmd
                    versionInfo = result.output
                    logger.info("在PATH中找到Codex: $foundCommand")
                    break
                } else if (result.error != null) {
                    if (errorMessage == null) {
                        errorMessage = result.error
                    }
                }
            }
            
            // 如果PATH中没找到，搜索常见目录
            if (foundCommand == null) {
                val pathEnv = System.getenv("PATH") ?: ""
                val pathDirs = pathEnv.split(System.getProperty("path.separator"))
                    .filter { it.isNotEmpty() }
                
                searchPaths.addAll(pathDirs)
                
                for (pathDir in pathDirs) {
                    for (cmd in possibleCommands) {
                        val fullPath = if (pathDir.endsWith("\\") || pathDir.endsWith("/")) {
                            pathDir + cmd
                        } else {
                            pathDir + System.getProperty("file.separator") + cmd
                        }
                        
                        val file = File(fullPath)
                        if (file.exists() && file.canExecute()) {
                            val result = testCodexCommand(fullPath)
                            if (result.isSuccess) {
                                foundCommand = fullPath
                                versionInfo = result.output
                                logger.info("在PATH目录中找到Codex: $foundCommand")
                                break
                            }
                        }
                    }
                    if (foundCommand != null) break
                }
            }
            
            return CodexDetectionResult(
                isAvailable = foundCommand != null,
                commandFound = foundCommand,
                searchPaths = searchPaths,
                attemptedCommands = attemptedCommands,
                errorMessage = if (foundCommand == null) errorMessage else null,
                versionInfo = versionInfo
            )
            
        } catch (e: Exception) {
            logger.error("Codex检测过程异常", e)
            return CodexDetectionResult(
                isAvailable = false,
                commandFound = null,
                searchPaths = searchPaths,
                attemptedCommands = attemptedCommands,
                errorMessage = "检测过程异常: ${e.message}",
                versionInfo = null
            )
        }
    }
    
    /**
     * 测试单个Codex命令
     */
    private fun testCodexCommand(command: String): CommandTestResult {
        return try {
            val process = ProcessBuilder(command, "--version")
                .redirectErrorStream(true)
                .start()
            
            val completed = process.waitFor(5, TimeUnit.SECONDS)
            if (!completed) {
                process.destroyForcibly()
                return CommandTestResult(false, null, "命令执行超时")
            }
            
            val exitCode = process.exitValue()
            val output = process.inputStream.bufferedReader().use { it.readText().trim() }
            
            when {
                exitCode == 0 -> CommandTestResult(true, output, null)
                output.lowercase().contains("codex") -> CommandTestResult(true, output, null)
                output.lowercase().contains("openai") -> CommandTestResult(true, output, null)
                else -> CommandTestResult(false, null, "退出码: $exitCode, 输出: ${output.take(100)}")
            }
            
        } catch (e: Exception) {
            CommandTestResult(false, null, e.message ?: "未知错误")
        }
    }
    
    /**
     * 命令测试结果
     */
    private data class CommandTestResult(
        val isSuccess: Boolean,
        val output: String?,
        val error: String?
    )
    
    /**
     * 输出日志到 Codex 工具窗口
     */
    fun logToCodexWindow(project: Project?, message: String) {
        try {
            logger.info("[CodexLog] $message")
            
            // 如果有项目实例，输出到工具窗口
            if (project != null) {
                try {
                    val toolWindow = CodexToolWindow.Companion.getInstance(project)
                    toolWindow.appendLog(message)
                } catch (e: Exception) {
                    logger.warn("无法输出到Codex工具窗口: ${e.message}")
                }
            }
        } catch (e: Exception) {
            logger.warn("logToCodexWindow 异常: ${e.message}")
        }
    }
    
    /**
     * 清理资源
     */
    fun dispose() {
        coroutineScope.cancel()
        stopCodexProcess()
    }
}

/**
 * Codex响应封装类
 */
sealed class CodexResponse {
    data class Success(val content: String) : CodexResponse()
    data class Error(val message: String) : CodexResponse()
    
    fun isSuccess(): Boolean = this is Success
    fun getResponseContent(): String = when (this) {
        is Success -> content
        is Error -> ""
    }
    fun getErrorMessage(): String = when (this) {
        is Success -> ""
        is Error -> message
    }
}

/**
 * Codex检测结果详细信息
 */
data class CodexDetectionResult(
    val isAvailable: Boolean,
    val commandFound: String?,
    val searchPaths: List<String>,
    val attemptedCommands: List<String>,
    val errorMessage: String?,
    val versionInfo: String?
) {
    fun getDetailedReport(): String {
        return buildString {
            appendLine("=== Codex CLI 检测报告 ===")
            appendLine()
            appendLine("检测结果: ${if (isAvailable) "✅ 可用" else "❌ 不可用"}")
            
            if (commandFound != null) {
                appendLine("找到命令: $commandFound")
            }
            
            if (versionInfo != null) {
                appendLine("版本信息: $versionInfo")
            }
            
            if (errorMessage != null) {
                appendLine("错误信息: $errorMessage")
            }
            
            appendLine()
            appendLine("搜索的命令:")
            attemptedCommands.forEach { cmd ->
                appendLine("  - $cmd")
            }
            
            appendLine()
            appendLine("搜索的路径:")
            if (searchPaths.isEmpty()) {
                appendLine("  - 仅在PATH环境变量中搜索")
            } else {
                searchPaths.forEach { path ->
                    appendLine("  - $path")
                }
            }
            
            appendLine()
            if (!isAvailable) {
                appendLine("解决方案:")
                appendLine("1. 安装OpenAI Codex CLI:")
                appendLine("   npm install -g @openai/codex")
                appendLine("2. 或者在设置中指定codex命令的完整路径")
                appendLine("3. 确保命令在PATH环境变量中")
            }
        }
    }
}

/**
 * Codex异常类
 */
class CodexException(message: String, cause: Throwable? = null) : Exception(message, cause)