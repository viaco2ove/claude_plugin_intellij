# Claude Code IntelliJ 插件设计方案

## 项目目标
创建一个简单、实用的 IntelliJ IDEA 插件，实现与 Claude Code CLI 的无缝集成，支持代码发送和可选的工具调用功能。

## 核心原则
- **简单优先**：功能直观，操作简单
- **用户体验**：减少用户操作步骤
- **可靠性**：避免复杂的技术实现，优先稳定性
- **实用性**：解决用户真实需求
- **模块化设计**：核心功能独立，增强功能可选

## 系统架构概览

### 核心功能：发送到Claude Code
```
┌──────────────────────────────────────────────────────────────────┐
│                    IntelliJ IDEA 插件                          │
├────────────────────────────────────────────────────────────────┤
│  右键菜单操作  │  工具窗口面板  │  快捷键支持  │  设置管理     │
│  SendToClaudeAction │ ClaudeToolWindow │ Ctrl+Alt+C │ Settings │
├────────────────────────────────────────────────────────────────┤
│                    核心服务层                                    │
│  ┌─────────────┐  ┌──────────────┐  ┌─────────────────────┐  │
│  │消息格式化服务 │  │ WebSocket服务器│  │   状态管理服务      │  │
│  │MessageFormatter│ │ClaudeCodeServer│ │   StateManager     │  │
│  └─────────────┘  └──────────────┘  └─────────────────────┘  │
└────────────────────────────────────────────────────────────────┘
                          │
                          ▼
┌──────────────────────────────────────────────────────────────────┐
│                    通信层                                        │
│                                                                 │
│  ┌──────────────────────────────────────────────────────────┐   │
│  │              WebSocket服务端                             │   │
│  │            ClaudeCodeServer                             │   │
│  │                                                        │   │
│  │  • 端口监听（55335-55400）                              │   │
│  │  • 连接发现（.claude/ide/*.lock）                       │   │
│  │  • 消息传输（JSON-RPC 2.0）                            │   │
│  └──────────────────────────────────────────────────────────┘   │
└──────────────────────────────────────────────────────────────────┘
                          │
                          ▼
┌──────────────────────────────────────────────────────────────────┐
│                Claude Code CLI                                  │
│  ┌──────────────────────────────────────────────────────────┐   │
│  │               WebSocket客户端                            │   │
│  │                                                        │   │
│  │  • 扫描连接文件（.claude/ide/*.lock）                    │   │
│  │  • 建立WebSocket连接                                   │   │
│  │  • 接收文件引用（@path#L行号）                          │   │
│  └──────────────────────────────────────────────────────────┘   │
└──────────────────────────────────────────────────────────────────┘
```

### 可选功能：MCP工具支持
```
┌──────────────────────────────────────────────────────────────────┐
│                   MCP工具模块（可选）                            │
├────────────────────────────────────────────────────────────────┤
│  mcp/services/  │  mcp/tools/    │  工具注册     │  工具执行    │
│  MCPService     │  ToolManager   │  addTools()  │  handleXXX() │
├────────────────────────────────────────────────────────────────┤
│  ┌─────────────┐ ┌─────────────┐ ┌─────────────┐ ┌─────────────┐│
│  │ DiffTools   │ │ FileTools   │ │ EditorTools │ │DiagnosticTools││
│  │差异对比工具  │ │文件操作工具  │ │编辑器工具    │ │诊断工具      ││
│  └─────────────┘ └─────────────┘ └─────────────┘ └─────────────┘│
└────────────────────────────────────────────────────────────────┘
                          ↑
                    Claude调用工具
                 （openDiff, openFile等）
```

## 数据流设计

### 1. 核心发送功能数据流
```
用户操作 → SendToClaudeAction → MessageFormatter → ClaudeCodeServer → Claude CLI
    │            │                  │                 │               │
    ▼            ▼                  ▼                 ▼               ▼
选择代码      提取上下文          格式化消息         WebSocket发送    显示文件引用
右键菜单      文件路径/行号      @相对路径#L行号     JSON-RPC通知     Claude分析
快捷键        项目相对路径        消息封装           网络传输         用户交互
```

### 2. MCP工具调用数据流（可选）
```
Claude请求 → ClaudeCodeServer → MCP路由 → 具体工具 → IDE操作 → 响应结果
    │            │              │        │         │         │
    ▼            ▼              ▼        ▼         ▼         ▼
工具调用      协议解析        工具分发    执行操作   IDE API   返回状态
openDiff     JSON-RPC解析    DiffTools   打开对比   DiffAPI   成功/失败
openFile     参数提取        FileTools   打开文件   EditorAPI 文件句柄
```

## 核心组件设计

### 1. SendToClaudeAction - 发送功能入口
```kotlin
// 核心职责：
// 1. 提取用户选择的代码/文件
// 2. 检查Claude CLI连接状态
// 3. 格式化消息内容
// 4. 发送到Claude CLI

class SendToClaudeAction : AnAction {
    fun actionPerformed(e: AnActionEvent) {
        val context = extractContext(e)
        val connectionStatus = checkCLIConnection()
        if (connectionStatus.isConnected) {
            val message = formatMessage(context)
            sendToClaudeCLI(message)
        }
    }
}
```

