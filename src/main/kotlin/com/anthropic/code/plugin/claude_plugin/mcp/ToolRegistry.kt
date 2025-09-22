package com.anthropic.code.plugin.claude_plugin.mcp

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.intellij.openapi.diagnostic.Logger

/**
 * 工具注册表 - 模拟MCP SDK的工具管理
 * 跟踪所有注册的工具，供handleToolsList使用
 */
object ToolRegistry {
    private val logger = Logger.getInstance(ToolRegistry::class.java)
    private val registeredTools = mutableMapOf<String, ToolDefinition>()
    
    data class ToolDefinition(
        val name: String,
        val description: String,
        val inputSchema: Map<String, Any>
    )
    
    /**
     * 注册一个工具（模拟MCP SDK的addTool）
     */
    fun registerTool(name: String, description: String, schema: Map<String, Any>) {
        val toolDef = ToolDefinition(name, description, schema)
        registeredTools[name] = toolDef
        logger.info("注册工具: $name - $description")
    }
    
    /**
     * 获取所有注册的工具，格式化为MCP tools/list响应
     */
    fun getAllToolsAsJsonArray(): JsonArray {
        val tools = JsonArray()
        
        registeredTools.values.forEach { toolDef ->
            val tool = JsonObject().apply {
                addProperty("name", toolDef.name)
                addProperty("description", toolDef.description)
                
                // 转换schema为JsonObject
                val schemaJson = JsonObject()
                convertMapToJsonObject(toolDef.inputSchema, schemaJson)
                add("inputSchema", schemaJson)
            }
            tools.add(tool)
        }
        
        logger.info("返回 ${registeredTools.size} 个已注册的工具")
        return tools
    }
    
    /**
     * 检查工具是否已注册
     */
    fun isToolRegistered(name: String): Boolean = registeredTools.containsKey(name)
    
    /**
     * 获取所有已注册工具的名称
     */
    fun getRegisteredToolNames(): Set<String> = registeredTools.keys.toSet()
    
    /**
     * 清空所有注册的工具
     */
    fun clear() {
        registeredTools.clear()
        logger.info("清空工具注册表")
    }
    
    /**
     * 递归转换Map为JsonObject
     */
    private fun convertMapToJsonObject(map: Map<String, Any>, target: JsonObject) {
        map.forEach { (key, value) ->
            when (value) {
                is String -> target.addProperty(key, value)
                is Number -> target.addProperty(key, value)
                is Boolean -> target.addProperty(key, value)
                is Map<*, *> -> {
                    val nestedObj = JsonObject()
                    @Suppress("UNCHECKED_CAST")
                    convertMapToJsonObject(value as Map<String, Any>, nestedObj)
                    target.add(key, nestedObj)
                }
                is List<*> -> {
                    val array = JsonArray()
                    value.forEach { item ->
                        when (item) {
                            is String -> array.add(item)
                            is Number -> array.add(item)
                            is Boolean -> array.add(item)
                            else -> array.add(item.toString())
                        }
                    }
                    target.add(key, array)
                }
                else -> target.addProperty(key, value.toString())
            }
        }
    }
}