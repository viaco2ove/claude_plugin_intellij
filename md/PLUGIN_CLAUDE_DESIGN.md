# Claude Code IntelliJ 插件设计方案

## 项目目标
创建一个简单、实用的 IntelliJ IDEA 插件，实现与 Claude Code CLI 的无缝集成，支持双模式通信（终端模式和IDE模式）。

## 核心原则
- **简单优先**：功能直观，操作简单
- **用户体验**：减少用户操作步骤
- **可靠性**：避免复杂的技术实现，优先稳定性
- **实用性**：解决用户真实需求
- **双模式支持**：同时支持终端模式和IDE模式的灵活切换

## 系统架构概览

架构更新（实现勘误）：
- 通信层采用 `ClaudeCodeServer`（WebSocket 服务端）+ `~/.claude/ide/*.lock` 连接发现；CLI 作为客户端通过 `/ide` 读取锁文件并连接。
- 遵循 MCP 初始化流程：`initialize` -> `notifications/initialized`（连接状态计为 initialized）；有效连接 = authenticated + initialized。
- 消息发送统一为 JSON‑RPC 2.0 通知 `at_mentioned`，参数 `params.filePath` 采用 `@相对路径#L行号或起止行`。

```
┌──────────────────────────────────────────────────────────────────┐
│                    IntelliJ IDEA 插件                          │
├────────────────────────────────────────────────────────────────┤
│  右键菜单操作  │  工具窗口面板  │  快捷键支持  │  设置管理     │
│  SendToClaudeAction │ ClaudeToolWindow │ Ctrl+Alt+C │ Settings │
├────────────────────────────────────────────────────────────────┤
│                    核心服务层                                    │
│  ┌─────────────┐  ┌──────────────┐  ┌─────────────────────┐  │
│  │消息格式化服务 │  │  通信调度器   │  │   状态管理服务      │  │
│  │MessageFormatter│ │ClaudeCodeService│ │   StateManager     │  │
│  └─────────────┘  └──────────────┘  └─────────────────────┘  │
└────────────────────────────────────────────────────────────────┘
                          │
                          ▼
┌──────────────────────────────────────────────────────────────────┐
│                    通信层                                        │
│                                                                 │
│  ┌──────────────────┐              ┌──────────────────────┐   │
│  │   终端模式        │              │     IDE模式          │   │
│  │  TerminalHelper  │              │ ClaudeWebSocketClient │   │
│  │                  │              │                      │   │
│  │  发送到IntelliJ   │              │  连接到WebSocket     │   │
│  │  Terminal窗口    │              │  /ide接口通信        │   │
│  └──────────────────┘              └──────────────────────┘   │
└────────────────────────────────────────────────────────────────┘
                          │
                          ▼
┌──────────────────────────────────────────────────────────────────┐
│                Claude Code CLI                                  │
│  ┌──────────────────┐              ┌──────────────────────┐   │
│  │   终端接口        │              │    /ide接口          │   │
│  │                  │              │                      │   │
│  │  接收标准输入     │              │  WebSocket服务器     │   │
│  │  @文件路径格式    │              │  认证和会话管理      │   │
│  └──────────────────┘              └──────────────────────┘   │
└──────────────────────────────────────────────────────────────────┘
```

## 数据流设计

### 用户操作流程
```
用户操作 → 插件处理 → 通信模式选择 → Claude Code CLI → 响应处理
    │          │           │              │              │
    ▼          ▼           ▼              ▼              ▼
 右键菜单   消息格式化   终端模式/IDE模式   处理请求      显示结果
 选择代码   文件路径     TerminalHelper   AI分析        用户界面
 快捷键     行号范围     WebSocket       生成响应      状态更新
```

### 双模式数据流
（更新）下列为当前实现的数据流；后续旧版示意仅作历史参考。

#### 终端模式（CLI 模式）数据流（更新）
```
用户操作 → SendToClaudeAction → MessageFormatter → ClaudeCodeServer → CLI
          选中代码/文件          生成 @相对路径#L行号       以 at_mentioned 通知经 WebSocket 发送
          获取项目上下文        规范化路径/语言            CLI/TUI 显示接收的文件引用
```

