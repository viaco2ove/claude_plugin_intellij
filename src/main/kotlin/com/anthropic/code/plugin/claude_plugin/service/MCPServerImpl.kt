package com.anthropic.code.plugin.claude_plugin.service

import io.modelcontextprotocol.kotlin.sdk.server.Server
import com.anthropic.code.plugin.claude_plugin.mcp.ToolRegistry
import com.intellij.openapi.diagnostic.Logger

/**
 * 模拟MCP SDK的Server实现
 * 使用工具注册表来跟踪注册的工具
 */
class MCPServerImpl : Server {
    private val logger = Logger.getInstance(MCPServerImpl::class.java)
    private val toolHandlers = mutableMapOf<String, suspend (Any) -> Any>()
    
    override fun addTool(name: String, description: String, schema: Any, handler: suspend (Any) -> Any) {
        logger.info("注册MCP工具: $name - $description")
        
        // 注册到工具注册表
        @Suppress("UNCHECKED_CAST")
        ToolRegistry.registerTool(name, description, schema as Map<String, Any>)
        
        // 保存处理器
        toolHandlers[name] = handler
    }
    
    override fun start() {
        logger.info("MCP Server已启动，工具数量: ${toolHandlers.size}")
    }
    
    override fun stop() {
        logger.info("MCP Server已停止")
        toolHandlers.clear()
        ToolRegistry.clear()
    }
    
    suspend fun callTool(name: String, args: Any): Any? {
        val handler = toolHandlers[name]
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
    
    fun getRegisteredTools(): Set<String> = toolHandlers.keys.toSet()
}