package com.anthropic.code.plugin.claude_plugin.settings

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.util.xmlb.XmlSerializerUtil

@State(name = "ClaudePluginSettings", storages = [Storage("claude-plugin.xml")])
@Service(Service.Level.APP)
class ClaudePluginSettings : PersistentStateComponent<ClaudePluginSettings> {
    // 基础设置
    var claudePath: String = "claude"
    var codexPath: String = "codex"      // 新增：Codex CLI路径
    var defaultMode: String = "terminal"     // 只支持终端模式
    var autoConnect: Boolean = false

    // 终端模式设置
    var terminalTimeout: Int = 30          // 终端操作超时(秒)
    var enableMultiLineCommand: Boolean = true  // 允许多行命令

    // WebSocket设置
    var webSocketPort: Int = 55335         // WebSocket默认端口
    var connectionTimeout: Int = 10        // 连接超时(秒)
    var maxReconnectAttempts: Int = 5      // 最大重连次数
    var heartbeatInterval: Int = 30        // 心跳间隔(秒)

    // 消息处理设置
    var maxMessageHistory: Int = 100       // 消息历史保留数量
    var enableSmartContext: Boolean = true // 智能上下文分析
    var maxSelectionSize: Int = 50000      // 最大选中文本大小(字符)
    var codexSendCodeContent: Boolean = false // Codex 是否附带选中代码正文（默认仅发送路径与行号）

    // 用户界面设置
    var showSuccessNotifications: Boolean = true   // 显示成功通知
    var showDetailedErrors: Boolean = true         // 显示详细错误信息
    var autoActivateTerminal: Boolean = true       // 自动激活终端窗口

    // 高级设置
    var enableDebugLogging: Boolean = false        // 启用调试日志
    var validateMessages: Boolean = true           // 验证消息格式

    companion object {
        fun getInstance(): ClaudePluginSettings {
            return ApplicationManager.getApplication().getService(ClaudePluginSettings::class.java)
        }
    }

    override fun getState(): ClaudePluginSettings = this

    override fun loadState(state: ClaudePluginSettings) {
        XmlSerializerUtil.copyBean(state, this)
    }

    /**
     * 获取WebSocket连接超时时间(毫秒)
     */
    fun getConnectionTimeoutMs(): Long = connectionTimeout * 1000L

    /**
     * 获取心跳间隔(毫秒)
     */
    fun getHeartbeatIntervalMs(): Long = heartbeatInterval * 1000L

    /**
     * 获取终端超时时间(毫秒)
     */
    fun getTerminalTimeoutMs(): Long = terminalTimeout * 1000L

    /**
     * 是否使用终端模式 (始终为true)
     */
    fun isTerminalMode(): Boolean = true

    /**
     * 是否使用面板模式 (已废弃，始终为false)
     */
    @Deprecated("面板模式已移除")
    fun isPanelMode(): Boolean = false

    /**
     * 验证设置值的有效性
     */
    fun validateSettings(): List<String> {
        val errors = mutableListOf<String>()

        if (claudePath.isBlank()) {
            errors.add("Claude命令路径不能为空")
        }

        if (defaultMode != "terminal") {
            errors.add("只支持终端模式")
        }

        if (webSocketPort !in 1024..65535) {
            errors.add("WebSocket端口必须在 1024-65535 范围内")
        }

        if (connectionTimeout !in 1..300) {
            errors.add("连接超时必须在 1-300 秒范围内")
        }

        if (maxReconnectAttempts !in 1..20) {
            errors.add("最大重连次数必须在 1-20 范围内")
        }

        if (heartbeatInterval !in 10..300) {
            errors.add("心跳间隔必须在 10-300 秒范围内")
        }

        if (maxMessageHistory !in 10..1000) {
            errors.add("消息历史数量必须在 10-1000 范围内")
        }

        if (maxSelectionSize !in 1000..1000000) {
            errors.add("最大选中文本大小必须在 1000-1000000 字符范围内")
        }

        return errors
    }

    /**
     * 重置为默认设置
     */
    fun resetToDefaults() {
        claudePath = "claude"
        codexPath = "codex"
        defaultMode = "terminal"
        autoConnect = false
        terminalTimeout = 30
        enableMultiLineCommand = true
        webSocketPort = 55335
        connectionTimeout = 10
        maxReconnectAttempts = 5
        heartbeatInterval = 30
        maxMessageHistory = 100
        enableSmartContext = true
        maxSelectionSize = 50000
        codexSendCodeContent = false
        showSuccessNotifications = true
        showDetailedErrors = true
        autoActivateTerminal = true
        enableDebugLogging = false
        validateMessages = true
    }

    /**
     * 复制设置到另一个实例
     */
    fun copyTo(target: ClaudePluginSettings) {
        target.claudePath = claudePath
        target.codexPath = codexPath
        target.defaultMode = defaultMode
        target.autoConnect = autoConnect
        target.terminalTimeout = terminalTimeout
        target.enableMultiLineCommand = enableMultiLineCommand
        target.webSocketPort = webSocketPort
        target.connectionTimeout = connectionTimeout
        target.maxReconnectAttempts = maxReconnectAttempts
        target.heartbeatInterval = heartbeatInterval
        target.maxMessageHistory = maxMessageHistory
        target.enableSmartContext = enableSmartContext
        target.maxSelectionSize = maxSelectionSize
        target.codexSendCodeContent = codexSendCodeContent
        target.showSuccessNotifications = showSuccessNotifications
        target.showDetailedErrors = showDetailedErrors
        target.autoActivateTerminal = autoActivateTerminal
        target.enableDebugLogging = enableDebugLogging
        target.validateMessages = validateMessages
    }
}