#### IDE模式数据流（更新）
```
用户操作 → SendToClaudeAction → MessageFormatter → ClaudeCodeServer
          选中代码/文件          生成 @相对路径#L行号/JSON  WebSocket 发送到已连接的 CLI
          获取项目上下文        附加上下文/时间戳         实时响应/状态同步
```
术语更新：终端模式 = CLI 模式（经 WebSocket 发送 at_mentioned 通知）；IDE 模式 = IDE 内面板/WebSocket 集成。

#### 终端模式数据流
```
用户操作 → SendToClaudeAction → MessageFormatter → TerminalHelper
    │                              │                      │
    ▼                              ▼                      ▼
选中代码/文件                    格式化为@路径:行号        发送到IntelliJ CLAUDE CODE 终端
获取文件上下文                   添加代码片段              执行命令字符串
    │                              │                      │
    ▼                              ▼                      ▼
文件路径解析                     标准Claude格式           用户在终端看到结果
```

#### IDE模式数据流  
```
用户操作 → SendToClaudeAction → MessageFormatter → ClaudeCodeService
    │                              │                      │
    ▼                              ▼                      ▼
选中代码/文件                    格式化为结构化消息       WebSocket发送
获取项目上下文                   包含元数据和上下文        连接/ide接口
    │                              │                      │
    ▼                              ▼                      ▼
智能上下文分析                   JSON格式消息              实时响应处理
```

## 主要功能

### 1. 右键菜单集成
**目标**：在编辑器右键菜单中添加"发送到Claude Code"

**实现方案**：
- 智能检测选中内容或当前文件
- 根据用户设置选择通信模式（终端/IDE）
- 格式化为对应模式的标准格式
- 提供实时状态反馈

**消息格式标准**：
```
# 终端模式格式
# 无选中内容
@src/main/java/Main.java

# 有选中内容  
@src/main/java/Main.java#L10-15
public class Main {
    public static void main(String[] args) {
        System.out.println("Hello World");
    }
}

# IDE模式格式（JSON结构）
{
  "type": "code_analysis",
  "file": {
    "path": "src/main/java/Main.java",
    "language": "java",
    "project_root": "/path/to/project"
  },
  "selection": {
    "lines": "10-15",
    "code": "public class Main {...}"
  },
  "context": {
    "timestamp": "2025-01-15T10:30:00Z",
    "ide": "IntelliJ IDEA"
  }
}
```

### 2. 双模式通信机制

#### 终端模式（Terminal Mode）
**特点**：简单直接，用户完全可见的交互过程

**工作原理**：
- 获取IntelliJ内置Terminal的活跃会话
- 直接发送格式化命令到终端
- 用户在终端中看到完整的交互过程
- 适合学习和调试场景

**技术实现**：
```kotlin
object TerminalHelper {
    fun sendToActiveTerminal(project: Project, message: String): TerminalResult {
        // 1. 检查终端可用性
        val availability = checkTerminalAvailability(project)
        
        // 2. 获取活跃终端widget
        val activeTerminal = findActiveTerminal(terminalView)
        
        // 3. 发送消息（支持多种方式）
        return sendMessageToTerminal(activeTerminal, message)
    }
}
```

#### IDE模式（IDE Integration Mode）
**特点**：后台处理，集成度高，支持高级功能

**工作原理**：
- 通过WebSocket连接Claude Code的/ide接口
- 发送结构化消息（JSON格式）
- 在插件面板中显示响应
- 支持实时状态同步和高级功能

**连接发现机制**：
```kotlin
private suspend fun connectToExistingClaude() {
    val claudeDir = File(System.getProperty("user.home"), ".claude")
    val ideDir = File(claudeDir, "ide")
    
    // 扫描配置文件，获取认证token和端口信息
    ideDir.listFiles()?.forEach { configFile ->
        val config = gson.fromJson(configFile.readText(), JsonObject::class.java)
        if (config.has("authToken")) {
            connectWebSocket(findAvailablePort(), config.get("authToken").asString)
        }
    }
}
```

#### 真实可用的 /ide 集成协议（修正）
- 插件作为 WebSocket 服务端在 `localhost:{port}` 监听（无 URL 路径后缀）。
- 插件在 `%USERPROFILE%/.claude/ide/` 写 `{port}.lock` 文件，供 CLI 发现 IDE 与项目路径。
- CLI 在 Claude Code TUI 中键入 `/ide` 后，会读取上述 lock 文件并连接 `ws://localhost:{port}`。

