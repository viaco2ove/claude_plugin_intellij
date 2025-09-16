package com.anthropic.code.plugin.claude_plugin

import com.intellij.openapi.diagnostic.Logger
import org.java_websocket.client.WebSocketClient
import org.java_websocket.handshake.ServerHandshake
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.Timer
import java.util.TimerTask
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.util.UUID

/**
 * 增强的WebSocket客户端
 * 支持心跳、重连、消息队列等高级功能
 */
class ClaudeWebSocketClient(serverUri: URI, private val authToken: String) : WebSocketClient(serverUri) {
    private val logger = Logger.getInstance(ClaudeWebSocketClient::class.java)
    private val isConnectedFlag = AtomicBoolean(false)
    private val isAuthenticated = AtomicBoolean(false)
    
    // 消息处理
    private var messageHandler: ((String) -> Unit)? = null
    private val messageQueue = ConcurrentLinkedQueue<PendingMessage>()
    
    // 心跳和重连
    private var heartbeatTimer: Timer? = null
    private var reconnectTimer: Timer? = null
    private var reconnectAttempts = 0
    private val maxReconnectAttempts = 5
    private val heartbeatInterval = 30000L // 30秒
    private val reconnectDelay = 5000L // 5秒
    
    override fun onOpen(handshake: ServerHandshake?) {
        logger.info("WebSocket连接已建立，服务器: ${uri}")
        isConnectedFlag.set(true)
        reconnectAttempts = 0 // 重置重连计数
        
        // 发送认证信息
        sendAuthenticationMessage()
    }
    
    override fun onMessage(message: String?) {
        logger.debug("收到WebSocket消息: ${message?.take(100)}...")
        message?.let { handleIncomingMessage(it) }
    }
    
    override fun onClose(code: Int, reason: String?, remote: Boolean) {
        logger.info("WebSocket连接关闭: code=$code, reason=$reason, remote=$remote")
        isConnectedFlag.set(false)
        isAuthenticated.set(false)
        stopHeartbeat()
        
        // 如果是非预期关闭且重连次数未超限，尝试重连
        if (remote && reconnectAttempts < maxReconnectAttempts) {
            scheduleReconnect()
        }
    }
    
    override fun onError(ex: Exception?) {
        logger.error("WebSocket连接错误", ex)
        isConnectedFlag.set(false)
        isAuthenticated.set(false)
        
        // 如果重连次数未超限，尝试重连
        if (reconnectAttempts < maxReconnectAttempts) {
            scheduleReconnect()
        } else {
            logger.warn("达到最大重连次数($maxReconnectAttempts)，停止重连")
            notifyConnectionFailed()
        }
    }
    
    /**
     * 发送认证消息
     */
    private fun sendAuthenticationMessage() {
        try {
            val authMessage = JsonObject().apply {
                addProperty("type", "auth")
                addProperty("token", authToken)
            }
            
            super.send(authMessage.toString())
            logger.info("已发送认证消息")
            
            // 启动认证超时检查
            Timer().schedule(object : TimerTask() {
                override fun run() {
                    if (!isAuthenticated.get() && isOpen) {
                        logger.warn("认证超时，关闭连接")
                        close()
                    }
                }
            }, 10000) // 10秒认证超时
            
        } catch (e: Exception) {
            logger.error("发送认证消息失败", e)
        }
    }
    
    /**
     * 处理收到的消息
     */
    private fun handleIncomingMessage(message: String) {
        try {
            val json = JsonParser.parseString(message).asJsonObject
            val type = json.get("type")?.asString
            
            when (type) {
                "auth_success" -> {
                    logger.info("WebSocket认证成功")
                    isAuthenticated.set(true)
                    registerPlugin()
                    startHeartbeat()
                    flushMessageQueue()
                }
                "auth_error" -> {
                    val error = json.get("error")?.asString ?: "认证失败"
                    logger.error("WebSocket认证失败: $error")
                    close()
                }
                "pong" -> {
                    logger.debug("收到心跳响应")
                }
                "message", "response" -> {
                    // 转发给消息处理器
                    messageHandler?.invoke(message)
                }
                else -> {
                    logger.debug("收到未知类型消息: $type")
                    messageHandler?.invoke(message)
                }
            }
        } catch (e: Exception) {
            logger.warn("解析消息失败", e)
            // 尝试直接转发原始消息
            messageHandler?.invoke(message)
        }
    }
    
    /**
     * 注册插件信息
     */
    private fun registerPlugin() {
        try {
            val registerMessage = JsonObject().apply {
                addProperty("type", "register")
                addProperty("name", "IntelliJ Claude Plugin")
                addProperty("version", "2.0.0")
                add("capabilities", com.google.gson.JsonArray().apply {
                    add("file_context")
                    add("code_analysis")
                    add("real_time_chat")
                })
            }
            
            super.send(registerMessage.toString())
            logger.info("已注册插件信息")
        } catch (e: Exception) {
            logger.error("注册插件失败", e)
        }
    }
    
