package com.anthropic.code.plugin.claude_plugin.mcp.notifications

import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.editor.Editor
import org.jetbrains.annotations.NotNull

/**
 * 官方兼容的通知管理器
 * 基于decompiled_source中的NotificationManager实现
 */
class NotificationManager {
    private val logger = logger<NotificationManager>()
    
    fun sendAtMentionedNotification(@NotNull editor: Editor) {
        logger.info("发送@提及通知")
        // TODO: 实现真实的@提及通知逻辑
    }
    
    fun sendSelectionChangedNotification(@NotNull editor: Editor) {
        logger.info("发送选择变更通知")
        // TODO: 实现真实的选择变更通知逻辑
    }
}