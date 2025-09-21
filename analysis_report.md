# Claude Code CLI差异对比功能分析报告

## 问题描述
测试结果显示，Claude Code CLI在编辑文件时直接修改了文件，而没有调用我们插件提供的差异对比MCP工具。

## 代码分析结果

### 1. MCP工具实现完整性 ✅
我们的插件已经实现了完整的差异对比MCP工具集：

#### 已实现的工具：
1. **ide__openDiff** - 基础差异对比（文件级）
2. **ide__openEnhancedDiff** - 增强差异对比（带Accept/Reject）
3. **ide__openContentDiff** - 内容差异对比（字符串级）
4. **ide__applyDiff** - 直接应用差异修改

#### 调用链路：
```
Claude Code CLI → WebSocket → ClaudeCodeServer.handleMCPToolCall() 
→ MCPToolManager.handleToolRequest() → 具体的差异对比处理函数
```

### 2. 日志增强 ✅
已添加详细的调试日志：

#### ClaudeCodeServer中：
- MCP工具调用开始和结束日志
- 参数详情记录
- 连接状态监控

#### MCPToolManager中：
- 内容差异对比请求详情
- 会话ID生成记录
- 差异窗口创建状态

### 3. 差异对比功能架构 ✅
我们的实现包含：

#### 核心组件：
- **DiffViewerExtension** - IntelliJ差异查看器扩展
- **DiffSessionInfo** - 差异会话信息管理
- **ClaudeDiffKeys** - 用户数据键定义
- **Accept/Reject按钮** - 通过通知系统实现

#### 功能特性：
- 临时文件创建和管理
- 会话ID追踪
- 自动备份创建
- 文件同步机制

## 问题分析

### 可能的原因：

1. **Claude Code CLI默认行为**
   - CLI可能默认直接修改文件，不使用差异对比
   - 只有在特定条件下才调用差异对比工具

2. **MCP工具发现问题**
   - Claude可能没有正确发现我们的差异对比工具
   - 工具列表可能没有正确传递给Claude

3. **调用时机问题**
   - 可能需要特殊的命令格式来触发差异对比
   - 或者需要明确请求使用差异对比界面

4. **插件服务状态**
   - WebSocket服务器可能没有正确启动
   - MCP工具管理器可能初始化失败

## 下一步测试计划

### 1. 验证服务状态
- 检查IDE启动日志，确认WebSocket服务器启动
- 验证MCP工具管理器正确初始化
- 确认端口8080正常监听

### 2. 测试工具发现
在Claude Code CLI中：
```bash
# 连接IDE
/ide

# 列出所有工具
请列出所有可用的IDE工具

# 检查是否包含我们的4个差异对比工具
```

### 3. 直接测试MCP工具调用
```bash
# 直接调用差异对比工具
请使用ide__openContentDiff工具来显示文件差异

# 参数示例
leftContent: "原始内容"
rightContent: "修改后内容"
fileName: "test.js"
```

### 4. 分析Claude Code CLI行为
- 查看Claude Code CLI的详细日志
- 了解其文件编辑策略
- 确定触发差异对比的条件

## 技术要点

### MCP工具参数格式
```json
{
  "method": "tools/call",
  "params": {
    "name": "ide__openContentDiff", 
    "arguments": {
      "leftContent": "原始内容",
      "rightContent": "修改后内容",
      "fileName": "文件名",
      "title": "差异对比标题",
      "targetFile": "目标文件路径"
    }
  }
}
```

### 预期的差异对比流程
1. Claude分析文件修改请求
2. 生成修改后的内容
3. 调用`ide__openContentDiff`或`ide__openEnhancedDiff`
4. IntelliJ显示差异对比窗口
5. 用户选择Accept或Reject
6. 执行相应的文件操作

## 结论
我们的差异对比功能实现在技术上是完整的，问题可能在于：
1. Claude Code CLI的调用策略
2. 服务发现和连接问题
3. 需要特定的触发条件

建议通过详细的日志分析和直接的MCP工具测试来确定根本原因。