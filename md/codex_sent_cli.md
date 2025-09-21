# Codex CLI 通信与用法（修订版）
为了实现给已打开的Codex CLI的终端 发送文件和代码片段

Codex CLI 容易误解的概念（针对通信）
[codex_cli.md](codex_cli.md)

CodexService 的问题：
错误的使用了codex exec 命令，一次性使用有个鸟用，而且直接codex exec是会报错的
错误的codex 交互模式 ,并不能codex ‘message’ 这样发送信息

codex 交互模式 stdin/stdou ， 压根就不算什么交互模式。实际上就是往命令台输入内容
标记好那个终端是活动的 codex 终端，往终端输入内容就是了
不选选内容，就@filename  
代码片段就 @filename +L几到L几 + 去空格的代码片段内容
例如：md\codex_sent_cli.md#L11-13  。。。

真正的解决方案
1.终端法，直接在codex 标签页填入终端标题（下拉框选中已打开的终端），发送时直接发送到这个终端就可以了
点击“codex 终端”时自动选中这个终端
@filename  代码片段就 @filename + 去空格的代码片段内容

核心代码：sendToSelectedTerminal 要找到终端，然后发送数据给终端

     * 环境:IntelliJ 2025.1
     * 给打开codex 的终端发送文件信息和代码片段信息，目的是模仿calude code 插件的的发送到Claude Code 方法
     * 发送到Claude Code 的比较依赖claude code cli 本身的支持的。主要是通过webscoket +mcp + claude code[beta]插件定义协议  实现的：
[ide_claude_connect.md](ide_claude_connect.md)
     * codex 貌似没有这样的机制，所以尝试直接向终端发送信息


2.猜想也许可以实现：点击codex 终端时打开一个具备读取websocket 服务器数据的codex终端，然后把数据发送给codex 终端
暂时发现比较难实现。

先尝试方法1
。。。-》sendToSelectedTerminal-》sendToTerminalByTitleSafe
idea 插件，sendToTerminalByTitleSafe 试图 给打开的终端的codex 终端发送消息。然后弹框提示发送成功，结果是终端什么也没有
原因分析代码没有针对IntelliJ 2025.1 进行开发用了不适合这个版本的方式进行发送
关键问题和实现步骤：
1.有一个很重要的问题codex 终端的输入框是否能插入发送的内容
    理论上可行，实际不知道先跳过
2.根据标题找到终端
 一切的开端：根据标题找到终端
3.测试手动打卡的终端和点击“codex 终端”打开的终端都是什么终端引擎类型什么具体的类，是否可以发送信息到输入框
 测试结果：
2025-09-20 16:57:24,603 [ 167451]   INFO - #com.anthropic.code.plugin.claude_plugin.TerminalHelper - 开始查找终端，目标标题: 'Local'
2025-09-20 16:57:24,603 [ 167451]   INFO - #com.anthropic.code.plugin.claude_plugin.TerminalHelper - 终端内容管理器中共有 4 个标签页
2025-09-20 16:57:24,603 [ 167451]   INFO - #com.anthropic.code.plugin.claude_plugin.TerminalHelper - 检查终端[0]: 显示名称='Local', 标签名称='Local', 工具提示='null'
2025-09-20 16:57:24,603 [ 167451]   INFO - #com.anthropic.code.plugin.claude_plugin.TerminalHelper - 找到匹配的终端: 'Local'
2025-09-20 16:57:24,603 [ 167451]   INFO - #com.anthropic.code.plugin.claude_plugin.TerminalHelper - 已激活终端: 'Local'
2025-09-20 16:57:24,603 [ 167451]   INFO - #com.anthropic.code.plugin.claude_plugin.TerminalHelper - 终端管理器中共有 4 个终端widget
2025-09-20 16:57:24,603 [ 167451]   INFO - #com.anthropic.code.plugin.claude_plugin.TerminalHelper - --- 终端Widget[0] 详细信息 ---
2025-09-20 16:57:24,603 [ 167451]   INFO - #com.anthropic.code.plugin.claude_plugin.TerminalHelper - Widget类型: com.intellij.terminal.JBTerminalWidget$TerminalWidgetBridge
2025-09-20 16:57:24,603 [ 167451]   INFO - #com.anthropic.code.plugin.claude_plugin.TerminalHelper - Widget字符串: com.intellij.terminal.JBTerminalWidget$TerminalWidgetBridge@4ffef68a
2025-09-20 16:57:24,604 [ 167452]   INFO - #com.anthropic.code.plugin.claude_plugin.TerminalHelper - Widget类的所有方法: [addNotification, addTerminationCallback, connectToSession, connectToTty, dispose, equals, getClass, getComponent, getPreferredFocusableComponent, getSession, getShellCommand, getTermSize, getTerminalSizeInitializedFuture, getTerminalTitle, getTtyConnector, getTtyConnectorAccessor, hasFocus, hashCode, notify, notifyAll, requestFocus, sendCommandToExecute, setCursorVisible, setShellCommand, toString, wait, writePlainMessage]
2025-09-20 17:03:15,210 [ 518058]   INFO - #com.anthropic.code.plugin.claude_plugin.TerminalHelper - --- 终端Widget[3] 详细信息 ---
2025-09-20 17:03:15,210 [ 518058]   INFO - #com.anthropic.code.plugin.claude_plugin.TerminalHelper - Widget类型: com.intellij.terminal.JBTerminalWidget$TerminalWidgetBridge
2025-09-20 17:03:15,210 [ 518058]   INFO - #com.anthropic.code.plugin.claude_plugin.TerminalHelper - Widget字符串: com.intellij.terminal.JBTerminalWidget$TerminalWidgetBridge@2278f987
2025-09-20 17:03:15,210 [ 518058]   INFO - #com.anthropic.code.plugin.claude_plugin.TerminalHelper - Widget类的所有方法: [addNotification, addTerminationCallback, connectToSession, connectToTty, dispose, equals, getClass, getComponent, getPreferredFocusableComponent, getSession, getShellCommand, getTermSize, getTerminalSizeInitializedFuture, getTerminalTitle, getTtyConnector, getTtyConnectorAccessor, hasFocus, hashCode, notify, notifyAll, requestFocus, sendCommandToExecute, setCursorVisible, setShellCommand, toString, wait, writePlainMessage]
2025-09-20 17:03:15,210 [ 518058]   INFO - #com.anthropic.code.plugin.claude_plugin.TerminalHelper - executeCommand方法数量: 0