lock 文件示例：
```json
{
  "workspaceFolders": [
    "/mnt/d/Users/you/project/example",
    "D:/Users/you/project/example"
  ],
  "pid": 12345,
  "ideName": "IntelliJ IDEA",
  "transport": "ws",
  "runningInWindows": true,
  "authToken": "<random-64b-base64>",
  "host": "localhost",
  "port": 55335,
  "timestamp": 1737090000000,
  "version": "1.0.0"
}
```

补充（更新）：
当前实现采用 JSON‑RPC 2.0 通知发送 at‑mention 引用：
```javascript
{
  "jsonrpc": "2.0",
  "method": "at_mentioned",
  "params": {
    "filePath": "@src/main/java/Example.java#L10-15",
    "timestamp": 1737090000000
  }
}
```
注意：`workspaceFolders` 同时包含 WSL 风格路径（`/mnt/...`）与 Windows 路径（`D:/...`），确保不同壳环境（WSL / PowerShell / CMD）下都能匹配当前 CWD。

WebSocket 最小交互约定：
（更新）IDE 向 CLI 发送通知使用 JSON‑RPC 2.0：method="at_mentioned"，params.filePath="@相对路径#L行号或起止行"，附 params.timestamp。
- 连接时带 `Authorization: Bearer <authToken>` 或 `X-Auth-Token: <authToken>` 头；若缺省，插件也会兼容放行，并在首条消息完成认证。
- IDE → CLI 发送消息使用：`{"type":"message","content":"...","timestamp":...}`。

### 3. 智能工具面板 (Tool Window)
**功能增强**：
- 实时连接状态监控
- 双模式切换和配置
- 交互式聊天界面（IDE模式）
- 详细的诊断和故障排除

**界面设计升级**：
```
┌─ Claude Code ─────────────────────────────────────────────────────────┐
│ 状态: ● 已连接 (WebSocket) | 模式: [终端模式 ▼]      │
│ ──────────────────────────────────────────────────────────────────────  │
│ [验证连接] [设置] [Claude终端] [检查IDE连接] [重置]   │
│ ──────────────────────────────────────────────────────────────────────  │
│                                                       │
│  IDE模式聊天区域 ↓                                   │
│ ┌───────────────────────────────────────────────────┐ │
│ │ 你: 分析这个函数的时间复杂度                       │ │
│ │                                                   │ │
│ │ Claude: 这个函数使用了嵌套循环，时间复杂度是O(n²)  │ │
│ │ 建议优化...                                       │ │
│ │                                                   │ │
│ │ ── 系统诊断 ──                                    │ │
│ │ ✓ Claude Code 可执行文件正常                       │ │
│ │ ✓ 终端插件可用                                     │ │
│ │ ✓ 找到Claude IDE配置目录                           │ │
│ │ WebSocket状态: 已连接到ws://localhost:55335       │ │
│ └───────────────────────────────────────────────────┘ │
│                                                       │
│ 消息输入: [                                    ] [发送]│
└───────────────────────────────────────────────────────┘
```

### 4. 智能配置管理
**核心设置项**：
```kotlin
@State(name = "ClaudePluginSettings", storages = [Storage("claude-plugin.xml")])
class ClaudePluginSettings {
    var claudePath: String = "claude"                    // Claude命令路径
    var defaultMode: String = "terminal"                 // 默认模式: terminal/panel  
    var autoConnect: Boolean = false                     // 启动时自动连接
    var terminalTimeout: Int = 30                        // 终端操作超时(秒)
    var webSocketPort: Int = 55335                       // WebSocket默认端口
    var enableSmartContext: Boolean = true               // 智能上下文分析
    var maxMessageHistory: Int = 100                     // 消息历史保留数量
}
```

说明：实际运行时使用动态端口范围 55335–55400 自动选择；`webSocketPort` 为保留/高级覆盖项。

**高级功能**：
- 自动检测Claude Code安装路径
- 智能端口发现和连接重试
- 用户偏好的持久化存储
- 导入/导出配置功能

## Claude Code CLI 通信规范

### /ide 接口技术规范

