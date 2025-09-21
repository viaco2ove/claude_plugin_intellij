# 终端发送功能问题修复总结

## 问题分析

### 问题1: 第一次点击显示建议弹框
**原因**: 当没有选中终端时，代码会使用废弃的 `sendToCodexService` 方法，显示建议使用新功能的弹框。

**修复**: 
- 改为显示友好的错误提示，指导用户如何选择终端
- 不再调用废弃的CodexService方法

### 问题2: 第二次点击报错"无法在通用终端widget中执行命令"
**原因**: ContentManager返回的组件类型是 `TerminalToolWindowPanel`，这是容器面板而不是可执行命令的终端widget。

**修复**:
- 添加专门处理 `TerminalToolWindowPanel` 的逻辑
- 从Panel中提取内部真正的终端widget
- 增强字段查找和反射调用机制

## 具体修复

### 1. SendToCodexAction.kt 修复
```kotlin
// 原来: 没有选中终端时调用废弃的CodexService
sendToCodexService(context)

// 修复: 显示友好的提示信息
showError(context, "请先选择终端", "操作步骤：...")
```

### 2. TerminalHelper.kt 增强
```kotlin
// 新增: 检测TerminalToolWindowPanel并提取内部widget
if (terminalWidget.javaClass.name.contains("TerminalToolWindowPanel")) {
    val terminalWidget2 = getTerminalWidgetFromPanel(terminalWidget)
    if (terminalWidget2 != null) {
        executeCommandInGenericTerminal(terminalWidget2, command)
        return
    }
}

// 新增: 从Panel获取终端widget的方法
private fun getTerminalWidgetFromPanel(panel: Any): Any?
```

### 3. 标题获取改进
已成功通过ContentManager获取真实终端标题：
- "Local" (普通终端)
- "Codex Terminal" (Codex专用终端)

## 测试验证

现在用户应该能够：
1. ✅ 在下拉框看到真实的终端标题
2. ✅ 选择终端后成功发送代码
3. ✅ 没有选中终端时看到友好提示而不是建议弹框
4. ✅ 代码以 `@filename\n代码内容` 格式发送到终端

## 下一步测试

1. 刷新终端列表，确认显示"Local"、"Codex Terminal"等真实标题
2. 选择"Local"终端
3. 右键选择代码发送到codex
4. 检查终端是否收到格式化的代码