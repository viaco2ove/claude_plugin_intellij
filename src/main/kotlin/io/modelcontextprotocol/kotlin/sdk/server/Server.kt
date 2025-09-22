package io.modelcontextprotocol.kotlin.sdk.server

/**
 * 简化的MCP Server接口
 * 为了兼容官方插件架构而创建
 */
interface Server {
    fun addTool(name: String, description: String, schema: Any, handler: suspend (Any) -> Any)
    fun start()
    fun stop()
}