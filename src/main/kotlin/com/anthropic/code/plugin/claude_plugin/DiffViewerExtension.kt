package com.anthropic.code.plugin.claude_plugin

import com.intellij.diff.DiffContext
import com.intellij.diff.DiffExtension
import com.intellij.diff.FrameDiffTool
import com.intellij.diff.requests.DiffRequest
import com.intellij.openapi.diagnostic.logger

/**
 * Claude Code差异对比扩展
 * 扩展IntelliJ的差异对比功能，为Claude Code添加自定义行为
 */
class DiffViewerExtension : DiffExtension() {
    private val logger = logger<DiffViewerExtension>()
    
    override fun onViewerCreated(viewer: FrameDiffTool.DiffViewer, context: DiffContext, request: DiffRequest) {
        logger.info("Claude Code DiffViewerExtension: 差异对比查看器已创建")
        // 这里可以添加自定义的差异对比行为
        // 目前保持默认行为
    }
}