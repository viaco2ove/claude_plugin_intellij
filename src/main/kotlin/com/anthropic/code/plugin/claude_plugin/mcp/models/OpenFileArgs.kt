package com.anthropic.code.plugin.claude_plugin.mcp.models

import kotlinx.serialization.Serializable

@Serializable
data class OpenFileArgs(
    val filePath: String,
    val preview: Boolean = false,
    val startText: String? = null,
    val endText: String? = null,
    val selectToEndOfLine: Boolean = false,
    val makeFrontmost: Boolean = false
)