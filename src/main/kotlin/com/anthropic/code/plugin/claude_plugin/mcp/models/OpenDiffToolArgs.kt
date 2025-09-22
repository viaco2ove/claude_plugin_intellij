package com.anthropic.code.plugin.claude_plugin.mcp.models

import kotlinx.serialization.Serializable

@Serializable
data class OpenDiffToolArgs(
    val filePath: String,
    val originalContent: String,
    val modifiedContent: String,
    val tabName: String? = null
)