package com.anthropic.code.plugin.claude_plugin.service

import com.anthropic.code.plugin.claude_plugin.settings.ClaudePluginSettings
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.diagnostic.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader

@Service(Service.Level.APP)
class ClaudeCodeService {
    private val logger = Logger.getInstance(ClaudeCodeService::class.java)
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var claudeProcess: Process? = null
    private var isConnected = false

    companion object {
        fun getInstance(): ClaudeCodeService {
            return ApplicationManager.getApplication().getService(ClaudeCodeService::class.java)
        }
    }

    fun startClaudeCode(claudePath: String): Boolean {
        return try {
            // 验证Claude Code可用性
            val processBuilder = ProcessBuilder(claudePath, "--version")
            logger.info("验证Claude Code可用性...")
            processBuilder.redirectErrorStream(true)

            val testProcess = processBuilder.start()
            val result = testProcess.waitFor()

            if (result == 0) {
                logger.info("Claude Code验证成功")
                isConnected = true
                true
            } else {
                logger.warn("Claude Code验证失败")
                false
            }
        } catch (e: Exception) {
            logger.error("验证Claude Code失败", e)
            false
        }
    }




    fun stopClaudeCode() {
        claudeProcess?.destroyForcibly()
        claudeProcess = null
        isConnected = false
        logger.info("Claude Code服务已停止")
    }

    suspend fun sendMessage(message: String): String? {
        if (!isConnected) {
            logger.warn("Claude Code未验证")
            return "请先验证Claude Code可用性"
        }

        return withContext(Dispatchers.IO) {
            try {
                // 简化的进程通信方式（如果需要的话）
                logger.info("使用进程通信方式发送消息")
                val settings = ClaudePluginSettings.Companion.getInstance()
                val processBuilder = ProcessBuilder(settings.claudePath)
                processBuilder.redirectErrorStream(false)

                val process = processBuilder.start()

                // 发送消息
                process.outputStream.use { output ->
                    output.write("$message\n".toByteArray())
                    output.flush()
                }

                // 读取响应 - 简化版本
                val response = BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                    val sb = StringBuilder()
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        sb.appendLine(line)
                        if (sb.length > 1000) break
                    }
                    sb.toString().trim()
                }

                process.destroyForcibly()

                if (response.isNotEmpty()) {
                    response
                } else {
                    "未收到Claude Code响应"
                }
            } catch (e: Exception) {
                logger.error("与Claude Code通信异常", e)
                "通信错误: ${e.message}"
            }
        }
    }

    fun isConnected(): Boolean = isConnected


    fun getConnectionStatus(): String {
        return if (isConnected) {
            "Claude Code已验证"
        } else {
            "Claude Code未验证"
        }
    }
}