#### WebSocket连接协议
```javascript
// 连接地址
ws://localhost:{port}

// 认证消息格式
{
  "type": "auth",
  "token": "从~/.claude/ide配置文件获取的authToken"
}

// 插件注册
{
  "type": "register", 
  "name": "IntelliJ Claude Plugin",
  "version": "1.0.0",
  "capabilities": ["file_context", "code_analysis", "real_time_chat"]
}
```

#### 标准消息格式（已过时）
```javascript
// 发送到Claude的消息
{
  // deprecated example removed
  "id": "unique-request-id",
  "content": {
    "text": "用户的问题或指令",
    "context": {
      "file": {
        "path": "src/main/java/Example.java",
        "language": "java",
        "encoding": "utf-8"
      },
      "selection": {
        "start": {"line": 10, "column": 0},
        "end": {"line": 15, "column": 20},
        "code": "选中的代码内容"
      },
      "project": {
        "root": "/path/to/project",
        "name": "MyProject",
        "language": "java"
      }
    }
  }
}

// Claude的响应
{
  "type": "response",
  "id": "unique-request-id", 
  "content": {
    "text": "Claude的回复内容",
    "suggestions": [
      {
        "type": "code_edit",
        "description": "优化建议",
        "changes": [...]
      }
    ]
  },
  "status": "success"
}
```

#### 错误处理协议
```javascript
// 错误响应格式
{
  "type": "error",
  "id": "request-id",
  "error": {
    "code": "INVALID_TOKEN",
    "message": "认证token无效或已过期",
    "details": "请重新启动Claude Code并重新连接"
  }
}
```

### 终端模式消息格式规范

#### 标准文件引用格式
```bash
# 基本文件引用
@src/main/java/Example.java

# 带行号范围的文件引用
@src/main/java/Example.java#L10-15

# 带单行引用
@src/main/java/Example.java#L23

# 相对路径处理规则
- 始终使用项目根目录的相对路径
- 使用正斜杠(/)作为路径分隔符
- 避免使用绝对路径以保持可移植性
```

#### 代码片段传递格式
```bash
# 完整格式示例
@src/main/java/Example.java#L10-15

public class Example {
    public void processData() {
        // 处理逻辑
    }
}
```

## 错误处理和用户反馈

### 终端模式错误处理
```kotlin
enum class TerminalAvailability {
    READY,              // 终端可用，有活跃会话
    NO_PLUGIN,          // 终端插件不存在
    NOT_AVAILABLE,      // 终端插件不可用
    NO_ACTIVE_SESSION,  // 没有活跃的终端会话
    ERROR               // 检查过程出错
}

sealed class TerminalResult {
    object SUCCESS : TerminalResult()
    object NO_TERMINAL_PLUGIN : TerminalResult()
    object NO_ACTIVE_TERMINAL : TerminalResult()
    data class ERROR(val message: String) : TerminalResult()
}
```

### IDE模式错误处理和重连机制
```kotlin
// 历史设计：以下客户端示例仅作参考；当前实现采用服务端 ClaudeCodeServer + MCP 初始化 + JSON‑RPC 通知。
class ClaudeWebSocketClient {
    private var reconnectAttempts = 0
    private val maxReconnectAttempts = 3
    private val reconnectDelay = 5000L // 5秒
    
    override fun onError(ex: Exception?) {
        logger.error("WebSocket连接错误", ex)
        if (reconnectAttempts < maxReconnectAttempts) {
            scheduleReconnect()
        } else {
            notifyConnectionFailed()
        }
    }
    
    private fun scheduleReconnect() {
        Timer().schedule(reconnectDelay) {
            reconnectAttempts++
            reconnect()
        }
    }
}
```

### 用户友好的错误提示
```kotlin
object ErrorMessageHelper {
    fun getHelpfulErrorMessage(error: Throwable): String {
        return when {
            error.message?.contains("connection", true) == true ->
                "无法连接到Claude Code。请确保：\n" +
                "1. Claude Code正在运行\n" +
                "2. 已选择'Select IDE'并选择IntelliJ IDEA\n" +
                "3. 网络连接正常"
                
            error.message?.contains("timeout", true) == true ->
                "连接超时。Claude Code可能正在处理请求，请稍后重试。"
                
            error.message?.contains("auth", true) == true ->
                "认证失败。请重启Claude Code并重新建立连接。"
                
            else -> "操作失败：${error.message}\n请查看插件日志了解详细信息。"
        }
    }
}
```