### 2. ClaudeCodeServer - WebSocket服务器
```kotlin
// 核心职责：
// 1. 启动WebSocket服务器
// 2. 管理客户端连接
// 3. 处理连接发现
// 4. 消息传输

class ClaudeCodeServer {
    fun startServer()           // 启动服务器
    fun createConnectionFile()  // 创建.lock文件
    fun sendMessageToClaudeCode() // 发送消息
    fun handleMCPMessage()      // 处理MCP请求（可选）
}
```

lock文件是示例：55335.lock 的内容如下
[samp_lock_55335.lock](samp_lock_55335.lock)

### 3. MessageFormatter - 消息格式化
```kotlin
// 核心职责：
// 1. 生成标准的文件引用格式
// 2. 处理路径转换
// 3. 封装JSON-RPC消息

object MessageFormatter {
    fun formatForCLI(context: MessageContext): String {
        // 生成 @相对路径#L行号 格式
    }
    
    fun createJSONRPCNotification(filePath: String): JsonObject {
        // 封装标准JSON-RPC 2.0通知
    }
}
```

### 4. MCP模块架构（可选功能）
```kotlin
// mcp/services/MCPService.kt
@Service
class MCPService {
    fun start()     // 启动MCP服务
    fun addTools()  // 注册工具
}

// mcp/tools/ToolManager.kt
class ToolManager {
    fun addTools(project, mcpServer) {
        DiffTools.addTools(project, mcpServer, mcpService)
        FileTools.addTools(project, mcpServer)
        // ...
    }
}
```

## 消息协议设计

### 1. 发送消息格式
```json
{
  "jsonrpc": "2.0",
  "method": "at_mentioned",
  "params": {
    "filePath": "@src/main/kotlin/Example.kt#L10-20",
    "timestamp": 1234567890
  }
}
```

### 2. MCP工具调用格式（可选）
```json
{
  "jsonrpc": "2.0",
  "method": "tools/call",
  "id": "call_123",
  "params": {
    "name": "openDiff",
    "arguments": {
      "leftPath": "/path/to/original.kt",
      "rightPath": "/path/to/modified.kt",
      "title": "Code Changes"
    }
  }
}
```

## 连接发现机制

### 1. 连接配置文件
```json
// ~/.claude/ide/{port}.lock
{
  "workspaceFolders": [
    "/mnt/d/project/path",
    "D:/project/path"
  ],
  "pid": 12345,
  "ideName": "IntelliJ IDEA",
  "transport": "ws",
  "runningInWindows": true,
  "authToken": "...",
  "host": "localhost",
  "port": 55335,
  "timestamp": 1234567890,
  "version": "1.0.0"
}
```

### 2. 路径匹配机制
- **Windows路径**: `D:/Users/project`
- **WSL路径**: `/mnt/d/Users/project`
- **自动转换**: 同时提供两种格式确保兼容性

## 设置和配置

### 1. 插件设置
```kotlin
class ClaudePluginSettings {
    var defaultMode: String = "terminal"  // 默认使用发送模式
    var enableMCPTools: Boolean = false   // MCP工具可选启用
    var autoStartServer: Boolean = true   // 自动启动WebSocket服务器
}
```

### 2. 工具窗口
- 显示连接状态
- 提供手动连接测试
- 显示MCP工具状态（如果启用）

## 错误处理策略

### 1. 连接错误
- WebSocket服务器启动失败
- 端口占用问题
- Claude CLI连接超时

### 2. 发送错误
- 消息格式化失败
- 网络传输错误
- CLI未响应

### 3. MCP工具错误（可选）
- 工具调用失败
- 参数验证错误
- IDE操作异常

## 性能优化

### 1. 连接管理
- 连接池管理
- 自动重连机制
- 超时处理

### 2. 消息传输
- 异步发送
- 消息队列
- 批量处理

## 测试策略

### 1. 单元测试
- 消息格式化测试
- 路径转换测试
- 连接状态检查测试

### 2. 集成测试
- WebSocket连接测试
- Claude CLI集成测试
- 跨平台兼容性测试

## 部署和维护

### 1. 版本兼容性
- Claude CLI版本兼容
- IntelliJ版本支持
- MCP协议版本

### 2. 日志和调试
- 详细的连接日志
- 消息传输跟踪
- 错误信息收集

## 关键设计决策

### 1. 功能独立性
**发送功能**（核心）：
- 不依赖MCP协议
- 仅需WebSocket连接
- 用户主要使用场景

**MCP工具**（增强）：
- 可选启用
- 扩展IDE能力
- 高级用户功能

### 2. 架构分层
- **用户界面层**: 右键菜单、工具窗口
- **业务逻辑层**: 消息处理、连接管理
- **通信层**: WebSocket服务器
- **增强功能层**: MCP工具模块

### 3. 向后兼容
- 支持传统认证方式
- 兼容MCP协议标准
- 适配不同CLI版本

这个设计确保了插件的核心发送功能简单可靠，同时为高级用户提供了可选的MCP工具增强功能，实现了功能分层和模块化的设计目标。