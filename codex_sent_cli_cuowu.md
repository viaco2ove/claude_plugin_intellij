# Codex CLI 发送功能业务流程文档

## 概述

本文档详细描述了 Claude Code 插件中 "发送到Codex" 功能的完整业务流程、技术实现和调试方法。

## 业务流程图

```
用户操作 → 上下文提取 → Codex检测 → 静默发送 → 多方式尝试 → 结果处理 → UI反馈
    ↓           ↓           ↓          ↓           ↓           ↓         ↓
  右键菜单    选中代码/文件  可用性检查  后台线程    标准输入     解析响应   显示结果
                                                  ↓
                                              命令行参数
                                                  ↓
                                               文件输入
```

## 详细流程步骤

### 1. 用户触发操作
- **入口**: 右键菜单 "发送到codex"
- **触发条件**: 有选中代码或打开文件
- **类**: `SendToCodexAction`
- **方法**: `actionPerformed(AnActionEvent)`

### 2. 上下文提取
```kotlin
val context = extractContext(e)
// 包含: project, file, selectedText, editor
```

**提取内容**:
- 项目实例 (Project)
- 当前文件 (VirtualFile)
- 选中文本 (String?)
- 编辑器实例 (Editor?)

### 3. 消息验证
```kotlin
val validation = MessageFormatter.validateMessageContent(context)
if (!validation.isValid()) {
    showError(context, "无效内容", validation.getErrorMessage())
    return
}
```

### 4. Codex 可用性检测
```kotlin
if (!codexService.isCodexAvailable()) {
    // 显示安装指南和错误信息
    return
}
```

**检测步骤**:
1. 获取配置的 Codex 命令路径
2. 执行 `codex --version`
3. 检查退出码和输出内容
4. 缓存检测结果

### 5. 消息格式化
```kotlin
val message = codexService.formatCodeMessage(context)
```

**格式化规则**:
- **有选中内容**:
  ```
  请分析这段代码:
  
  文件: src/Main.java
  
  \`\`\`
  for (int i = 1; i <= 5; i++) {
      // 选中的代码
  }
  \`\`\`
  ```
- **无选中内容**:
  ```
  请分析文件: @src/Main.java
  ```

### 6. 静默后台执行
```kotlin
ApplicationManager.getApplication().executeOnPooledThread {
    // 静默执行，不显示进度条
    // 完全避免 Background Tasks
}
```

**改进点**:
- ❌ 移除了 `Task.Backgroundable`
- ✅ 使用 `executeOnPooledThread`
- ✅ 无进度条显示
- ✅ 不会卡在 Background Tasks

### 7. 正确的 Codex CLI 通信方式

#### 方式1: codex exec 非交互模式 (推荐)
```kotlin
val process = ProcessBuilder(codexCommand, "exec", message).start()
```
**说明**: 使用 `codex exec` 子命令，非交互模式执行，适合程序化调用。

``C:\Users\viaco> codex exec "message"
[2025-09-18T11:10:49] OpenAI Codex v0.38.0 (research preview)
--------
workdir: C:\Users\viaco
model: gpt-5
provider: sss
approval: never
sandbox: read-only
reasoning effort: high
reasoning summaries: auto
--------
[2025-09-18T11:10:49] User instructions:
message
Not inside a trusted directory and --skip-git-repo-check was not specified.

C:\Users\viaco>cd /d D:\Users\viaco\idea\plugin\claude_plugin

D:\Users\viaco\idea\plugin\claude_plugin> codex exec "message"
[2025-09-18T11:12:55] OpenAI Codex v0.38.0 (research preview)
--------
workdir: D:\Users\viaco\idea\plugin\claude_plugin
model: gpt-5
provider: sss
approval: never
sandbox: read-only
reasoning effort: high
reasoning summaries: auto
--------
[2025-09-18T11:12:55] User instructions:
message
[2025-09-18T11:13:06] codex

I’ll locate and open `CLAUDE.md` to review the project’s global memory.
[2025-09-18T11:13:06] tokens used: 750
[2025-09-18T11:13:14] tokens used: 1,458
[2025-09-18T11:13:37] codex

收到。全局记忆在 `CLAUDE.md`。你刚发送了“message”。

需要我：
- 将这条“message”记录进 `CLAUDE.md`，还是
- 打开并展示 `CLAUDE.md` 的内容？``
-
#### 方式2: codex 交互模式 (备选)
```kotlin
val process = ProcessBuilder(codexCommand, message).start()
```
**说明**: 直接使用 `codex` 命令，交互模式，作为备选方案。