## 技术架构

### 核心类设计

#### 1. 统一的消息处理入口
```kotlin
class SendToClaudeAction : AnAction("发送到Claude Code") {
    override fun actionPerformed(e: AnActionEvent) {
        val context = extractContext(e)
        val settings = ClaudePluginSettings.getInstance()
        
        when (settings.defaultMode) {
            "terminal" -> handleTerminalMode(context)
            "panel" -> handlePanelMode(context) 
        }
    }
    
    private fun extractContext(e: AnActionEvent): MessageContext {
        return MessageContext(
            project = e.project!!,
            file = e.getData(CommonDataKeys.VIRTUAL_FILE),
            selectedText = e.getData(CommonDataKeys.EDITOR)?.selectionModel?.selectedText,
            editor = e.getData(CommonDataKeys.EDITOR)
        )
    }
}
```

#### 2. 智能消息格式化器
```kotlin
object MessageFormatter {
    fun formatForTerminal(context: MessageContext): String {
        val relativePath = getRelativePath(context.project, context.file)
        
        return when {
            context.selectedText != null -> {
                val lineRange = getLineRange(context.editor, context.selectedText)
                "@$relativePath:$lineRange\n\n${context.selectedText}"
            }
            context.file != null -> "@$relativePath"
            else -> throw IllegalArgumentException("没有可发送的内容")
        }
    }
    
    fun formatForIDE(context: MessageContext): JsonObject {
        return JsonObject().apply {
            addProperty("type", "code_analysis")
            add("file", createFileInfo(context))
            add("selection", createSelectionInfo(context))
            add("context", createContextInfo(context))
        }
    }
}
```

#### 3. 增强的终端助手
```kotlin
object TerminalHelper {
    private val logger = Logger.getInstance(TerminalHelper::class.java)
    
    fun sendToActiveTerminal(project: Project, message: String): TerminalResult {
        return try {
            val availability = checkTerminalAvailability(project)
            if (availability != TerminalAvailability.READY) {
                return TerminalResult.ERROR(availability.getHelpMessage())
            }
            
            val activeTerminal = findActiveTerminal(project)
                ?: return TerminalResult.NO_ACTIVE_TERMINAL
                
            sendMessageToTerminal(activeTerminal, message)
            TerminalResult.SUCCESS
            
        } catch (e: Exception) {
            logger.error("发送到终端失败", e)
            TerminalResult.ERROR(ErrorMessageHelper.getHelpfulErrorMessage(e))
        }
    }
    
    private fun sendMessageToTerminal(terminal: ShellTerminalWidget, message: String) {
        // 支持多种发送方式，提高成功率
        val methods = listOf(
            { terminal.executeCommand(message.replace("\n", " ").trim()) },
            { terminal.terminalStarter?.sendString("$message\n") }
        )
        
        var lastException: Exception? = null
        for (method in methods) {
            try {
                method()
                logger.info("消息发送成功")
                return
            } catch (e: Exception) {
                lastException = e
                logger.warn("发送方法失败，尝试下一种方法", e)
            }
        }
        
        throw lastException ?: RuntimeException("所有发送方法都失败")
    }
}
```

#### 4. 可靠的WebSocket客户端
```kotlin
// 历史设计：以下客户端示例仅作参考；当前实现采用服务端 ClaudeCodeServer + MCP 初始化 + JSON‑RPC 通知。
class ClaudeWebSocketClient(
    serverUri: URI, 
    private val authToken: String
) : WebSocketClient(serverUri) {
    
    private val heartbeatInterval = 30000L // 30秒心跳
    private val messageQueue = ConcurrentLinkedQueue<PendingMessage>()
    private var heartbeatTimer: Timer? = null
    
    override fun onOpen(handshake: ServerHandshake?) {
        logger.info("WebSocket连接建立成功")
        authenticate()
        startHeartbeat()
        flushMessageQueue()
    }
    
    private fun authenticate() {
        val authMessage = JsonObject().apply {
            addProperty("type", "auth")
            addProperty("token", authToken)
        }
        send(authMessage.toString())
    }
    
    private fun startHeartbeat() {
        heartbeatTimer = Timer().apply {
            scheduleAtFixedRate(heartbeatInterval, heartbeatInterval) {
                if (isOpen) {
                    ping("heartbeat".toByteArray())
                }
            }
        }
    }
    
    fun sendToClaude(message: String): Boolean {
        val claudeMessage = JsonObject().apply {
            addProperty("type", "message") 
            addProperty("id", UUID.randomUUID().toString())
            addProperty("content", message)
        }
        
        return if (isConnectedToClaude()) {
            try {
                send(claudeMessage.toString())
                true
            } catch (e: Exception) {
                logger.error("发送消息失败", e)
                messageQueue.offer(PendingMessage(claudeMessage.toString()))
                false
            }
        } else {
            messageQueue.offer(PendingMessage(claudeMessage.toString()))
            false
        }
    }
}
```

