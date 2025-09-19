# 终端选择功能测试指南

## 实现的功能

### 1. 终端标题获取和按标题发送
- `TerminalHelper.getAllTerminalTitles()` - 获取所有终端的标题列表
- `TerminalHelper.sendToTerminalByTitle()` - 根据终端标题发送消息
- `TerminalHelper.sendToTerminalByTitleAsync()` - 异步版本

### 2. CodexToolWindow 终端选择界面
- 添加了终端选择下拉框
- 添加了刷新终端列表按钮
- 添加了当前选中终端的显示标签

### 3. SendToCodexAction 支持终端发送
- 检查是否有选中的终端
- 如果有选中终端，使用 `@filename + 代码内容` 格式发送到终端
- 如果没有选中终端，使用原有的Codex服务

### 4. 消息格式化
- 实现了 `@filename + 代码内容` 格式
- 自动清理多余空行但保留缩进
- 支持选中内容和整个文件

## 使用流程

1. **打开终端** - 用户在IntelliJ中打开终端（如Terminal、Codex Terminal等）
2. **刷新列表** - 在Codex工具窗口点击"刷新终端列表"
3. **选择终端** - 从下拉框中选择要发送到的终端
4. **发送代码** - 右键选择"发送到codex"，代码将以 `@filename\n代码内容` 格式发送到选中终端

## 核心优势

- **通用性** - 支持任何CLI工具，不限于Codex
- **简单直观** - 按终端标题识别，用户可见
- **格式标准** - 使用 `@filename + 代码` 格式，符合Codex CLI期望
- **向后兼容** - 保留原有Codex服务功能

## 测试方法

1. 在IDE中打开多个终端标签
2. 在Codex工具窗口刷新终端列表
3. 选择一个终端
4. 在编辑器中右键发送代码
5. 检查终端是否收到格式化的代码