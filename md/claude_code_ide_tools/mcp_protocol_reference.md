# MCP 协议参考文档

基于 Claude Code 官方插件的 Model Context Protocol (MCP) 实现详细说明。

## 协议概述

Claude Code 插件使用 MCP 协议通过 WebSocket 连接实现 IDE 与 Claude CLI 之间的通信。

### 基本信息
- **协议版本**: 2024-11-05
- **传输层**: WebSocket
- **消息格式**: JSON-RPC 2.0
- **端口范围**: 55335-55400
- **认证方式**: Token-based

## 连接流程

### 1. 连接建立
```
客户端 → 服务器: WebSocket 连接请求
服务器 → 客户端: 握手确认
```

### 2. MCP 协议初始化
```json
{
  "jsonrpc": "2.0",
  "id": "1", 
  "method": "initialize",
  "params": {
    "protocolVersion": "2024-11-05",
    "capabilities": {}
  }
}
```

**响应**:
```json
{
  "jsonrpc": "2.0",
  "id": "1",
  "result": {
    "protocolVersion": "2024-11-05",
    "capabilities": {
      "tools": {},
      "resources": {}
    },
    "serverInfo": {
      "name": "IntelliJ IDEA Claude Code Plugin",
      "version": "1.0.0"
    }
  }
}
```

### 3. 初始化完成通知
```json
{
  "jsonrpc": "2.0",
  "method": "notifications/initialized"
}
```

## 认证机制

### Header 认证
```
Authorization: Bearer <auth_token>
```
或
```
X-Auth-Token: <auth_token>
```

### 消息认证
```json
{
  "jsonrpc": "2.0",
  "id": "auth",
  "method": "authenticate", 
  "params": {
    "token": "<auth_token>"
  }
}
```

## 工具调用协议

### 基本格式
```json
{
  "jsonrpc": "2.0",
  "id": "<unique_id>",
  "method": "tools/call",
  "params": {
    "name": "<tool_name>",
    "arguments": {
      // 工具特定参数
    }
  }
}
```

### 成功响应
```json
{
  "jsonrpc": "2.0", 
  "id": "<request_id>",
  "result": {
    // 工具执行结果
  }
}
```

### 错误响应
```json
{
  "jsonrpc": "2.0",
  "id": "<request_id>",
  "error": {
    "code": -32603,
    "message": "Tool execution failed",
    "data": {
      "details": "具体错误信息"
    }
  }
}
```

## 可用工具详细说明

### 文件操作工具

#### openFile
**描述**: 在 IDE 中打开指定文件
```json
{
  "name": "openFile",
  "arguments": {
    "filePath": "/absolute/path/to/file.java",
    "preview": false,
    "startText": "optional_start_marker",
    "endText": "optional_end_marker", 
    "selectToEndOfLine": false,
    "makeFrontmost": true
  }
}
```

**参数说明**:
- `filePath`: String (必需) - 文件绝对路径
- `preview`: Boolean (可选) - 预览模式打开
- `startText`: String (可选) - 开始文本定位
- `endText`: String (可选) - 结束文本定位
- `selectToEndOfLine`: Boolean (可选) - 选择到行末
- `makeFrontmost`: Boolean (可选) - 置于最前

**返回值**:
```json
{
  "success": true,
  "message": "File opened successfully"
}
```

#### close_tab
**描述**: 关闭 IDE 中的标签页
```json
{
  "name": "close_tab",
  "arguments": {
    "filePath": "/absolute/path/to/file.java"
  }
}
```

#### open_files
**描述**: 批量打开多个文件
```json
{
  "name": "open_files", 
  "arguments": {
    "filePaths": [
      "/path/to/file1.java",
      "/path/to/file2.kt"
    ]
  }
}
```

**返回值**:
```json
{
  "openedFiles": [
    "/path/to/file1.java"
  ],
  "failedFiles": [
    "/path/to/nonexistent.java"
  ]
}
```

#### get_all_opened_file_paths
**描述**: 获取当前打开的文件列表
```json
{
  "name": "get_all_opened_file_paths",
  "arguments": {}
}
```

**返回值**:
```json
{
  "openedFiles": [
    "/path/to/file1.java",
    "/path/to/file2.kt",
    "/path/to/file3.xml"
  ]
}
```

### 编辑器工具

#### reformat_file
**描述**: 格式化指定文件
```json
{
  "name": "reformat_file",
  "arguments": {
    "filePath": "/absolute/path/to/file.java"
  }
}
```

### 差异比较工具

#### openDiff
**描述**: 打开差异比较窗口

