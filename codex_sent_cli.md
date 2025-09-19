# Codex CLI 通信与用法（修订版）
为了实现给已打开的Codex CLI的终端 发送文件和代码片段

Codex CLI 容易误解的概念（针对通信）
[codex_cli.md](codex_cli.md)

CodexService 的问题：
错误的使用了codex exec 命令，一次性使用有个鸟用，而且直接codex exec是会报错的
错误的codex 交互模式 ,并不能codex ‘message’ 这样发送信息

codex 交互模式 stdin/stdou ， 压根就不算什么交互模式。实际上就是往命令台输入内容
标记好那个终端是活动的 codex 终端，往终端输入内容就是了
@filename  代码片段就 @filename + 去空格的代码片段内容

真正的解决方案
1.终端法，直接在codex 标签页填入终端标题（下拉框选中已打开的终端），发送时直接发送到这个终端就可以了
点击“codex 终端”时自动选中这个终端
@filename  代码片段就 @filename + 去空格的代码片段内容

2.猜想也许可以实现：点击codex 终端时打开一个具备读取websocket 服务器数据的codex终端，然后把数据发送给codex 终端
暂时发现比较难实现。