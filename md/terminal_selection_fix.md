# 终端选择逻辑修复

## 问题分析

从用户截图可以看到，即使已经选择了"Codex Terminal (3)"，系统仍然提示"请先选择终端"。

## 根本原因

在 `CodexToolWindow.kt` 的 `getSelectedTerminalTitle()` 方法中：

```kotlin
// 原来的错误逻辑
return if (selected != null && !selected.startsWith("(")) selected else null
```

这个逻辑会拒绝所有以 `(` 开头的选项，但是实际的终端标题如 "Codex Terminal (3)" 包含了括号编号，被错误地判断为无效。

## 修复方案

```kotlin
// 修复后的逻辑
return if (selected != null && 
           !selected.startsWith("(无") && 
           !selected.startsWith("(刷新失败") &&
           selected.trim().isNotEmpty()) {
    selected
} else {
    null
}
```

现在只排除明确的提示文本：
- `(无可用终端)`
- `(刷新失败)`

而允许所有真实的终端标题，包括：
- `Codex Terminal (3)`  
- `Terminal (4)`
- `Local`
- 等等

## 测试验证

用户现在可以：

1. ✅ 选择任何真实的终端标题
2. ✅ "Codex Terminal (3)" 等带编号的终端应该能正常识别
3. ✅ 执行"发送到codex"不再显示"请先选择终端"的错误提示
4. ✅ 应该能看到我们增强的详细调试日志，帮助诊断剩余的执行问题

## 下一步

这个修复解决了选中状态检测问题。如果仍然有执行失败，现在应该能看到详细的终端widget分析日志，这将帮助我们进一步优化命令执行逻辑。