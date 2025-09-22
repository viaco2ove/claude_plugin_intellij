# Claude Code Plugin 功能测试指南
[claude_code_plugin_features.md](claude_code_plugin_features.md)
提示：在 Claude Code CLI 中如何逐条执行本指南用例，请参见配套文档：`md/claude_code_ide_tools/testing_guide_cli_steps.md`。

基于反编译的官方 Claude Code 插件的完整测试方法和用例。

## 测试环境设置

### 前置条件
1. **IntelliJ IDEA 2025.1** 或更新版本
2. **Claude Code CLI** 已安装并可用
3. **Java 17** 或更高版本
4. **Kotlin 插件** 启用
5. **测试项目** - 包含多种文件类型的示例项目

### 测试数据准备
```
测试项目结构:
├── src/
│   ├── main/
│   │   ├── java/TestClass.java
│   │   ├── kotlin/TestKotlin.kt
│   │   └── resources/config.properties
│   └── test/
│       └── java/TestClassTest.java
├── build.gradle.kts
├── README.md
└── .gitignore
```

## 功能测试用例

### 1. 连接和认证测试

#### 测试用例 1.1: MCP 服务器启动
**目标**: 验证 MCP WebSocket 服务器正常启动
**步骤**:
1. 启动 IntelliJ IDEA
2. 打开测试项目
3. 检查插件是否自动启动 MCP 服务器
4. 验证端口分配（55335-55400 范围）

**预期结果**:
- MCP 服务器在可用端口启动
- 在 `~/.claude/ide/` 目录下生成锁文件
- 日志显示服务器启动成功信息

#### 测试用例 1.2: Claude CLI 连接
**目标**: 验证 Claude CLI 能够连接到插件
**步骤**:
1. 启动 Claude Code CLI: `claude-code`
2. 检查连接状态
3. 验证认证过程

**预期结果**:
- CLI 成功连接到插件
- 连接状态显示为 "initialized"
- 可以执行基本命令

### 2. 文件操作工具测试

#### 测试用例 2.1: openFile 功能
**目标**: 验证打开文件功能
**测试数据**:
```json
{
  "name": "openFile",
  "arguments": {
    "filePath": "/absolute/path/to/TestClass.java",
    "preview": false,
    "makeFrontmost": true
  }
}
```

**步骤**:
1. 通过 MCP 调用 openFile 工具
2. 检查文件是否在 IDE 中打开
3. 验证标签页状态

**预期结果**:
- 文件在编辑器中打开
- 如果 `makeFrontmost=true`，文件标签页获得焦点
- 如果 `preview=true`，以预览模式打开

#### 测试用例 2.2: openFile 带文本定位
**目标**: 验证打开文件并定位到指定文本
**测试数据**:
```json
{
  "name": "openFile", 
  "arguments": {
    "filePath": "/absolute/path/to/TestClass.java",
    "startText": "public class",
    "endText": "TestClass",
    "selectToEndOfLine": true
  }
}
```

**预期结果**:
- 文件打开并自动滚动到包含 "public class" 的行
- 选中从 "public class" 到 "TestClass" 的文本
- 如果 `selectToEndOfLine=true`，选择延伸到行末、




#### 测试用例 2.3: open_files 批量打开
**目标**: 验证批量打开多个文件
**测试数据**:
```json
{
  "name": "open_files",
  "arguments": {
    "filePaths": [
      "/path/to/TestClass.java",
      "/path/to/TestKotlin.kt",
      "/path/to/build.gradle.kts"
    ]
  }
}
```

**预期结果**:
- 所有有效文件在编辑器中打开
- 返回成功打开的文件路径列表
- 无效路径被排除在返回列表外

#### 测试用例 2.4: get_all_opened_file_paths
**目标**: 获取当前打开的文件列表
**步骤**:
1. 手动打开几个文件
2. 调用 get_all_opened_file_paths 工具
3. 比较返回的列表与实际打开的文件

**预期结果**:
- 返回所有当前打开文件的绝对路径
- 路径格式正确且可访问
- 列表与实际打开的文件一致

#### 测试用例 2.5: close_tab 功能
**目标**: 验证关闭标签页功能
**前置条件**: 至少有一个文件打开
**测试数据**:
```json
{
  "name": "close_tab",
  "arguments": {
    "filePath": "/path/to/TestClass.java"
  }
}
```

**预期结果**:
- 指定文件的标签页被关闭
- 其他文件标签页保持打开状态

### 3. 编辑器工具测试

#### 测试用例 3.1: reformat_file 功能
**目标**: 验证文件格式化功能
**前置条件**: 打开一个格式不规范的 Java 文件
**测试数据**:
```json
{
  "name": "reformat_file",
  "arguments": {
    "filePath": "/path/to/messyFormatted.java"
  }
}
```

**预期结果**:
- 文件按照 IDE 设置的代码风格重新格式化
- 缩进、空格、换行符合代码规范
- 文件内容逻辑不变

### 4. 差异比较工具测试

#### 测试用例 4.1: openDiff 标准格式
**目标**: 验证差异比较窗口打开
**测试数据**:
```json
{
  "name": "openDiff",
  "arguments": {
    "filePath": "/path/to/TestClass.java",
    "originalContent": "public class TestClass {\n}",
    "modifiedContent": "public class TestClass {\n    // Modified\n}",
    "tabName": "TestClass.java Changes"
  }
}
```

**预期结果**:
- 差异比较窗口打开
- 显示原始内容和修改内容的对比
- 标签页名称为指定的 tabName

#### 测试用例 4.2: openDiff Claude CLI 格式
**目标**: 验证 Claude CLI 格式的差异比较
**测试数据**:
```json
{
  "name": "openDiff",
  "arguments": {
    "old_file_path": "/path/to/TestClass.java",
    "new_file_contents": "public class TestClass {\n    // New version\n}",
    "tab_name": "Claude Changes"
  }
}
```