## 实现阶段规划

### Phase 1: 基础功能稳定化 (第1-2周)
**目标**: 修复现有问题，确保基本功能可靠

**任务清单**:
1. **修复终端交互问题**
   - 重构`TerminalHelper`的终端发现逻辑
   - 改进消息发送的可靠性（多种发送方式）
   - 完善错误处理和用户提示

2. **优化消息格式化**
   - 确保路径格式化的准确性（正斜杠，相对路径）
   - 正确处理行号范围计算
   - 支持各种文件类型的语言识别

3. **改进用户反馈**
   - 实现详细的状态显示
   - 提供清晰的错误信息和解决方案
   - 添加操作成功/失败的即时反馈

4. **基础测试验证**
   - 手动测试所有基本功能场景
   - 验证不同文件类型的处理
   - 确保在各种终端状态下的稳定性

**验收标准**:
- ✅ 右键菜单在所有上下文中正确显示
- ✅ 终端模式能可靠发送消息到活跃终端
- ✅ 消息格式符合Claude Code规范  
- ✅ 用户能理解所有错误信息并知道如何解决
- ✅ 不会创建不必要的新终端标签页

### Phase 2: IDE模式优化和用户体验提升 (第3-4周) 
**目标**: 完善IDE模式，提供流畅的用户体验

**任务清单**:
1. **WebSocket连接优化**
   - 实现稳定的连接发现机制
   - 添加自动重连和心跳机制  
   - 完善认证流程和错误处理

2. **工具窗口增强**  
   - 重设计更直观的用户界面
   - 添加实时状态监控和诊断
   - 实现模式切换的无缝体验
   - 添加交互式聊天功能（IDE模式）

3. **智能上下文分析**
   - 分析项目结构，提供更丰富的上下文信息
   - 智能选择相关文件和依赖
   - 优化大型项目的性能表现

4. **配置管理完善**
   - 自动检测Claude Code安装
   - 提供图形化设置界面
   - 导入/导出配置功能

**验收标准**:
- ✅ WebSocket连接稳定，支持断线重连
- ✅ 工具窗口提供清晰的状态信息和诊断
- ✅ 用户可以轻松在两种模式间切换
- ✅ IDE模式提供丰富的交互功能
- ✅ 设置界面直观易用

### Phase 3: 高级功能和集成优化 (第5-6周)
**目标**: 添加高级功能，实现深度IDE集成

**任务清单**:
1. **智能代码建议集成**
   - 将Claude的建议集成到IDE的代码提示中
   - 实现代码修改的可视化预览
   - 支持批量应用建议

2. **项目级别的上下文理解**
   - 分析整个项目结构
   - 理解模块间的依赖关系
   - 提供架构级别的建议

3. **协作功能**
   - 支持多用户会话
   - 分享代码分析结果
   - 团队设置同步

4. **性能优化和监控**
   - 监控插件性能影响
   - 优化内存使用
   - 实现异步处理机制

**验收标准**:
- ✅ 代码建议可直接应用到编辑器
- ✅ 支持项目级别的复杂分析
- ✅ 插件对IDE性能影响最小
- ✅ 提供高级协作功能

## 测试策略

### 手动测试场景

#### 基础功能测试
1. **右键菜单测试**
   - [ ] 在Java文件中选中代码 → 右键 → 发送到Claude Code  
   - [ ] 在文件中无选中 → 右键 → 发送到Claude Code
   - [ ] 在项目视图中右键文件 → 发送到Claude Code
   - [ ] 在不同文件类型中测试（.kt, .js, .py等）

