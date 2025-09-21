# Claude Code CLI如何触发DiffViewerExtension - 深度分析

## 关键问题
Claude Code CLI在编辑文件时，是如何决定调用差异对比功能的？

## 可能的触发机制分析

### 1. MCP工具调用模式（我们当前的实现）
```
Claude Code CLI → openDiff MCP工具 → MCPToolManager → diffManager.showDiff() → DiffViewerExtension
```
**问题**：从测试结果看，Claude Code CLI没有调用我们的MCP工具

### 2. 文件监听模式（可能的官方实现）
```
Claude Code CLI → 直接修改文件 → 文件变更监听器 → 自动触发差异对比
```
**可能性**：官方插件可能监听文件变更，当检测到来自Claude的修改时自动弹出差异对比

### 3. IDE集成模式（深度集成）
```
Claude Code CLI → IDE内部API → 直接调用DiffViewerExtension
```
**可能性**：官方插件可能与IDE有更深度的集成

### 4. 消息总线模式
```
Claude Code CLI → 发送内部消息 → IDE消息总线 → DiffViewerExtension监听
```
**可能性**：通过IntelliJ的消息系统进行通信

## 从反编译代码推测的架构

### DiffTools类的作用
从反编译代码来看，`DiffTools`类可能是：
1. **工具注册器** - 向MCP系统注册差异对比工具
2. **回调管理器** - 管理复杂的回调层次结构
3. **文件监听器** - 监听文件变更并触发差异对比

### 回调层次结构的含义
```
DiffTools$addTools$1$1$applyAction$1.class     // 接受操作回调
DiffTools$addTools$1$1$rejectAction$1.class    // 拒绝操作回调
DiffTools$addTools$1$1$applyDiff$2.class       // 应用差异回调
DiffTools$addTools$1$1$1$fileClosed$1.class    // 文件关闭回调
```

这表明官方实现有：
- **嵌套的事件处理系统**
- **文件生命周期管理**
- **状态追踪机制**

## 可能遗漏的关键点

### 1. 文件变更监听
官方插件可能实现了：
```kotlin
class ClaudeFileListener : VirtualFileListener {
    override fun contentsChanged(event: VirtualFileEvent) {
        // 检测是否是Claude Code CLI的修改
        if (isClaudeModification(event)) {
            // 自动触发差异对比
            showDiffForClaudeChange(event.file)
        }
    }
}
```

### 2. 特殊的用户数据标记
Claude Code CLI可能在修改文件时添加特殊标记：
```kotlin
// 检查文件的用户数据或注释
val claudeModification = file.getUserData(CLAUDE_MODIFICATION_KEY)
if (claudeModification != null) {
    // 这是Claude的修改，显示差异对比
}
```

### 3. 时间窗口检测
可能通过时间窗口检测Claude的修改：
```kotlin
// 如果文件在Claude CLI活动后的短时间内被修改
if (wasModifiedDuringClaudeSession(file)) {
    showDiffComparison(file)
}
```

## 测试策略调整

基于以上分析，我们需要：

### 1. 验证MCP工具是否被发现
```bash
# 在Claude Code CLI中
请列出所有可用的IDE工具
# 检查是否包含openDiff工具
```

### 2. 实现文件变更监听
```kotlin
class ClaudeCodeFileListener : VirtualFileListener {
    override fun contentsChanged(event: VirtualFileEvent) {
        // 检测潜在的Claude修改并触发差异对比
    }
}
```

### 3. 分析Claude Code CLI的行为模式
- 监控Claude Code CLI的日志
- 分析文件修改的时间模式
- 检查是否有特殊的标记或用户数据

## 下一步行动
1. **实现文件监听器** - 监听文件变更并自动触发差异对比
2. **分析Claude Code CLI日志** - 了解其内部行为
3. **测试不同的触发条件** - 找出正确的触发机制