package com.anthropic.code.plugin.claude_plugin.service

import kotlinx.serialization.Serializable

/**
 * Lock文件JSON内容，完全匹配官方Claude Code插件格式
 * 基于官方插件生成的lock文件分析
 */
@Serializable
data class LockFileJsonContent(
    val workspaceFolders: List<String>,
    val pid: Long,
    val ideName: String,
    val transport: String,
    val runningInWindows: Boolean,
    val authToken: String,
    val host: String,
    val port: Int,
    val timestamp: Long,
    val version: String
)