2. **终端交互测试**  
   - [ ] 有活跃终端时发送消息
   - [ ] 无终端时发送消息（应提示打开终端）
   - [ ] 多个终端时发送消息（应发送到活跃终端）
   - [ ] 终端插件禁用时的处理

3. **IDE模式测试**
   - [ ] WebSocket连接建立
   - [ ] 消息发送和响应接收
   - [ ] 连接中断时的重连机制
   - [ ] 认证失败时的处理

#### 错误场景测试
1. **环境问题**
   - [ ] Claude Code未安装
   - [ ] Claude Code未启动
   - [ ] 没有打开项目
   - [ ] 项目路径包含特殊字符

2. **网络连接问题**
   - [ ] WebSocket连接失败  
   - [ ] 连接中断恢复
   - [ ] 端口冲突处理

3. **权限和兼容性**
   - [ ] 不同操作系统的兼容性（Windows, macOS, Linux）
   - [ ] 不同IntelliJ版本的兼容性
   - [ ] 终端插件版本兼容性

### 自动化测试规划

#### 单元测试
```kotlin
class MessageFormatterTest {
    @Test
    fun `should format terminal message correctly for selected code`() {
        val context = createMockContext(
            file = mockFile("src/Test.java"),
            selectedText = "public class Test {}"
        )
        
        val result = MessageFormatter.formatForTerminal(context)
        
        assertThat(result).startsWith("@src/Test.java:")
        assertThat(result).contains("public class Test {}")
    }
}

class TerminalHelperTest {
    @Test 
    fun `should return NO_ACTIVE_TERMINAL when no terminal session exists`() {
        val mockProject = createMockProject()
        whenever(mockTerminalView.activeTerminalWidget).thenReturn(null)
        
        val result = TerminalHelper.sendToActiveTerminal(mockProject, "test message")
        
        assertThat(result).isInstanceOf(TerminalResult.NO_ACTIVE_TERMINAL::class.java)
    }
}
```

#### 集成测试
```kotlin
class ClaudeCodeIntegrationTest {
    @Test
    fun `should successfully send and receive message in IDE mode`() = runBlocking {
        val service = ClaudeCodeService()
        val mockWebSocket = createMockWebSocket()
        
        service.webSocketClient = mockWebSocket
        val response = service.sendMessage("test message")
        
        verify(mockWebSocket).send(contains("test message"))
        assertThat(response).isNotNull()
    }
}
```

### 性能测试

#### 响应时间监控
- 消息格式化时间 < 50ms
- 终端发送时间 < 100ms  
- WebSocket连接建立时间 < 2s
- 界面响应时间 < 200ms

#### 内存使用监控
- 插件静态内存使用 < 50MB
- 大文件处理内存增长 < 100MB
- WebSocket连接内存开销 < 10MB

### 验收标准

#### 功能验收
- ✅ 所有预定功能按设计规范正常工作
- ✅ 双模式切换流畅无问题
- ✅ 错误处理完善，用户能理解并解决问题
- ✅ 消息格式完全符合Claude Code CLI规范
- ✅ 支持所有主流文件类型和项目结构

#### 性能验收  
- ✅ 插件启动时间 < 3秒
- ✅ 内存使用合理，无明显泄露
- ✅ 大型项目中响应及时
- ✅ 不影响IntelliJ IDEA正常性能

#### 用户体验验收
- ✅ 界面直观易用，符合IntelliJ设计规范
- ✅ 错误信息清晰有用
- ✅ 操作流程简单高效  
- ✅ 新用户能快速上手使用

## 未来发展路线图

### 短期目标 (3个月内)
- 发布稳定的1.0版本
- 支持主流编程语言和项目类型
- 建立用户反馈收集机制
- 完善文档和使用指南

### 中期目标 (6个月内) 
- 添加代码重构建议功能
- 集成到IntelliJ的代码检查系统
- 支持自定义提示模板
- 提供企业级配置管理

### 长期目标 (1年内)
- 支持其他JetBrains IDE（PyCharm, WebStorm等）
- 开发VSCode版本
- 集成CI/CD流水线支持
- 提供云服务集成

---

**文档版本**: v2.0
**最后更新**: 2025-01-15
**维护者**: Claude Code Team

**备注**: 这个设计文档将作为插件开发的核心指导文档，确保我们构建的是一个真正实用、稳定、用户友好的开发工具。
