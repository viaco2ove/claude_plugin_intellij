调试阶段:
runIde
进入了 D:\Users\viaco\idea\plugin\test 项目

终端进入claude code 后
/ide
╭───────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────────╮
│                                                                                                                                                               │
│  Select IDE                                                                                                                                                   │
│  Connect to an IDE for integrated development features.                                                                                                       │
│                                                                                                                                                               │
│  No available IDEs detected. Please install the plugin and restart your IDE:                                                                                  │
│  https://docs.anthropic.com/s/claude-code-jetbrains                                                                                                           │
│                                                                                                                                                               │
│  Found 2 other running IDE(s). However, their workspace/project directories do not match the current cwd.                                                     │
│                                                                                                                                                               │
│     • IntelliJ IDEA: /mnt/d/Users/viaco/idea/tcc/tcc-rcmedia                                                                                                  │
│     • IntelliJ IDEA: /mnt/d/Users/viaco/idea/plugin/claude_plugin                   

### 1.这个 /ide 是如何工作的？
怎样才能连接上ide的当前工作目录？
Claude Code /ide 命令工作原理

🔍 检测机制

Claude Code的/ide命令通过以下方式检测可用的IDE：

1. 插件检测: 检查运行中的IDE是否安装了Claude Code插件
2. 工作目录匹配: 比较当前终端工作目录(cwd)与IDE项目目录
3. WebSocket连接: 通过插件建立的WebSocket服务进行通信


📝 检查步骤

1. 确认插件安装:
   Settings → Plugins → 搜索 "Claude Code"
2. 检查WebSocket服务:
   IDE日志中查找: "Claude Code plugin started on port..."
3. 验证项目路径:
   pwd  # 查看当前目录


🔍 插件连接原理

Claude Code插件在IDE中：
1. 启动WebSocket服务器（通常在随机端口）
2. 在指定位置创建连接信息文件
3. Claude Code CLI读取这些文件来发现可用的IDE
4. 建立连接进行双向通信

如果仍然无法连接，请检查IDE控制台是否有Claude Code插件的错误信息。

首先调试阶段是单插件形式启动的。没有Claude Code[BETA] 这个插件.
然后WebSocket 方式应该是没有连接上。

然后WebSocket 方式应该是没有连接上。

🔍 根本问题发现

架构错误: 您的插件之前实现的是WebSocket客户端架构，试图连接到Claude Code，但Claude Code CLI期望连接到IDE插件作为WebSocket服务端。

✅ 已实施的完整解决方案

1. 重构WebSocket架构

- 新建: ClaudeCodeServer.kt - 正确的WebSocket服务端实现
- 监听端口: 55335-55400范围内自动查找可用端口
- 协议支持: 心跳、命令执行、项目信息查询等Claude Code标准协议

2. 连接发现机制

- 配置文件: 自动在 ~/.claude/connections/ 创建连接配置
- 项目路径: 正确映射当前IDE项目路径
- 进程管理: 包含PID、时间戳等连接元数据

3. 集成启动流程

- 自动启动: 插件加载时自动启动WebSocket服务器
- 状态显示: 在Claude工具窗口显示服务器状态和连接信息
- 错误处理: 完整的异常处理和日志记录

4. 修复了相关问题

- ✅ 终端widget创建的API兼容性问题
- ✅ ActionUpdateThread线程违规问题
- ✅ 异步处理超时和卡死问题
- ✅ WebSocket服务端架构重构

🚀 使用步骤

1. 重新启动测试IDE:
   .\gradlew.bat runIde
2. 检查服务器状态:
   - 打开Claude工具窗口
   - 应看到"WebSocket服务器运行在端口 XXXXX"
3. 目录对齐测试:
   cd D:\Users\viaco\idea\plugin\test                                                                                                                                               
   claude-code
   /ide

🎯 预期结果

现在Claude Code的/ide命令应该能够：
- ✅ 自动发现运行中的IntelliJ IDEA实例
- ✅ 正确匹配项目目录路径
- ✅ 成功建立WebSocket双向连接
- ✅ 显示IDE可用而不是"No available IDEs detected"

插件会自动创建连接配置文件，格式如：
.claude\ide 里的.lock文件
如 .claude\ide\61401.lock     
`
{"workspaceFolders":["/mnt/d/Users/viaco/idea/plugin/claude_plugin"],"pid":33744,"ideName":"IntelliJ                                                                             
IDEA","transport":"ws","runningInWindows":true,"authToken":"0ghNY18voSracERYb0YJNicqlrF5_CtJZpK_mJREnixr8ZwK-ktuk5Q2cLaIvVuixUa2b4C5KUznQCuW5SK-OA"}
`

这个架构修复解决了您遇到的核心问题，现在Claude Code CLI应该能够正确检测和连接到您的IDE实例。

## Claude Code插件与CLI通信架构分析

### 1. 通信架构概述

基于对Claude Code官方插件的反编译分析，通信架构包含以下核心组件：

#### 1.1 WebSocket服务端架构
- **ClaudeCodeServer**: 插件内的WebSocket服务器
- **端口范围**: 55335-55400，自动查找可用端口
- **认证机制**: 基于随机生成的64字节Base64令牌
- **连接发现**: 在 `~/.claude/ide/` 目录创建.lock配置文件

