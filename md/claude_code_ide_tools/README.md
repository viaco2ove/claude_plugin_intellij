# Claude Code IDE Tools 文档

基于反编译 Claude Code 官方插件 (v0.1.11-beta) 的完整分析和使用指南。

## 文档结构

### 📚 核心文档

#### [Claude Code Plugin 功能分析](claude_code_plugin_features.md)
- **内容**: 完整的插件功能特性分析
- **适用对象**: 开发者、用户、测试人员
- **包含内容**:
  - 核心架构说明
  - MCP 工具详细介绍
  - 文件操作、编辑器、差异比较等功能
  - 通知系统和服务组件
  - 连接机制和集成特性

#### [MCP 协议参考文档](mcp_protocol_reference.md)
- **内容**: Model Context Protocol 的完整实现说明
- **适用对象**: 开发者、集成方
- **包含内容**:
  - 协议概述和基本信息
  - 连接流程和认证机制
  - 所有工具的 JSON 消息格式
  - 通知消息和错误处理
  - 扩展机制和最佳实践

#### [功能测试指南](testing_guide.md)
- **内容**: 全面的测试方法和用例
- **适用对象**: QA 工程师、开发者
- **包含内容**:
  - 测试环境设置
  - 10大类功能测试用例
  - 自动化测试脚本
  - 性能和兼容性测试
  - 测试报告模板

#### [故障排除指南](troubleshooting_guide.md)
- **内容**: 常见问题的诊断和解决方案
- **适用对象**: 用户、技术支持
- **包含内容**:
  - 连接问题、认证问题
  - 工具调用问题、性能问题
  - 兼容性问题和日志分析
  - 诊断工具和预防措施

## 快速导航

### 🚀 快速开始
1. 阅读 [功能分析](claude_code_plugin_features.md) 了解插件能力
2. 参考 [MCP 协议](mcp_protocol_reference.md) 进行集成开发
3. 使用 [测试指南](testing_guide.md) 验证功能
4. 遇到问题时查看 [故障排除](troubleshooting_guide.md)

### 🔧 开发者资源
- **插件架构**: [功能分析 - 核心架构](claude_code_plugin_features.md#核心架构)
- **API 参考**: [MCP协议 - 工具调用](mcp_protocol_reference.md#工具调用协议)
- **集成示例**: [协议参考 - 扩展机制](mcp_protocol_reference.md#扩展机制)

### 🧪 测试资源
- **测试用例**: [测试指南 - 功能测试用例](testing_guide.md#功能测试用例)
- **自动化脚本**: [测试指南 - 自动化测试脚本](testing_guide.md#自动化测试脚本)
- **性能测试**: [测试指南 - 性能测试](testing_guide.md#性能测试)

### 🛠️ 支持资源
- **常见问题**: [故障排除 - 常见问题分类](troubleshooting_guide.md#常见问题分类)
- **诊断工具**: [故障排除 - 诊断工具](troubleshooting_guide.md#诊断工具)
- **日志分析**: [故障排除 - 日志分析](troubleshooting_guide.md#日志分析)

## 功能概览

### 🗂️ 文件操作
- **openFile**: 智能文件打开，支持文本定位和预览模式
- **close_tab**: 精确标签页关闭
- **open_files**: 批量文件处理
- **get_all_opened_file_paths**: 获取打开文件列表

### ✏️ 编辑器集成
- **reformat_file**: 代码格式化
- **getDiagnostics**: 代码诊断和错误检测
- 编辑器选择和导航支持

### 🔀 差异比较
- **openDiff**: 强大的差异比较功能
- 支持文件内容对比
- 兼容 Claude CLI 和标准 MCP 格式

### 🔗 IDE 集成
- **终端集成**: Claude CLI 终端管理
- **通知系统**: 实时 @mention 和状态通知
- **项目管理**: 项目信息获取和文件管理

## 技术特性

### 🌐 连接协议
- **MCP (Model Context Protocol)**: 基于 WebSocket 的现代协议
- **认证安全**: Token-based 认证机制
- **多客户端**: 支持多个 Claude CLI 实例同时连接

### 🔧 架构设计
- **模块化**: FileTools、EditorTools、DiffTools、DiagnosticTools
- **异步处理**: 协程支持，避免 UI 阻塞
- **资源管理**: 完善的生命周期管理

### 🛡️ 稳定性
- **错误处理**: 完整的错误代码体系
- **连接管理**: 自动重连和心跳机制
- **性能优化**: 大文件处理和内存管理

## 支持的 IDE 版本

- **IntelliJ IDEA**: 2025.1+
- **Android Studio**: 基于 IntelliJ 的版本
- **其他 JetBrains IDE**: WebStorm, PyCharm 等 (需验证)

## 系统要求

- **Java**: 17 或更高版本
- **操作系统**: Windows, macOS, Linux
- **网络**: 本地 WebSocket 连接 (端口 55335-55400)

## 相关资源

### 官方资源
- [Claude Code CLI 官方文档](https://docs.anthropic.com/claude/docs/claude-code)
- [Claude API 文档](https://docs.anthropic.com/claude/reference)

### 开发资源
- [IntelliJ Platform SDK](https://plugins.jetbrains.com/docs/intellij/)
- [MCP 协议规范](https://modelcontextprotocol.io/)
- [WebSocket 协议](https://tools.ietf.org/html/rfc6455)

### 社区资源
- [Claude Code GitHub Issues](https://github.com/anthropics/claude-code/issues)
- [JetBrains 插件开发论坛](https://intellij-support.jetbrains.com/hc/en-us/community/topics/200366979-IntelliJ-IDEA-Open-API-and-Plugin-Development)

## 贡献指南

### 文档更新
1. 发现文档问题或需要补充时，创建 Issue
2. 提交 Pull Request 时请确保：
   - 内容准确且基于实际功能验证
   - 格式符合现有文档风格
   - 包含适当的示例和代码

### 测试用例扩展
1. 添加新的测试场景到 [测试指南](testing_guide.md)
2. 提供复现步骤和预期结果
3. 包含必要的测试数据和环境要求

### 故障排除补充
1. 遇到新问题时，记录详细的排查过程
2. 提供可行的解决方案
3. 更新 [故障排除指南](troubleshooting_guide.md)

## 版本历史

- **v1.0** (2024-12): 基于 Claude Code Plugin 0.1.11-beta 的初始分析
- 反编译源码分析和功能测试
- 完整的 MCP 协议实现文档
- 全面的测试用例和故障排除指南

---

**注意**: 本文档基于反编译的 Claude Code 官方插件源码分析，仅供学习和开发参考使用。实际使用时请以官方文档为准。