**标准 MCP 格式**:
```json
{
  "name": "openDiff",
  "arguments": {
    "filePath": "/path/to/file.java",
    "originalContent": "原始内容",
    "modifiedContent": "修改后内容", 
    "tabName": "可选的标签名"
  }
}
```

**Claude CLI 兼容格式**:
```json
{
  "name": "openDiff",
  "arguments": {
    "old_file_path": "/path/to/file.java",
    "new_file_contents": "新的文件内容",
    "tab_name": "差异比较标签"
  }
}
```

### 诊断工具

#### getDiagnostics
**描述**: 获取诊断信息
```json
{
  "name": "getDiagnostics",
  "arguments": {
    "uri": "file:///path/to/file.java"  // 可选
  }
}
```

**返回值**:
```json
{
  "diagnostics": [
    {
      "uri": "file:///path/to/file.java",
      "range": {
        "start": {"line": 10, "character": 5},
        "end": {"line": 10, "character": 15}
      },
      "severity": 1,  // 1=Error, 2=Warning, 3=Information, 4=Hint
      "message": "语法错误描述",
      "source": "javac"
    }
  ]
}
```

## 通知消息

### at_mentioned
**描述**: 文件被 @mention 时发送
```json
{
  "jsonrpc": "2.0",
  "method": "at_mentioned",
  "params": {
    "filePath": "/path/to/mentioned/file.java",
    "timestamp": 1640995200000
  }
}
```

### ide_connected
**描述**: IDE 连接通知
```json
{
  "jsonrpc": "2.0",
  "method": "ide_connected", 
  "params": {
    "pid": 12345
  }
}
```

### selection_changed
**描述**: 编辑器选择变更通知
```json
{
  "jsonrpc": "2.0",
  "method": "selection_changed",
  "params": {
    "filePath": "/path/to/file.java",
    "selection": {
      "start": {"line": 5, "character": 10},
      "end": {"line": 7, "character": 20}
    }
  }
}
```

## 错误代码

### 标准 JSON-RPC 错误
- `-32700`: Parse error - 无效 JSON
- `-32600`: Invalid Request - JSON-RPC 请求无效
- `-32601`: Method not found - 方法不存在
- `-32602`: Invalid params - 无效参数
- `-32603`: Internal error - 内部错误

### 插件特定错误
- `-32604`: Authentication failed - 认证失败
- `-32605`: Project not found - 项目未找到
- `-32606`: File not found - 文件不存在
- `-32607`: Permission denied - 权限被拒绝

## 心跳机制

### Ping/Pong
```json
// 客户端发送
{
  "jsonrpc": "2.0",
  "id": "ping",
  "method": "ping"
}

// 服务器响应
{
  "jsonrpc": "2.0", 
  "id": "ping",
  "result": "pong"
}
```

## 连接状态管理

### 状态转换
```
连接建立 → "connected"
认证成功 → "authenticated" 
MCP初始化 → "initialized"
```

### 状态检查
服务器维护每个连接的状态，只有处于有效状态的连接才能执行工具调用。

## 锁文件格式

### 文件位置
```
~/.claude/ide/{port}_{hash}.lock
```

### 文件内容
```json
{
  "port": 55335,
  "authToken": "base64_encoded_token",
  "projectPath": "/path/to/project",
  "projectName": "MyProject", 
  "ideVersion": "IntelliJ IDEA 2025.1",
  "timestamp": 1640995200000
}
```

## 最佳实践

### 客户端实现建议
1. **连接重试**: 实现指数退避重连机制
2. **心跳检测**: 定期发送 ping 消息
3. **错误处理**: 适当处理所有错误代码
4. **状态管理**: 维护连接状态和工具调用队列

### 服务器实现要点
1. **并发处理**: 支持多个客户端同时连接
2. **资源清理**: 连接断开时清理相关资源
3. **安全验证**: 严格验证所有输入参数
4. **性能优化**: 大文件操作的异步处理

## 扩展机制

### 自定义工具注册
```kotlin
mcpServer.addTool(
    name = "customTool",
    description = "自定义工具描述", 
    inputSchema = toolInputSchema,
    handler = { args -> 
        // 工具实现逻辑
        JsonObject()
    }
)
```

### 自定义通知
```kotlin
// 发送自定义通知
val notification = JsonObject().apply {
    addProperty("jsonrpc", "2.0")
    addProperty("method", "custom_notification")
    add("params", customParams)
}
connection.send(gson.toJson(notification))
```

这个 MCP 协议参考文档提供了完整的协议实现细节，可以帮助开发者理解和使用 Claude Code 插件的 MCP 接口。