**预期结果**:
- 自动从文件系统读取原始内容
- 与提供的新内容进行比较
- 差异窗口正常显示

### 5. 诊断工具测试

#### 测试用例 5.1: getDiagnostics 全局诊断
**目标**: 获取项目诊断信息
**测试数据**:
```json
{
  "name": "getDiagnostics",
  "arguments": {}
}
```

**预期结果**:
- 返回项目中所有文件的诊断信息
- 包括错误、警告、信息等级别
- 格式符合 LSP 诊断规范

#### 测试用例 5.2: getDiagnostics 特定文件
**目标**: 获取特定文件的诊断信息
**测试数据**:
```json
{
  "name": "getDiagnostics", 
  "arguments": {
    "uri": "file:///path/to/TestClass.java"
  }
}
```

**预期结果**:
- 只返回指定文件的诊断信息
- 信息准确反映文件当前状态

### 6. 操作 Actions 测试

#### 测试用例 6.1: SendToClaudeAction
**目标**: 验证发送到 Claude 功能
**步骤**:
1. 在编辑器中选择一段代码
2. 触发 "Send to Claude" 操作
3. 检查 Claude 终端状态

**预期结果**:
- 如果 Claude 终端未运行，自动启动
- 发送 at-mention 通知到 Claude CLI
- 焦点切换到 Claude 终端

#### 测试用例 6.2: OpenClaudeInTerminalAction
**目标**: 验证打开 Claude 终端功能
**步骤**:
1. 触发 "Open Claude in Terminal" 操作
2. 检查终端窗口状态

**预期结果**:
- 终端工具窗口打开
- Claude Code CLI 在终端中启动
- CLI 连接到插件

### 7. 通知系统测试

#### 测试用例 7.1: AtMentionedNotification
**目标**: 验证 @mention 通知机制
**步骤**:
1. 在 Claude CLI 中使用 @文件路径
2. 检查插件是否收到通知
3. 验证文件是否自动打开

**预期结果**:
- 插件接收到 at-mention 通知
- 对应文件在 IDE 中打开
- 通知包含正确的时间戳

### 8. 错误处理测试

#### 测试用例 8.1: 无效文件路径
**目标**: 验证错误处理机制
**测试数据**:
```json
{
  "name": "openFile",
  "arguments": {
    "filePath": "/nonexistent/path/file.java"
  }
}
```

**预期结果**:
- 返回适当的错误消息
- 不会崩溃或产生异常
- 错误码符合 MCP 规范

#### 测试用例 8.2: 权限错误
**目标**: 验证权限问题处理
**步骤**:
1. 尝试打开只读文件
2. 尝试格式化只读文件

**预期结果**:
- 适当的权限错误提示
- 操作被安全阻止

### 9. 性能测试

#### 测试用例 9.1: 大文件处理
**目标**: 验证大文件操作性能
**测试条件**: 
- 文件大小: > 1MB
- 行数: > 10,000

**预期结果**:
- 文件在合理时间内打开（< 3秒）
- 格式化操作响应时间 < 5秒
- 内存使用稳定

#### 测试用例 9.2: 批量操作
**目标**: 验证批量文件操作
**测试条件**: 同时打开 20+ 文件

**预期结果**:
- 所有文件成功打开
- IDE 响应性保持良好
- 内存使用在可接受范围

### 10. 兼容性测试

#### 测试用例 10.1: 不同文件类型
**目标**: 验证多种文件类型支持
**测试文件类型**:
- Java (.java)
- Kotlin (.kt) 
- JavaScript (.js)
- TypeScript (.ts)
- Python (.py)
- XML (.xml)
- JSON (.json)
- Markdown (.md)

**预期结果**:
- 所有文件类型正常打开
- 格式化功能按文件类型工作
- 诊断信息准确

#### 测试用例 10.2: 项目类型兼容性
**目标**: 验证不同项目类型支持
**测试项目类型**:
- Maven 项目
- Gradle 项目
- Spring Boot 项目
- Android 项目
- 纯 Java 项目

**预期结果**:
- 所有项目类型下功能正常
- 项目特定配置被正确识别

## 自动化测试脚本

### WebSocket 连接测试脚本
```python
import websocket
import json
import time

def test_mcp_connection():
    ws = websocket.WebSocket()
    ws.connect("ws://localhost:55335/mcp")
    
    # 发送初始化请求
    init_msg = {
        "jsonrpc": "2.0",
        "id": "1",
        "method": "initialize",
        "params": {
            "protocolVersion": "2024-11-05",
            "capabilities": {}
        }
    }
    
    ws.send(json.dumps(init_msg))
    response = ws.recv()
    print("初始化响应:", response)
    
    ws.close()
```

### 工具调用测试脚本
```python
def test_tool_call(tool_name, arguments):
    msg = {
        "jsonrpc": "2.0", 
        "id": str(time.time()),
        "method": "tools/call",
        "params": {
            "name": tool_name,
            "arguments": arguments
        }
    }
    
    ws.send(json.dumps(msg))
    response = ws.recv()
    return json.loads(response)
```

## 测试报告模板

### 测试执行记录
- **测试日期**: 
- **测试环境**: IntelliJ IDEA 版本, 操作系统
- **插件版本**: 
- **测试结果汇总**:
  - 通过: XX/XX
  - 失败: XX/XX
  - 跳过: XX/XX

### 缺陷报告
- **缺陷ID**: 
- **严重级别**: 高/中/低
- **重现步骤**:
- **预期结果**:
- **实际结果**:
- **环境信息**:

这份测试指南提供了全面的测试覆盖，确保 Claude Code 插件的所有功能都能得到充分验证。
