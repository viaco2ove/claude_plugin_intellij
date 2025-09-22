package com.anthropic.code.plugin.claude_plugin.service

import com.anthropic.code.plugin.claude_plugin.mcp.notifications.NotificationManager
import com.anthropic.code.plugin.claude_plugin.mcp.tools.ToolManager
import com.intellij.openapi.project.Project
import io.modelcontextprotocol.kotlin.sdk.server.Server
import org.jetbrains.annotations.NotNull
import org.jetbrains.annotations.Nullable

/**
 * 官方兼容的MCP服务器信息数据类
 * 基于official plugin的McpServerInfo架构
 * 
 * 包含完整的MCP服务器生命周期管理信息
 */
data class McpServerInfo(
    @NotNull val server: Server,
    @NotNull val project: Project,
    @Nullable var pid: Long? = null,
    @NotNull val toolManager: ToolManager,
    @NotNull val notificationManager: NotificationManager,
    @Nullable var lockFileContent: LockFileJsonContent? = null,
    @Nullable var authToken: String? = null,
    var isStarted: Boolean = false,
    var startTime: Long = System.currentTimeMillis(),
    @Nullable var port: Int? = null
) {
    
    /**
     * 获取服务器状态摘要
     */
    fun getStatusSummary(): String {
        return buildString {
            appendLine("🔧 MCP服务器状态:")
            appendLine("   项目: ${project.name}")
            appendLine("   端口: ${port ?: "未设置"}")
            appendLine("   PID: ${pid ?: "未设置"}")
            appendLine("   启动状态: ${if (isStarted) "✅ 已启动" else "❌ 未启动"}")
            appendLine("   启动时间: ${java.time.Instant.ofEpochMilli(startTime)}")
            appendLine("   认证令牌: ${if (authToken?.isNotBlank() == true) "已设置" else "未设置"}")
            appendLine("   Lock文件: ${if (lockFileContent != null) "已创建" else "未创建"}")
            
            // 工具管理器信息
            if (server is MCPServerImpl) {
                val registeredTools = server.getRegisteredTools()
                appendLine("   已注册工具数: ${registeredTools.size}")
                if (registeredTools.isNotEmpty()) {
                    appendLine("   工具列表: ${registeredTools.joinToString(", ")}")
                }
            }
        }
    }
    
    /**
     * 验证服务器配置是否完整
     */
    fun isConfigurationValid(): Boolean {
        return server != null &&
               project != null &&
               toolManager != null &&
               notificationManager != null &&
               port != null &&
               port!! > 0
    }
    
    /**
     * 验证服务器是否可以接受连接
     */
    fun isReadyForConnections(): Boolean {
        return isConfigurationValid() &&
               isStarted &&
               lockFileContent != null &&
               authToken?.isNotBlank() == true
    }
    
    /**
     * 获取工具注册数量
     */
    fun getRegisteredToolCount(): Int {
        return if (server is MCPServerImpl) {
            server.getRegisteredTools().size
        } else {
            0
        }
    }
    
    /**
     * 获取已注册的工具列表
     */
    fun getRegisteredTools(): Set<String> {
        return if (server is MCPServerImpl) {
            server.getRegisteredTools()
        } else {
            emptySet()
        }
    }
    
    /**
     * 验证特定工具是否已注册
     */
    fun isToolRegistered(toolName: String): Boolean {
        return if (server is MCPServerImpl) {
            server.getRegisteredTools().contains(toolName)
        } else {
            false
        }
    }
    
    /**
     * 获取服务器运行时长（毫秒）
     */
    fun getUptime(): Long {
        return System.currentTimeMillis() - startTime
    }
    
    /**
     * 格式化的运行时长字符串
     */
    fun getFormattedUptime(): String {
        val uptimeMs = getUptime()
        val seconds = uptimeMs / 1000
        val minutes = seconds / 60
        val hours = minutes / 60
        
        return when {
            hours > 0 -> "${hours}小时${minutes % 60}分钟"
            minutes > 0 -> "${minutes}分钟${seconds % 60}秒"
            else -> "${seconds}秒"
        }
    }
}