package com.anthropic.code.plugin.claude_plugin.mcp.tools

import com.anthropic.code.plugin.claude_plugin.service.MCPService
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.project.Project
import io.modelcontextprotocol.kotlin.sdk.server.Server
import org.jetbrains.annotations.NotNull

/**
 * 主要的MCP工具管理器
 * 完全基于官方Claude Code插件的ToolManager设计
 * 使用真正的MCPService和Server接口
 */
class ToolManager(@NotNull private val mcpService: MCPService) {
    private val logger = logger<ToolManager>()

    /**
     * 向MCP服务器注册所有工具
     * 与官方插件的addTools方法签名完全一致
     */
    fun addTools(@NotNull project: Project, @NotNull mcpServer: Server) {
        logger.info("开始注册所有MCP工具")
        
        // 注册所有工具类，按照官方插件的顺序
        DiffTools.addTools(project, mcpServer, mcpService)
        FileTools.addTools(project, mcpServer)
        EditorTools.addTools(project, mcpServer)
        DiagnosticTools.addTools(project, mcpServer, mcpService)
        
        logger.info("所有MCP工具注册完成")
    }
}