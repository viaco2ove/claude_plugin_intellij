# Claude Code 消息处理和发送

## 分析官方插件消息处理机制

### 从日志分析的消息流程

根据 `build\idea-sandbox\IC-2025.1\log\idea.log` 的分析：

```
1089-1093: 收到 initialize 消息
1094-1097: 收到 notifications/initialized 消息  
1098-1101: 收到 ide_connected 消息
1102-1105: 收到 tools/list 消息 - ❌ 当前插件缺失处理
1106-1109: 收到 resources/list 消息
1110-1117: 收到 tools/call closeAllDiffTabs - ❌ 当前插件缺失工具
1118-1131: 收到 tools/call getDiagnostics - ✅ 当前插件支持
```

### 1. MCP 初始化序列

#### 1.1 initialize 请求
**客户端 → 服务端**
```json
{
  "method": "initialize",
  "params": {
    "protocolVersion": "2025-06-18",
    "capabilities": {
      "roots": {}
    },
    "clientInfo": {
      "name": "claude-code",
      "version": "1.0.96"
    }
  },
  "jsonrpc": "2.0",
  "id": 0
}
```

**服务端 → 客户端**
```json
{
  "jsonrpc": "2.0",
  "id": 0,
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

#### 1.2 notifications/initialized 通知
**客户端 → 服务端**
```json
{
  "method": "notifications/initialized",
  "jsonrpc": "2.0"
}
```
> 这是一个通知，不需要响应

#### 1.3 ide_connected 通知
**客户端 → 服务端**
```json
{
  "method": "ide_connected",
  "params": {
    "pid": 56212
  },
  "jsonrpc": "2.0"
}
```
> 这是一个通知，不需要响应

### 2. 工具发现和调用

#### 2.1 tools/list 请求 ❌ 缺失
**客户端 → 服务端**
```json
{
  "method": "tools/list",
  "jsonrpc": "2.0",
  "id": 1
}
```

**服务端 → 客户端** (期望的响应格式)
```json
{
  "jsonrpc": "2.0",
  "id": 1,
  "result": {
    "tools": [
      {
        "name": "openFile",
        "description": "Opens the specified file in the IDE",
        "inputSchema": {
          "type": "object",
          "properties": {
            "filePath": {"type": "string"},
            "preview": {"type": "boolean"},
            "startText": {"type": "string"},
            "endText": {"type": "string"},
            "selectToEndOfLine": {"type": "boolean"},
            "makeFrontmost": {"type": "boolean"}
          },
          "required": ["filePath"]
        }
      },
      {
        "name": "close_tab",
        "description": "Closes a tab in the IDE",
        "inputSchema": {
          "type": "object",
          "properties": {
            "filePath": {"type": "string"}
          },
          "required": ["filePath"]
        }
      },
      {
        "name": "closeAllDiffTabs",
        "description": "Closes all diff tabs in the IDE",
        "inputSchema": {
          "type": "object",
          "properties": {}
        }
      },
      {
        "name": "open_files",
        "description": "Opens multiple files in the IDE",
        "inputSchema": {
          "type": "object",
          "properties": {
            "filePaths": {
              "type": "array",
              "items": {"type": "string"}
            }
          },
          "required": ["filePaths"]
        }
      },
      {
        "name": "get_all_opened_file_paths",
        "description": "Gets all opened file paths",
        "inputSchema": {
          "type": "object",
          "properties": {}
        }
      },
      {
        "name": "reformat_file",
        "description": "Reformats the specified file",
        "inputSchema": {
          "type": "object",
          "properties": {
            "filePath": {"type": "string"}
          },
          "required": ["filePath"]
        }
      },
      {
        "name": "getDiagnostics",
        "description": "Gets diagnostic information",
        "inputSchema": {
          "type": "object",
          "properties": {
            "uri": {"type": "string"}
          }
        }
      },
      {
        "name": "openDiff",
        "description": "Opens a diff view",
        "inputSchema": {
          "type": "object",
          "properties": {
            "filePath": {"type": "string"},
            "originalContent": {"type": "string"},
            "modifiedContent": {"type": "string"},
            "tabName": {"type": "string"}
          },
          "required": ["filePath", "originalContent", "modifiedContent"]
        }
      }
    ]
  }
}
```

#### 2.2 resources/list 请求 ✅ 已实现
**客户端 → 服务端**
```json
{
  "method": "resources/list",
  "jsonrpc": "2.0",
  "id": 2
}
```

**服务端 → 客户端**
```json
{
  "jsonrpc": "2.0",
  "id": 2,
  "result": {
    "resources": []
  }
}
```

#### 2.3 tools/call 请求 ✅ 部分实现
**客户端 → 服务端**
```json
{
  "method": "tools/call",
  "params": {
    "name": "closeAllDiffTabs",
    "arguments": {}
  },
  "jsonrpc": "2.0",
  "id": 3
}
```

**服务端 → 客户端** (成功响应)
```json
{
  "jsonrpc": "2.0",
  "id": 3,
  "result": {
    "content": [
      {
        "type": "text",
        "text": "All diff tabs closed successfully"
      }
    ]
  }
}
```

**服务端 → 客户端** (错误响应)
```json
{
  "jsonrpc": "2.0",
  "id": 3,
  "error": {
    "code": -32601,
    "message": "Unknown tool: closeAllDiffTabs"
  }
}
```

### 3. 当前插件实现状态

#### 3.1 已实现的工具
- ✅ `openFile` - 打开文件
- ✅ `close_tab` - 关闭标签页
- ✅ `open_files` - 打开多个文件
- ✅ `get_all_opened_file_paths` - 获取所有打开的文件路径
- ✅ `reformat_file` - 格式化文件
- ✅ `getDiagnostics` - 获取诊断信息
- ✅ `openDiff` - 打开差异视图

#### 3.2 缺失的功能
- ❌ `tools/list` 处理逻辑
- ❌ `closeAllDiffTabs` 工具

### 4. 需要添加的代码

#### 4.1 在 ClaudeCodeServer.kt 添加 tools/list 处理

```kotlin
"tools/list" -> {
    // MCP工具列表
    handleToolsList(conn, message)
}
```

#### 4.2 实现 handleToolsList 方法

```kotlin
private fun handleToolsList(conn: WebSocket, message: JsonObject) {
    try {
        val messageId = message.get("id")?.asString ?: "0"
        
        val tools = JsonArray().apply {
            // openFile
            add(JsonObject().apply {
                addProperty("name", "openFile")
                addProperty("description", "Opens the specified file in the IDE")
                add("inputSchema", JsonObject().apply {
                    addProperty("type", "object")
                    add("properties", JsonObject().apply {
                        add("filePath", JsonObject().apply { addProperty("type", "string") })
                        add("preview", JsonObject().apply { addProperty("type", "boolean") })
                        add("startText", JsonObject().apply { addProperty("type", "string") })
                        add("endText", JsonObject().apply { addProperty("type", "string") })
                        add("selectToEndOfLine", JsonObject().apply { addProperty("type", "boolean") })
                        add("makeFrontmost", JsonObject().apply { addProperty("type", "boolean") })
                    })
                    add("required", JsonArray().apply { add("filePath") })
                })
            })
            
            // close_tab
            add(JsonObject().apply {
                addProperty("name", "close_tab")
                addProperty("description", "Closes a tab in the IDE")
                add("inputSchema", JsonObject().apply {
                    addProperty("type", "object")
                    add("properties", JsonObject().apply {
                        add("filePath", JsonObject().apply { addProperty("type", "string") })
                    })
                    add("required", JsonArray().apply { add("filePath") })
                })
            })
            
            // closeAllDiffTabs
            add(JsonObject().apply {
                addProperty("name", "closeAllDiffTabs")
                addProperty("description", "Closes all diff tabs in the IDE")
                add("inputSchema", JsonObject().apply {
                    addProperty("type", "object")
                    add("properties", JsonObject())
                })
            })
            
            // 其他工具...
        }

        val response = JsonObject().apply {
            addProperty("jsonrpc", "2.0")
            addProperty("id", messageId)
            add("result", JsonObject().apply {
                add("tools", tools)
            })
        }

        if (conn.isOpen) {
            conn.send(gson.toJson(response))
            logger.info("已发送工具列表响应")
        }

    } catch (e: Exception) {
        logger.error("处理工具列表请求失败", e)
        val messageId = message.get("id")?.asString ?: "0"
        sendMCPError(conn, messageId, -32603, "Failed to get tools list: ${e.message}")
    }
}
```

#### 4.3 实现 closeAllDiffTabs 工具

```kotlin
// 在 handleToolCall 中添加
"closeAllDiffTabs" -> {
    logger.info("准备调用handleCloseAllDiffTabsCall")
    handleCloseAllDiffTabsCall(currentProject)
}
```

```kotlin
private suspend fun handleCloseAllDiffTabsCall(project: Project): JsonObject {
    return try {
        val result = DiffTools.handleCloseAllDiffTabs(project)
        gson.fromJson(result.toString(), JsonObject::class.java)
    } catch (e: Exception) {
        logger.error("closeAllDiffTabs工具调用失败", e)
        JsonObject().apply {
            addProperty("error", e.message)
        }
    }
}
```

### 5. 官方插件架构对比

#### 5.1 官方插件使用 MCP SDK
```java
// ToolManager.java
public final void addTools(@NotNull final Project project, @NotNull final Server mcpServer) {
    DiffTools.INSTANCE.addTools(project, mcpServer, this.mcpService);
    FileTools.INSTANCE.addTools(project, mcpServer);
    EditorTools.INSTANCE.addTools(project, mcpServer);
    DiagnosticTools.INSTANCE.addTools(project, mcpServer, this.mcpService);
}

