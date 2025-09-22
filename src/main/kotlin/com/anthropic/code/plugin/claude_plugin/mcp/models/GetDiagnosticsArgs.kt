package com.anthropic.code.plugin.claude_plugin.mcp.models

import kotlinx.serialization.Serializable

@Serializable
data class GetDiagnosticsArgs(
    val uri: String? = null
)