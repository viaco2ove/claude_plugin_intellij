package com.anthropic.code.plugin.claude_plugin.actions

import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.diagnostic.logger

class RejectDiffAction : AnAction() {
    private val logger = logger<RejectDiffAction>()
    
    override fun actionPerformed(e: AnActionEvent) {
        logger.info("执行拒绝修改操作")
        // 这个action会在DiffTools中被重新注册为具体的实现
    }
    
    override fun update(e: AnActionEvent) {
        // 默认禁用，只有在diff context中才启用
        e.presentation.isEnabled = false
    }
}