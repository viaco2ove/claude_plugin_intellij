# 修正后的MCP工具测试脚本

## 基于官方插件分析的修正测试

### 关键发现
基于官方插件反编译分析，我们发现：
1. 官方使用的是 `openDiff` 工具（不是我们的 `ide__openEnhancedDiff`）
2. 参数结构可能与我们预期的不同
3. 需要兼容官方的调用格式

### 1. 测试连接状态
在Claude Code CLI中输入：
```
/ide
```
预期结果：显示"已连接到IDE"

### 2. 测试工具列表
请求所有可用的IDE工具：
```
请列出所有可用的IDE工具
```
预期结果：应该看到包含 `openDiff` 工具在内的11个工具

### 3. 测试官方格式的差异对比工具
直接调用官方兼容的差异对比工具：
```
请使用openDiff工具，显示以下两个内容的差异对比：

leftContent: "function test() { return 1; }"
rightContent: "function test() { console.log('testing'); return 1; }"
fileName: "test.js"
title: "Claude Code Diff"
```

### 4. 测试多种参数格式
测试不同的参数组合：

#### 4a. 内容模式（推荐）
```
请使用openDiff工具：
leftContent: "原始代码内容"
rightContent: "修改后代码内容"
fileName: "Test.java"
```

#### 4b. 文件路径模式
```
请使用openDiff工具：
leftPath: "/path/to/original.java"
rightPath: "/path/to/modified.java"
title: "File Diff"
```

### 5. 测试文件编辑时的自动差异对比
在Claude Code CLI中：
```
@@test\Test.java 请修改这个文件，添加一些注释和新方法，并使用openDiff工具显示差异对比
```

### 6. 验证增强的日志输出
检查IDE日志中是否出现：
- "=== MCP工具调用开始 ==="
- "工具名称: openDiff"
- "处理官方格式的openDiff工具调用"
- "成功打开官方兼容差异对比窗口"

### 7. 验证差异对比窗口功能
当差异对比窗口打开时，检查：
1. 窗口正确显示左右对比
2. 会话ID正确记录
3. Accept/Reject按钮或通知正确显示
4. 文件备份功能正常工作

## 修正后的预期行为
1. Claude Code CLI正确连接并识别 `openDiff` 工具
2. 工具列表包含官方兼容的11个工具
3. `openDiff` 工具能处理多种参数格式
4. 差异对比窗口使用官方兼容格式显示
5. Accept/Reject功能通过DiffViewerExtension正确集成

## 调试要点
如果测试失败，检查：
1. 是否调用了正确的工具名称（`openDiff` vs `ide__openEnhancedDiff`）
2. 参数格式是否匹配官方预期
3. DiffViewerExtension是否正确注册
4. 会话管理是否正常工作