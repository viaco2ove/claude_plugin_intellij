package com.anthropic.code.plugin.claude_plugin

import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.diagnostic.Logger
import java.util.concurrent.TimeUnit

/**
 * Codex检测调试工具
 * 用于调试Codex CLI检测问题
 */
class CodexDebugAction : AnAction("调试Codex检测") {
    private val logger = Logger.getInstance(CodexDebugAction::class.java)
    
    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        
        val result = debugCodexDetection()
        
        Messages.showInfoMessage(
            project,
            result,
            "Codex检测调试结果"
        )
    }
    
    private fun debugCodexDetection(): String {
        val results = StringBuilder()
        
        results.append("=== Codex CLI 检测调试 ===\n\n")
        
        // 1. 系统信息
        results.append("系统信息:\n")
        results.append("- OS: ${System.getProperty("os.name")}\n")
        results.append("- Java版本: ${System.getProperty("java.version")}\n")
        results.append("- 工作目录: ${System.getProperty("user.dir")}\n\n")
        
        // 2. PATH环境变量
        val pathEnv = System.getenv("PATH") ?: ""
        results.append("PATH环境变量:\n")
        pathEnv.split(System.getProperty("path.separator")).forEachIndexed { index, path ->
            if (path.isNotEmpty()) {
                results.append("  $index: $path\n")
            }
        }
        results.append("\n")
        
        // 3. 尝试不同的命令
        val isWindows = System.getProperty("os.name").lowercase().contains("windows")
        val commands = if (isWindows) {
            listOf("codex", "codex.cmd", "codex.exe", "openai-codex", "openai-codex.cmd", "openai-codex.exe")
        } else {
            listOf("codex", "openai-codex")
        }
        
        results.append("命令检测结果:\n")
        commands.forEach { cmd ->
            val cmdResult = testCommand(cmd)
            results.append("- $cmd: $cmdResult\n")
        }
        results.append("\n")
        
        // 4. 使用CodexService检测
        try {
            val codexService = CodexService.getInstance()
            val isAvailable = codexService.isCodexAvailable()
            results.append("CodexService检测结果: $isAvailable\n")
        } catch (e: Exception) {
            results.append("CodexService检测异常: ${e.message}\n")
        }
        
        return results.toString()
    }
    
    private fun testCommand(command: String): String {
        return try {
            // 测试 --version
            val versionResult = testCommandWithArg(command, "--version")
            if (versionResult.startsWith("✓")) {
                return versionResult
            }
            
            // 测试 --help
            val helpResult = testCommandWithArg(command, "--help")
            if (helpResult.startsWith("✓")) {
                return helpResult
            }
            
            // 测试无参数
            val noArgResult = testCommandWithArg(command, null)
            if (noArgResult.startsWith("✓")) {
                return noArgResult
            }
            
            "✗ 所有测试失败"
        } catch (e: Exception) {
            "✗ 异常: ${e.message}"
        }
    }
    
    private fun testCommandWithArg(command: String, arg: String?): String {
        return try {
            val builder = if (arg != null) {
                ProcessBuilder(command, arg)
            } else {
                ProcessBuilder(command)
            }
            
            val process = builder
                .redirectErrorStream(true)
                .start()
            
            val completed = process.waitFor(10, TimeUnit.SECONDS)
            if (!completed) {
                process.destroyForcibly()
                return "✗ 超时"
            }
            
            val exitCode = process.exitValue()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            
            val argStr = arg ?: "无参数"
            when {
                exitCode == 0 -> "✓ 成功 ($argStr): ${output.take(50).replace("\n", " ")}"
                output.lowercase().contains("codex") -> "✓ 找到Codex ($argStr, 退出码:$exitCode)"
                output.lowercase().contains("openai") -> "✓ 找到OpenAI ($argStr, 退出码:$exitCode)"
                else -> "✗ 失败 ($argStr, 退出码:$exitCode): ${output.take(30).replace("\n", " ")}"
            }
            
        } catch (e: Exception) {
            "✗ 异常: ${e.message}"
        }
    }
}