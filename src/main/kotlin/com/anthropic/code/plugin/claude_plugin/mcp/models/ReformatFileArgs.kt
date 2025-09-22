package com.anthropic.code.plugin.claude_plugin.mcp.models

import kotlinx.serialization.Serializable

@Serializable
data class ReformatFileArgs(
    val filePath: String
)