    /**
     * 启动心跳机制
     */
    private fun startHeartbeat() {
        stopHeartbeat() // 确保没有重复的心跳
        
        heartbeatTimer = Timer("ClaudeWebSocketHeartbeat").apply {
            schedule(object : TimerTask() {
                override fun run() {
                    if (isConnectedToClaude()) {
                        try {
                            val pingMessage = JsonObject().apply {
                                addProperty("type", "ping")
                                addProperty("timestamp", System.currentTimeMillis())
                            }
                            super@ClaudeWebSocketClient.send(pingMessage.toString())
                            logger.debug("发送心跳消息")
                        } catch (e: Exception) {
                            logger.warn("发送心跳失败", e)
                        }
                    } else {
                        cancel() // 停止心跳
                    }
                }
            }, heartbeatInterval, heartbeatInterval)
        }
        
        logger.info("心跳机制已启动，间隔: ${heartbeatInterval}ms")
    }
    
    /**
     * 停止心跳机制
     */
    private fun stopHeartbeat() {
        heartbeatTimer?.cancel()
        heartbeatTimer = null
        logger.debug("心跳机制已停止")
    }
    
    /**
     * 安排重连
     */
    private fun scheduleReconnect() {
        if (reconnectTimer != null) return // 已经在重连中
        
        reconnectAttempts++
        val delay = reconnectDelay * reconnectAttempts // 指数退避
        
        logger.info("安排第${reconnectAttempts}次重连，延迟: ${delay}ms")
        
        reconnectTimer = Timer("ClaudeWebSocketReconnect").apply {
            schedule(object : TimerTask() {
                override fun run() {
                    try {
                        logger.info("尝试重连到: $uri")
                        reconnectBlocking()
                        reconnectTimer = null
                    } catch (e: Exception) {
                        logger.error("重连失败", e)
                        reconnectTimer = null
                        
                        // 继续尝试重连
                        if (reconnectAttempts < maxReconnectAttempts) {
                            scheduleReconnect()
                        }
                    }
                }
            }, delay)
        }
    }
    
    /**
     * 刷新消息队列
     */
    private fun flushMessageQueue() {
        logger.info("刷新消息队列，待发送消息数: ${messageQueue.size}")
        
        while (messageQueue.isNotEmpty() && isConnectedToClaude()) {
            val pendingMessage = messageQueue.poll()
            if (pendingMessage != null) {
                try {
                    super.send(pendingMessage.content)
                    logger.debug("发送队列中的消息: ${pendingMessage.id}")
                } catch (e: Exception) {
                    logger.error("发送队列消息失败", e)
                    // 重新入队
                    messageQueue.offer(pendingMessage)
                    break
                }
            }
        }
    }
    
    /**
     * 通知连接失败
     */
    private fun notifyConnectionFailed() {
        val errorMessage = "WebSocket连接失败，已达到最大重连次数($maxReconnectAttempts)"
        logger.error(errorMessage)
        messageHandler?.invoke(errorMessage)
    }
    
    // 公共API方法
    
    fun setMessageHandler(handler: (String) -> Unit) {
        messageHandler = handler
    }
    
    fun isConnectedToClaude(): Boolean = isConnectedFlag.get() && isAuthenticated.get()
    
    /**
     * 发送消息到Claude
     * 支持消息队列，在连接断开时缓存消息
     */
    fun sendToClaude(message: String): Boolean {
        return try {
            val claudeMessage = JsonObject().apply {
                addProperty("type", "message")
                addProperty("id", UUID.randomUUID().toString())
                addProperty("content", message)
                addProperty("timestamp", System.currentTimeMillis())
            }
            
            val messageContent = claudeMessage.toString()
            
            if (isConnectedToClaude()) {
                super.send(messageContent)
                logger.debug("直接发送消息: ${message.take(50)}...")
                true
            } else {
                // 添加到队列
                val pendingMessage = PendingMessage(
                    id = claudeMessage.get("id").asString,
                    content = messageContent,
                    timestamp = System.currentTimeMillis()
                )
                messageQueue.offer(pendingMessage)
                logger.info("消息已添加到队列: ${pendingMessage.id}")
                false // 返回false表示未立即发送
            }
        } catch (e: Exception) {
            logger.error("发送消息失败", e)
            false
        }
    }
    
    /**
     * 获取连接状态信息
     */
    fun getConnectionStatus(): String {
        return when {
            isConnectedToClaude() -> "已连接并认证到 $uri"
            isConnectedFlag.get() -> "已连接到 $uri，等待认证"
            reconnectAttempts > 0 -> "连接中断，重连尝试: $reconnectAttempts/$maxReconnectAttempts"
            else -> "未连接"
        }
    }
    
    /**
     * 优雅关闭连接
     */
    override fun close() {
        logger.info("开始关闭WebSocket连接")
        stopHeartbeat()
        reconnectTimer?.cancel()
        reconnectTimer = null
        
        try {
            if (isOpen) {
                super.close()
            }
        } catch (e: Exception) {
            logger.warn("关闭连接时出错", e)
        } finally {
            isConnectedFlag.set(false)
            isAuthenticated.set(false)
        }
    }
}

/**
 * 待发送消息数据类
 */
data class PendingMessage(
    val id: String,
    val content: String,
    val timestamp: Long
)