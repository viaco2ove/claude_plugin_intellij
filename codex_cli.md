# Codex CLI 容易误解的概念（针对通信）
- codex exec 启一个子进程，读入一次提示（参数或 stdin），跑完代理的一轮决策→产出结果→进程退出。没有保持会话上下文，进程用完就关
 exec 支持把你的提示作为输入（长提示用 - 从 stdin 读），支持设定工作根目录 -C，支持沙箱/审批策略（-s/-a），支持 --json 事件输出便于程序解析。
 也能加 --skip-git-repo-check 解决非 Git 目录限制。对“选中代码→生成一次分析结果”的 IDE 动作****
 错误认知：以为这样是可以发消息到已存在的进程的，但实际是会启动一个新进程，并把提示作为参数传给它。
 

- codex proto 建立长连接
  https://developers.openai.com/codex  没有介绍这个到底是个什么东西
  https://github.com/openai/codex/issues/3447

  codex --help
  看到的是
  proto： Run the Protocol stream via stdin/stdout [aliases: p]
  协议
  通过stdin/stdout运行协议流[别名：p]
  错误认知：以为这是个简单的双向输入输出，

- 交互模式 就是直接运行codex 命令，会进入一个 TTY 界面，

- 结论codex 压根不支持对已存在的codex 终端进行发送文件和代码片段的功能