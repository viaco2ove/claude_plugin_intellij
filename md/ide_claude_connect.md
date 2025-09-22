# Claude Code与IntelliJ插件连接指南

## 概述

Claude Code IntelliJ插件提供两个独立的功能：
1. **发送到Claude Code** - 将IDE中的代码/文件发送给Claude分析（核心功能）
2. **MCP工具支持** - 允许Claude通过工具调用操作IDE（可选增强功能）

**重要说明**：发送功能完全独立于MCP，即使禁用MCP工具，发送功能依然正常工作。

## 1. 核心发送功能架构

### 1.1 功能原理
```
用户右键"发送到Claude Code" → SendToClaudeAction → ClaudeCodeServer → WebSocket → Claude CLI
```

### 1.2 技术实现
- **WebSocket服务器**：插件在IDE中启动WebSocket服务端（端口55335-55400）
- **连接发现**：在`~/.claude/ide/`创建`.lock`文件供CLI发现
- **消息传输**：通过WebSocket发送格式化的文件引用（如`@相对路径#L行号`）

### 1.3 与MCP的关系
- **发送功能**：IDE → Claude（单向，不依赖MCP）
- **MCP工具**：Claude → IDE（双向，可选功能）

## 2. 连接建立流程

### 2.1 插件启动
```bash
# 启动测试IDE
.\gradlew.bat runIde
```

插件自动：
1. 启动WebSocket服务器
2. 创建连接配置文件`~/.claude/ide/{port}.lock`
3. 等待Claude CLI连接

### 2.2 Claude CLI连接
```bash
# 在项目目录中
cd /path/to/your/project
claude-code
/ide
```

连接过程：
1. CLI扫描`.claude/ide/`目录的`.lock`文件
2. 匹配当前工作目录与插件的`workspaceFolders`
3. 建立WebSocket连接
4. 完成认证/初始化握手

### 2.3 连接状态
- **connected**: WebSocket连接已建立
- **authenticated**: 通过认证令牌验证（传统方式）
- **initialized**: 完成MCP初始化（推荐方式）

**任一状态都可以接收发送的代码/文件**。

## 3. 发送功能使用

### 3.1 基本使用
1. 在IDE中打开代码文件
2. 选中代码片段（可选）
3. 右键 → "发送到Claude Code"
4. Claude CLI会收到格式化的文件引用

### 3.2 消息格式
- **选中代码**: `@src/Example.kt#L10-20`
- **整个文件**: `@src/Example.kt`
- **消息协议**: JSON-RPC 2.0 通知格式

### 3.3 实际传输内容
```json
{
  "jsonrpc": "2.0",
  "method": "at_mentioned",
  "params": {
    "filePath": "@src/main/kotlin/App.kt#L10-15",
    "timestamp": 1234567890
  }
}
```

## 4. MCP工具功能（可选）

### 4.1 MCP工具概述
MCP（Model Context Protocol）工具允许Claude主动调用IDE功能：
- 打开文件
- 查看差异对比
- 获取诊断信息
- 格式化代码等

### 4.2 MCP工具架构
```
src/main/kotlin/com/anthropic/code/plugin/claude_plugin/mcp/
├── services/
│   └── MCPService.kt          # MCP服务管理
└── tools/
    ├── ToolManager.kt         # 工具管理器
    ├── DiffTools.kt          # 差异对比工具
    ├── FileTools.kt          # 文件操作工具
    ├── EditorTools.kt        # 编辑器工具
    └── DiagnosticTools.kt    # 诊断工具
```

### 4.3 MCP初始化
如果需要MCP工具支持：
1. 插件启动MCP服务
2. Claude CLI通过`initialize`请求注册工具
3. 后续Claude可调用工具执行IDE操作

## 5. 连接配置文件

### 5.1 .lock文件位置
- **目录**: `~/.claude/ide/`（Windows: `C:\Users\{用户}\.claude\ide\`）
- **命名**: `{端口号}.lock` 或 `{端口号}_{索引}.lock`
lock文件是示例：55335.lock 的内容如下
[samp_lock_55335.lock](samp_lock_55335.lock)
### 5.2 配置文件格式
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
  "authToken": "认证令牌...",
  "host": "localhost",
  "port": 55335,
  "timestamp": 1234567890,
  "version": "1.0.0"
}
```

### 5.3 路径兼容性
同时提供Windows格式（`D:/...`）和WSL格式（`/mnt/d/...`）路径，确保不同终端环境都能正确匹配。

## 6. 故障排查

### 6.1 "CLI未连接"错误
**原因**：WebSocket连接未建立或状态检查失败

**解决步骤**：
1. 检查WebSocket服务器状态（Claude Code工具窗口）
2. 确认`.lock`文件存在：`dir C:\Users\{用户}\.claude\ide\`
3. 验证工作目录匹配：CLI的cwd应与IDE项目路径一致
4. 重新连接：在Claude CLI中使用`/ide`命令

### 6.2 连接立即断开
**原因**：协议不兼容或认证失败

**解决步骤**：
1. 检查IDE日志中的详细错误信息
2. 确认没有端口冲突
3. 清理旧的`.lock`文件并重启IDE
4. 确保Claude CLI版本兼容

### 6.3 发送失败
**原因**：连接状态检查逻辑问题

**解决步骤**：
1. 验证连接状态：应为"initialized"或"authenticated"
2. 检查WebSocket连接是否仍然活跃
3. 尝试重新发送或重新连接

## 7. 开发调试

### 7.1 日志查看
- **IDE日志**: 查看WebSocket服务器和连接详情
- **Claude CLI日志**: 查看连接和消息接收情况

### 7.2 连接测试
使用Claude Code工具窗口的内置测试功能验证连接状态。

### 7.3 手动清理
如果遇到连接问题：
```bash
# 清理旧的连接文件
rm C:\Users\{用户}\.claude\ide\*.lock
# 重启IDE和Claude CLI
```

## 8. 核心要点总结

1. **发送功能独立**：不依赖MCP，只需WebSocket连接
2. **MCP是增强功能**：提供Claude→IDE的工具调用能力
3. **连接文件是关键**：确保`.lock`文件正确创建和匹配
4. **路径匹配重要**：CLI工作目录必须与IDE项目路径一致
5. **多种连接状态**：authenticated和initialized都是有效状态

这个架构确保了Claude Code CLI与IntelliJ插件的稳定集成，同时保持了功能的模块化和可扩展性。