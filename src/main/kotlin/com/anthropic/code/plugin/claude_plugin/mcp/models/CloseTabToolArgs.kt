package com.anthropic.code.plugin.claude_plugin.mcp.models

import kotlinx.serialization.Serializable

@Serializable
data class CloseTabToolArgs(
    val filePath: String? = null,
    val tab_name: String? = null
)