### 8. 响应处理
```kotlin
val output = process.inputStream.bufferedReader().use { it.readText() }
val error = process.errorStream.bufferedReader().use { it.readText() }
val exitCode = process.exitValue()
```

**处理逻辑**:
- 退出码 0 且有输出 → 成功
- 有错误输出 → 错误
- 无输出 → 未响应错误

### 9. 结果解析
```kotlin
fun parseCodexResponse(responseText: String): CodexResponse {
    // 1. 尝试解析 JSON-RPC 响应
    // 2. 尝试解析普通 JSON
    // 3. 返回原始文本
}
```

### 10. UI 反馈
```kotlin
ApplicationManager.getApplication().invokeLater {
    handleCodexResponse(context, response)
}
```

**反馈方式**:
- 成功: 显示 `CodexResultDialog`
- 失败: 显示错误对话框

## 调试功能

### Codex 工具窗口日志
- **位置**: 右侧工具栏 "Claude Code"
- **功能**:
  - 实时显示通信日志
  - 显示执行的命令和参数
  - 显示响应内容和错误信息
  - 清空日志功能

### 日志输出示例
```
[14:30:15] === 开始 Codex 通信 ===
[14:30:15] 命令: codex.cmd
[14:30:15] 消息长度: 156 字符
[14:30:15] 消息预览: 请分析这段代码:

文件: src/Main.java

\`\`\`
for (int i = 1; i <= 5; i++) {
    System.out.println("i = " + i);
}
\`\`\`
[14:30:15] 尝试方式1: codex exec 非交互模式
[14:30:15] 执行命令: codex.cmd exec "请分析这段代码..."
[14:30:16] codex exec 结果 - 退出码: 0
[14:30:16] 输出长度: 245 字符
[14:30:16] 错误长度: 0 字符
[14:30:16] 输出内容: 这是一个简单的Java循环代码...
[14:30:16] codex exec 方式成功
[14:30:16] === Codex 通信结束 ===
```

## 错误处理机制

### 1. Codex 不可用
- 显示安装指南
- 提供手动配置选项
- 提供调试工具

### 2. 通信失败
- 依次尝试2种正确的通信方式
- 记录每种方式的失败原因
- 返回最有用的错误信息

### 3. 响应解析失败
- 返回原始响应内容
- 不阻止用户查看结果

### 4. 进程超时
- 30秒超时限制
- 强制终止进程
- 释放系统资源

## 配置和设置

### Codex 路径配置
- **默认值**: `codex`
- **自定义**: 通过设置对话框配置完整路径
- **检测**: 自动搜索 PATH 环境变量

### 支持的 Codex 命令
- `codex.cmd` (Windows 推荐)
- `codex.exe` (Windows)
- `codex` (通用)
- `openai-codex.cmd` (备选)
- `openai-codex.exe` (备选)

## 性能优化

### 1. 静默执行
- 无进度条显示
- 不占用主线程
- 快速响应

### 2. 智能重试
- 只尝试有希望的方法
- 失败后立即尝试下一种
- 避免无效等待

### 3. 资源管理
- 自动关闭进程
- 清理临时文件
- 超时保护

## 常见问题和解决方案

### Q: Background Tasks 一直显示
**A**: 已修复，改为静默执行模式

### Q: Codex 命令找不到
**A**:
1. 安装: `npm install -g @openai/codex`
2. 检查 PATH 环境变量
3. 手动设置完整路径

### Q: 消息发送失败
**A**: 检查 Codex 工具窗口日志，查看具体错误信息

### Q: 响应内容为空
**A**: 检查 Codex CLI 版本兼容性，尝试不同的通信方式

## 技术架构

### 核心类
- `SendToCodexAction`: 用户操作入口
- `CodexService`: 通信服务核心
- `CodexToolWindow`: 调试和日志界面
- `CodexResultDialog`: 结果显示界面

### 设计模式
- **单例模式**: CodexService
- **工厂模式**: 工具窗口创建
- **策略模式**: 多种通信方式
- **观察者模式**: UI 更新通知

### 异步处理
- 使用 Kotlin 协程
- EDT 线程和后台线程分离
- 避免界面冻结

## 版本兼容性

### Codex CLI 版本
- **测试版本**: codex-cli 0.38.0
- **兼容策略**: 多种通信方式适配
- **向前兼容**: 支持未来版本

### IntelliJ 版本
- **最低版本**: 2025.1
- **API 兼容**: 使用稳定 API
- **插件框架**: 标准插件开发框架

---

*最后更新: 2025-09-18*  
*作者: Claude Code Plugin Team*