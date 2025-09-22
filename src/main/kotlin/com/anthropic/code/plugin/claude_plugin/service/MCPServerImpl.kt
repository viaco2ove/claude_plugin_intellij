package com.anthropic.code.plugin.claude_plugin.service

import io.modelcontextprotocol.kotlin.sdk.server.Server
import com.intellij.openapi.diagnostic.Logger

/**
 * 具体的MCP Server实现
 * 与官方架构兼容的简化版本
 */
class MCPServerImpl : Server {
    private val logger = Logger.getInstance(MCPServerImpl::class.java)
    private val tools = mutableMapOf<String, suspend (Any) -> Any>()
    
    override fun addTool(name: String, description: String, schema: Any, handler: suspend (Any) -> Any) {
        logger.info("注册MCP工具: $name - $description")
        tools[name] = handler
    }
    
    override fun start() {
        logger.info("MCP Server已启动，工具数量: ${tools.size}")
    }
    
    override fun stop() {
        logger.info("MCP Server已停止")
        tools.clear()
    }
    
    suspend fun callTool(name: String, args: Any): Any? {
        val handler = tools[name]
        return if (handler != null) {
            try {
                handler(args)
            } catch (e: Exception) {
                logger.error("MCP工具调用失败: $name", e)
                mapOf("error" to e.message)
            }
        } else {
            logger.warn("未找到MCP工具: $name")
            mapOf("error" to "Tool not found: $name")
        }
    }
    
    fun getRegisteredTools(): Set<String> = tools.keys.toSet()
}