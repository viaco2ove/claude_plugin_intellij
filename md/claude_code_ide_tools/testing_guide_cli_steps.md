# Claude Code CLI 测试执行补充说明（配套 testing_guide）
[claude_code_plugin_features.md](claude_code_plugin_features.md)
本补充文档给出如何在 Claude Code CLI 中实际操作执行 testing_guide.md 各条用例的具体步骤与话术。适用于已安装插件并能在 IDE 中启动 MCP 服务的场景。

## 0. 前置条件与快速开始
- 启动测试 IDE：
  - Windows: `.\\gradlew.bat runIde`
  - macOS/Linux: `./gradlew runIde`
- 在 IDE 中确认插件启动并显示 WebSocket/MCP 服务器端口（工具窗口或日志）。
- 在“测试项目”的根目录打开终端并运行：`claude-code`
- 在 CLI 中执行：`/ide` → 选择与当前项目目录匹配的 IDE 实例（确保 CLI 的 cwd 与 IDE 项目根一致）。
- 可选自检：插件里的刷新状态按钮。

故障排查：
- `/ide` 无可用 IDE：检查插件是否运行、cwd 是否匹配项目根、是否存在 `~/.claude/ide/{port}_{hash}.lock`（Windows: `%USERPROFILE%\\.claude\\ide\\...`）。
- 已连接但无工具？
- 本身就是没有工具实际是监听cli 通过websocket发送指令，所以工具窗口里没有显示。

## 1. CLI 通用操作方法
- 说明：IDE 设置面板新增“Codex：附带选中代码内容（默认仅发送路径与行号）”。关闭（默认）时，仅插入 `@路径` 或 `@路径#L起-止` 到 CLI 输入框；开启后会在两行空行后附带选中代码正文。无论开关状态如何，插入文本末尾均不包含换行，避免自动发送。
- 文件引用：`@相对路径[#L起-止]`
  - 仅文件：`@src/main/java/TestClass.java`
  - 带行号：`@src/main/java/TestClass.java#L10-20`
  - 绝对路径亦可，但推荐相对路径以便跨系统一致性。
- 交互方式：在 CLI 会话中用自然语言下达指令（CLI 触发 LLM → LLM 触发 IDE MCP 工具）。
- 验证方式：
  - IDE 观察 UI（文件打开/标签页/定位/差异对比/格式化）。
  - CLI 观察回执（确认、错误、状态）与 。
  - 必要时查看 IDE 插件工具窗口/日志核对工具调用。

## 2. 用例到 CLI 操作映射（速查表）

下列编号对应 `testing_guide.md` 中的测试用例编号。

1.1 MCP 服务器启动（CLI 侧验证）
- 打开一个项目会自动启动 MCP 服务器，
- 等待ide connected状态

