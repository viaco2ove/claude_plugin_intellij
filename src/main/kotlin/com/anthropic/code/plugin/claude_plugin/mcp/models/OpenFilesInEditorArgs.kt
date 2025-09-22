package com.anthropic.code.plugin.claude_plugin.mcp.models

import kotlinx.serialization.Serializable

@Serializable
data class OpenFilesInEditorArgs(
    val filePaths: List<String>
)