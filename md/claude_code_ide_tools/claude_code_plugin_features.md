# Claude Code IDE Plugin 功能分析

基于反编译的官方 Claude Code JetBrains 插件 (版本 0.1.11-beta) 的完整功能分析。

#### 分析官方插件的mcp工具
[claude-code-jetbrains-plugin-0.1.11-beta.jar](../.res/claude-code-jetbrains-plugin-0.1.11-beta.jar)
[decompiled_source](../decompiled_source)
[jar1](../decompiled_jars/class/jar1)


## 核心架构

### MCP (Model Context Protocol) 工具
Claude Code 插件基于 MCP 协议实现，通过 WebSocket 连接提供 IDE 集成功能。

## 主要功能模块

### 1. 文件操作工具 (FileTools)

#### openFile
- **功能**: 在 IDE 中打开指定文件
- **参数**:
  - `filePath`: String (必需) - 文件的绝对路径
  - `preview`: Boolean (可选, 默认 false) - 是否以预览模式打开
  - `startText`: String (可选) - 开始文本位置标记
  - `endText`: String (可选) - 结束文本位置标记  
  - `selectToEndOfLine`: Boolean (可选, 默认 false) - 是否选择到行末
  - `makeFrontmost`: Boolean (可选, 默认 false) - 是否置于最前

#### close_tab
- **功能**: 关闭 IDE 中的标签页
- **描述**: "Closes a tab in the IDE, given either the tab_name used in openDiff or the absolute file path."
- **参数**: 
  - `filePath` 或 `tab_name`: 要关闭的文件路径或标签名

#### open_files
- **功能**: 批量打开多个文件
- **描述**: "Opens the specified files in the IDE using their absolute file paths. When auto-accept is enabled, you should ensure all the edited files are opened in the IDE if they are not already opened."
- **参数**:
  - `filePaths`: List<String> - 要打开的文件路径列表
- **返回**: 成功打开的文件路径列表（JSON 格式）

#### get_all_opened_file_paths
- **功能**: 获取当前打开的所有文件路径
- **描述**: "Gets a list of the absolute file paths that are currently open (usually as tabs) in the IDE. Returns a list of absolute file paths separated by newline symbol."
- **参数**: 无
- **返回**: 当前打开文件的绝对路径列表

### 2. 编辑器工具 (EditorTools)

#### reformat_file
- **功能**: 格式化指定文件
- **描述**: "Reformats the specified file (entire file) in the IDE given an absolute file path."
- **参数**:
  - `filePath`: String (必需) - 要格式化的文件绝对路径

### 3. 差异比较工具 (DiffTools)

#### openDiff
- **功能**: 在 IDE 中打开差异比较窗口
- **描述**: "Opens a diff in the IDE"
- **参数**:
  - `filePath`: String - 文件路径
  - `originalContent`: String - 原始内容
  - `modifiedContent`: String - 修改后的内容
  - `tabName`: String (可选) - 标签名称

### 4. 诊断工具 (DiagnosticTools)

#### getDiagnostics
- **功能**: 获取诊断信息
- **描述**: "Gets diagnostic info."
- **参数**:
  - `uri`: String (可选) - 文件 URI

### 5. 操作 Actions

#### SendToClaudeAction
- **功能**: 发送选中内容到 Claude
- **触发条件**: 
  - 项目必须存在
  - MCP 服务正在运行且有可用的服务器连接
- **行为**:
  - 如果终端窗口激活：聚焦到编辑器
  - 否则：发送 at-mention 通知并打开/聚焦 Claude 终端

#### OpenClaudeInTerminalAction
- **功能**: 在终端中打开 Claude Code CLI

### 6. 通知系统 (Notifications)

#### AtMentionedNotification
- **功能**: 处理 @mention 通知
- **参数**:
  - `filePath`: String - 被提及的文件路径
  - `timestamp`: Long - 时间戳

#### IdeConnectedNotification
- **功能**: IDE 连接通知
- **参数**:
  - `pid`: Long - 进程 ID

#### SelectionChangedNotification
- **功能**: 选择变更通知

### 7. 服务组件

#### MCPService
- **功能**: MCP 协议服务管理器
- **职责**:
  - 管理 WebSocket 服务器
  - 处理 MCP 工具注册
  - 管理连接状态
  - 处理认证

#### LockFileUtil
- **功能**: 管理连接锁文件
- **功能**:
  - 查找可用端口
  - 创建和删除锁文件
  - 生成认证令牌

#### TerminalUtil
- **功能**: 终端工具类
- **功能**:
  - 打开 Claude 终端
  - 聚焦 Claude 终端
  - 管理运行中的 MCP 服务器端口

### 8. 设置系统

#### PluginSettings
- **功能**: 插件设置管理
- **配置项**:
  - `useAuthWithAllInterfaces`: Boolean - 是否在所有接口上使用认证

## 连接机制

### WebSocket 服务器
- **协议**: MCP (Model Context Protocol)
- **端口范围**: 55335-55400
- **认证**: 基于 Token 的认证机制
- **连接状态**: "connected" → "authenticated" → "initialized"

### 锁文件机制
- **位置**: `~/.claude/ide/`
- **格式**: `{port}_{hash}.lock`
- **内容**: JSON 格式，包含端口、认证令牌、项目信息等

## 工具调用流程

1. **连接建立**:
   - 客户端连接到 WebSocket 服务器
   - 进行 MCP 协议握手
   - 完成认证过程

2. **工具注册**:
   - ToolManager 注册所有可用工具
   - 包括 FileTools、EditorTools、DiffTools、DiagnosticTools

3. **工具调用**:
   - 客户端发送 `tools/call` 请求
   - 服务器根据工具名称路由到相应处理器
   - 返回执行结果

## 错误处理

- **MCP 错误代码**:
  - `-32700`: 解析错误
  - `-32600`: 无效请求
  - `-32601`: 方法未找到
  - `-32602`: 无效参数
  - `-32603`: 内部错误

## 集成特性

### 与 IntelliJ IDEA 的集成
- **编辑器集成**: 文件打开、选择、格式化
- **项目管理**: 获取项目信息、文件列表
- **差异查看**: 使用 IntelliJ 的 DiffManager
- **终端集成**: Claude CLI 终端管理
- **通知系统**: IDE 通知机制

### 跨平台支持
- 支持 Windows、macOS、Linux
- 自动端口发现
- 跨进程通信机制

这个插件为 Claude Code CLI 提供了完整的 IntelliJ IDEA 集成，通过 MCP 协议实现了强大的 IDE 自动化功能。