// FileTools.java  
mcpServer.addTool("openFile", "Opens the specified file in the IDE", 
    ToolModelsKt.argsClassToToolInputSchema(...), handler);
```

#### 5.2 我们的插件手动实现 MCP 协议
```kotlin
// ClaudeCodeServer.kt
when (method) {
    "tools/list" -> handleToolsList(conn, message)
    "tools/call" -> handleToolCall(conn, message)
    // ...
}
```

### 6. 错误响应格式

```json
{
  "jsonrpc": "2.0",
  "id": "request_id",
  "error": {
    "code": -32601,
    "message": "Method not found: tools/list"
  }
}
```

常见错误代码：
- `-32700`: Parse error
- `-32600`: Invalid Request  
- `-32601`: Method not found
- `-32602`: Invalid params
- `-32603`: Internal error

### 7. 消息处理流程图

```
Claude Code CLI
       ↓
   WebSocket连接
       ↓
ClaudeCodeServer.onMessage()
       ↓
handleClaudeMessage()
       ↓
   解析method字段
       ↓
┌─────────────────┐
│  switch(method) │
├─────────────────┤
│ initialize      │ → handleMCPInitialize()
│ tools/list      │ → handleToolsList() ❌ 缺失
│ tools/call      │ → handleToolCall()
│ resources/list  │ → handleResourcesList()
│ notifications/* │ → handle*Notification()
└─────────────────┘
       ↓
   发送JSON响应
       ↓
   Claude Code CLI
```

### 8. 下一步工作

1. ✅ 添加 `tools/list` 处理逻辑到 `ClaudeCodeServer.kt`
2. ✅ 实现 `handleToolsList()` 方法  
3. ✅ 实现 `closeAllDiffTabs` 工具
4. ✅ 测试完整的消息流程
5. ✅ 更新工具列表响应格式