1.2 CLI 连接到插件
- 理论上会自动连接上，连不上可以尝试手动链接
- `claude-code` → `/ide` → 选择与当前项目目录匹配的实例
- 期望：
- 等待cli 出现 ide connected状态
- MCP 服务器会收到状态 initialized/已连接，可执行基本操作。
- 收到Claude Code消息: {"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{"roots":{}},"clientInfo":{"name":"claude-code","version":"1.0.96"}},"jsonrpc":"2.0","id":0}...
- 收到Claude Code消息: {"method":"tools/list","jsonrpc":"2.0","id":1}...
- tools/list->官方插件使用MCP SDK 可以自动处理tools/list请求  
  MCP SDK 到底是什么，为什么不用？
-   🎯 MCP SDK 是什么
- 官方标准：Anthropic与JetBrains合作的Kotlin MCP实现
- 自动化：提供自动工具注册、协议处理、schema生成
- 版本：最新版本0.6.0，依赖Ktor框架
- 
  │ │ 推荐方案                                                                                                                                                                                                                                                                                                     │ │
  │ │                                                                                                                                                                                                                                                                                                              │ │
  │ │ 保持当前的混合架构：                                                                                                                                                                                                                                                                                         │ │
  │ │ - ✅ 使用类似MCP SDK的addToolAPI模式                                                                                                                                                                                                                                                                          │  │
  │ │ - ✅ 工具注册表跟踪已注册工具                                                                                                                                                                                                                                                                                 │  │
  │ │ - ✅ tools/list自动从注册表生成响应                                                                                                                                                                                                                                                                           │  │
  │ │ - ✅ 备用手动工具列表机制                                                                                                                                                                                                                                                                                     │  │
  │ │ - ✅ 与官方插件功能完全一致                                                                                                                                                                                                                                                                                   │  │
  │ │                                                                                                                                                                                                                                                                                                              │ │
  │ │ 这样既获得了MCP SDK的核心优势（自动工具发现），又避免了复杂性和依赖问题。

2.1 打开文件（openFile）
- 输入：`@src/main/java/TestClass.java`，或“打开 @src/main/java/TestClass.java 并置前”。
- 期望：IDE 打开并聚焦该文件。
- 实测：没有效果
  我怀疑这些功能都不是那么容易就可以调试的。都是claude code 在后台处理的压根就没有ui交互
- 结论无法测试，都是黑盒操作
2.2 打开并定位文本
- 无法测试，都是黑盒操作

2.3 批量打开（open_files）
- 无法测试，都是黑盒操作

2.4 列出已打开文件（get_all_opened_file_paths）
- 无法测试，都是黑盒操作

2.5 关闭标签页（close_tab）
- 无法测试，都是黑盒操作

3.1 格式化文件（reformat_file）
- 无法测试，都是黑盒操作

4.1 差异比较（标准格式 openDiff）
- 指令：“修改 @src/main/java/TestClass.java 输出hello world 1”。
- 期望：弹出 diff 窗口，左右展示正确，标签名匹配。


5.1 全局诊断（getDiagnostics）
- 收集IDE中的代码问题：错误、警告、信息等
- 无法测试，都是黑盒操作
- 这个偶尔会看见会触发
  收到Claude Code消息: {"method":"tools/call","params":{"name":"getDiagnostics","arguments":{}},"jsonrpc":"2.0","id":9}...
  从日志看到的调用模式：
  1. Line 93-105: 在 openDiff 操作后自动调用（单文件诊断）
  2. Line 106-121: 紧接着又调用了全局诊断
  3. Line 124-139: 过了几秒又调用了一次全局诊断
  
**5.2 单文件诊断（getDiagnostics with uri）
- 无法测试，都是黑盒操作

6.1 SendToClaudeAction 联动
- IDE 中选中代码 → 触发 “Send to Claude”。
- 若 CLI 未运行：在项目根运行 `claude-code` 并执行 `/ide` 后重试。
- 期望：CLI 收到 @mention 与上下文；焦点可切换到 Claude 终端。

6.2 OpenClaudeInTerminalAction 联动
- 从 IDE 触发动作 → 若需要手动，则 `claude-code` → `/ide`。
- 期望：IDE 终端工具窗口/外部 CLI 均显示连接成功。

7.1 @ 提及通知（AtMentionedNotification）
- 这是当你在 IDE 中选择代码并点击 "Send to Claude" 时，插件自动发送给 Claude Code CLI 的通知。
- 期望：IDE 自动打开并定位；通知含正确时间戳。

8.1 无效路径错误处理
- 无法测试，都是黑盒操作

8.2 权限错误处理
- 无法测试，都是黑盒操作

9.1 大文件性能
- 无法测试，都是黑盒操作

9.2 批量操作性能
- 无法测试，都是黑盒操作

10.1 多文件类型兼容
- 无法测试，都是黑盒操作

10.2 多项目类型兼容
- 无法测试，都是黑盒操作

## 3. 常用 CLI 命令与格式附录
- 启动：`claude-code`
- 连接：`/ide`
- 自检：插件里的刷新状态按钮


关联文档：
- `md/ide_claude_connect_back.md`（/ide 工作原理、目录匹配、锁文件）
- `md/claude_code_ide_tools/mcp_protocol_reference.md`（MCP 初始化与工具调用、initialized 状态）
- `md/claude_code_ide_tools/claude_code_plugin_features.md`（MCP 服务与通知机制）

## 4. 最终验证清单（CLI 视角）
- `claude-code` → 服务器收到initialized；插件里的刷新状态按钮有活跃链接。
- cli 里显示状态为 ide connected。
- 打开/批量打开/列出/关闭标签页符合预期。
- 格式化执行并符合 IDE 风格；逻辑不变。
- 差异对比在 IDE 正确展示左右内容与标签名。
- 诊断（全局/单文件）与 IDE 一致。
- IDE Actions 联动：SendToClaude/OpenClaudeInTerminal 与 CLI 对应状态正确。
- @mention 驱动 IDE 自动打开与定位。
- 错误处理：无效路径/权限问题提示清晰且无崩溃。
- 性能：大文件与批量操作在设定阈值内完成，IDE 响应稳定。