#### 1.2 MCP工具系统
- **MCPToolManager**: 模拟官方插件的MCP工具支持
- **支持的工具**:
  - `ide__openFile`: 打开文件
  - `ide__openFilesInEditor`: 批量打开文件
  - `ide__closeTab`: 关闭标签页
  - `ide__getDiagnostics`: 获取诊断信息
  - `ide__reformatFile`: 格式化文件
  - `ide__getOpenedFiles`: 获取已打开文件列表
  - `ide__openDiff`: 打开差异查看器

### 2. 发送文件和代码片段的实现

#### 2.1 SendToClaudeAction功能
```kotlin
// 核心实现：通过WebSocket直接发送到已连接的Claude Code CLI
val success = server.sendMessageToClaudeCode(message)
```

#### 2.2 消息格式化
- **选中代码**: 包含文件路径、行号范围、语言类型、代码内容
- **整个文件**: 仅提供文件相对路径
- **格式示例**:
```
文件 `src/main/kotlin/Example.kt` 第 10-20 行:

```kotlin
fun example() {
    println("Hello World")
}
```

#### 2.3 路径转换机制
- **Windows路径**: `D:/project/file.kt`
- **WSL兼容格式**: `/mnt/d/project/file.kt`
- **自动转换**: 同时在连接文件中提供两种格式以提升匹配成功率

### 3. 消息协议定义

#### 3.1 认证消息
```json
{
  "type": "auth",
  "token": "认证令牌"
}
```

#### 3.2 心跳消息
```json
{
  "type": "ping"
}
```

#### 3.3 MCP工具调用
```json
{
  "type": "mcp_tool_call",
  "tool": "ide__openFile",
  "args": {
    "path": "/path/to/file.kt",
    "line": 10,
    "column": 5
  },
  "call_id": "unique_call_id"
}
```

#### 3.4 发送消息到CLI
```json
{
  "type": "message",
  "content": "消息内容",
  "timestamp": 1234567890
}
```

### 4. 连接配置文件格式

#### 4.1 .lock文件结构
```json
{
  "workspaceFolders": [
    "/mnt/d/Users/viaco/idea/plugin/claude_plugin",
    "D:/Users/viaco/idea/plugin/claude_plugin"
  ],
  "pid": 33744,
  "ideName": "IntelliJ IDEA",
  "transport": "ws",
  "runningInWindows": true,
  "authToken": "认证令牌",
  "host": "localhost",
  "port": 55335,
  "timestamp": 1234567890,
  "version": "1.0.0"
}
```

#### 4.2 文件位置
- **目录**: `~/.claude/ide/`
- **命名**: `{端口号}.lock` 或 `{端口号}_{索引}.lock`
- **清理机制**: 插件停止时自动清理，检测孤儿进程

### 5. 与Claude Code CLI的集成流程

#### 5.1 连接建立
1. IDE启动时自动启动WebSocket服务器
2. 在指定目录创建连接配置文件
3. Claude Code CLI通过 `/ide` 命令扫描配置文件
4. 建立WebSocket连接并进行认证
5. 开始双向通信

#### 5.2 文件发送流程
1. 用户选择代码或文件
2. 触发SendToClaudeAction
3. 检查CLI连接状态
4. 格式化消息内容
5. 通过WebSocket发送到CLI
6. 显示发送结果

### 6. 调试和测试

#### 6.1 测试命令
```bash
# 启动测试环境
.\gradlew.bat runIde

# 检查连接文件
dir C:\Users\viaco\.claude\ide\

# 启动Claude Code CLI
claude-code
/ide
```

#### 6.2 状态检查
- **工具窗口**: Claude Code面板显示连接状态
- **日志**: IDE日志包含详细的连接和消息传输信息
- **连接测试**: 内置WebSocket连接测试功能

### 7. 已实现的增强功能

#### 7.1 相比原始插件的改进
- ✅ 更完善的错误处理和用户反馈
- ✅ 支持多项目工作空间
- ✅ 增强的路径匹配机制（Windows/WSL兼容）
- ✅ MCP工具系统集成
- ✅ 实时连接状态监控
- ✅ 详细的调试和诊断工具

#### 7.2 新增MCP工具功能
- 文件操作：打开、关闭、批量操作
- 编辑器集成：诊断信息、格式化
- 项目管理：获取已打开文件、差异查看

这个架构确保了与Claude Code CLI的完全兼容，同时提供了更丰富的IDE集成功能。

####   主要协议：

1. ✅ 标准MCP协议格式：
   - 使用 jsonrpc: "2.0" 标准
   - 正确的 method、params、id 结构
   - 标准错误码（-32600, -32601, -32602, -32603）
2. ✅ MCP初始化流程：
   - initialize 方法处理
   - 返回协议版本和能力声明
   - 正确的服务器信息
3. ✅ 认证处理改进：
   - 不在连接时立即发送欢迎消息
   - 等待客户端发起MCP初始化
   - 支持多种认证方式
4. ✅ 工具调用协议：
   - tools/call 和 tools/list 方法
   - 标准的参数格式：params.name 和 params.arguments                                                                                                                               
   - JSON-RPC响应格式
5. ✅ 错误处理：
   - 标准MCP错误响应格式
   - 适当的错误码分类

这些改动应该解决连接立即断开的问题，因为现在我们的实现更接近Claude Code CLI期望的标准MCP协议格式。CLI不会因为收到意外的消息格式而断开连接。