结果就是无论任何方式打开的都是 TerminalWidgetBridge
4.发送到终端和发送到运行了codex 命令的终端是否等同的概念
测试结果：
普通终端的测试结果：
``` 
。。。
java.lang.Throwable: 所有发送方法都失败了`
从错误日志可以看出，由于模块的访问限制，无法通过反射调用TerminalWidgetBridge的方法
``` 

``` 
1. 移除了反射调用 - 避免了访问权限问题
2. 优先使用 ShellTerminalWidget.executeCommand - 如果widget是ShellTerminalWidget实例，直接调用executeCommand方法
3. 尝试TTY连接器 - 通过获取TTY连接器来写入数据
4. 尝试Session stdin - 通过会话的标准输入流发送数据
5. 添加详细日志 - 分析每种方法的可用性和失败原因
```
成功发送到终端

codex 终端发送：
成功发送到codex2终端
不能成功发送到Codex Terminal (2)终端
我重新打开codex2，Codex Terminal，Codex Terminal (2)
我重新打开codex2 是普通终端输入codex 后的终端
Codex Terminal，Codex Terminal (2) 是点击“codex 终端”打开的终端
我下拉框选中的是Codex Terminal. 然后结果是错误的发送到了codex2

问题点是idea 本身没有精准发送到终端的能力。它是发送到终端的同时终端要激活（获得焦点）才能真正发送。
无法通过TTY名称匹配正确的Widget，所有Widget返回相同的'Local'名。
sendMessageToWidget 前必须打印终端标题用于验证是否发送到对于的终端！！！
结论：发送到终端的实现非常困难源于idea 的发送逻辑混乱
val allWidgets = terminalManager.terminalWidgets.toList()
这个获取的Widget 列表得到的结果非常怪异
不要使用反射去获取标题,改成as TerminalWidget（查看JBTerminalWidget TerminalWidgetBridge 是个私有类继承了TerminalWidget接口 ）
`
val widgetjavaClass = widget.javaClass
val widgetjavaClassName = widget.javaClass.name
if(widgetjavaClassName == "com.intellij.terminal.JBTerminalWidget\$TerminalWidgetBridge"){
var widgetBridge = widget as TerminalWidget
var widgetBridgeTitle = widgetBridge.terminalTitle.defaultTitle
logger.info("Widget[$index] 标题: '$widgetBridgeTitle'")
}`

结论就是toList 会导致乱序，传入的contentIndex 变得没意义
Local，Codex Terminal，Codex Terminal (2) -》Codex Terminal (2), Local, Codex Terminal
关键改进：
- 忽略可能错误的contentIndex，完全依靠标题精确匹配
- 在日志中明确警告toList乱序问题
- 显示所有可用终端标题帮助调试
- 使用您发现的TerminalWidget.terminalTitle.defaultTitle方法

5.日志输出，codex 标签页的Codex 通信日志 显示一些关键信息给插件使用者

实现步骤：
1.根据标题找到终端
2.查看是什么终端引擎类型什么具体的类
3.sendToTerminalByTitleSafe 把message 发送到终端

