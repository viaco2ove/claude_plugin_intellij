## 官方Claude Code插件差异对比实现分析

### 概述
一般来说Claude Code CLI只会在终端输出代码片段，但是Claude Code插件会打开一个专门的差异对比窗口，显示代码差异并提供接受(Accept)和拒绝(Reject)按钮，让用户可以选择性地应用AI建议的代码修改。

### 官方插件架构分析

#### 1. 核心组件架构
基于对官方插件(版本0.1.11-beta)反编译代码的分析，差异对比功能由以下核心组件实现：

```
com.anthropic.code.plugin.mcp.tools.
├── DiffTools.class                     // 主要的差异对比工具类
├── DiffViewerExtension.class           // IntelliJ差异对比查看器扩展  
├── OpenDiffToolArgs.class              // 差异对比工具参数(支持Kotlin序列化)
└── 复杂的回调层次结构:
    ├── DiffTools$addTools$1.class
    ├── DiffTools$addTools$1$1$applyAction$1.class     // 接受操作回调
    ├── DiffTools$addTools$1$1$rejectAction$1.class    // 拒绝操作回调
    ├── DiffTools$addTools$1$1$applyDiff$2.class       // 应用差异回调
    └── DiffTools$addTools$1$1$1$fileClosed$1.class    // 文件关闭回调
```
分析官方是如何实现差异对比的
核心：
1.IntelliJ差异对比查看器扩展，
2.分析claude code cli 是如何调用DiffViewerExtension的，这个非常重要


#### 2. IntelliJ集成机制
官方插件通过标准的IntelliJ扩展点进行集成：

**plugin.xml中的关键配置：**
```xml
<extensions defaultExtensionNs="com.intellij">
    <diff.DiffExtension implementation="com.anthropic.code.plugin.mcp.tools.DiffViewerExtension" />
</extensions>
```

这说明官方插件通过`diff.DiffExtension`扩展点将自定义逻辑注入到IntelliJ原生的差异对比框架中。

#### 3. MCP工具集成
从类名推断，差异对比功能被实现为MCP(Model Context Protocol)工具：
- 工具名称推测为 `openDiff` 或类似
- 参数通过`OpenDiffToolArgs`类定义
- 支持Kotlin序列化(`$$serializer`类)
- 与Claude Code CLI通过MCP协议进行通信

#### 4. 用户交互流程推测
```
1. Claude Code CLI 发送差异对比请求(MCP工具调用)
2. IntelliJ插件接收OpenDiffToolArgs参数  
3. DiffViewerExtension创建增强的差异对比窗口
4. 用户在差异窗口中看到:
   - 原始代码 vs 建议修改的代码
   - Accept/Reject 按钮或类似控件
5. 用户操作触发相应回调:
   - applyAction$1: 接受修改，应用到文件
   - rejectAction$1: 拒绝修改  
   - fileClosed$1: 处理窗口关闭事件
6. 插件将结果反馈给Claude Code CLI
```
#### 测试官方插件功能
1.如何触发差异对比
```
public class Test {
public static void main(String[] args) {
System.out.println("Hello, World!");
}
}
```
@..\..\..\..\..\mnt\d\Users\viaco\idea\plugin\claude_plugin\src\main\kotlin\Test.java#L3 测试claude code 修改代码后的差异对比框
![img.png](img.png)

2.官方插件的mcp 与其他mcp 是否是一样的
输入：
/mcp
> /mcp                                                                                                                                                                                                                                                                                                              
⎿  No MCP servers configured. Please run /doctor if this is unexpected. Otherwise, run `claude mcp` or visit https://docs.anthropic.com/en/docs/claude-code/mcp to learn more.
也就是说是看不见官方插件的mcp工具的

官方插件的mcp工具实现
`public final class DiffTools
{
@NotNull
public static final DiffTools INSTANCE;

    private DiffTools() {
    }
    
    public final void addTools(@NotNull final Project project, @NotNull final Server mcpServer, @NotNull final MCPService mcpService) {
        Intrinsics.checkNotNullParameter((Object)project, "project");
        Intrinsics.checkNotNullParameter((Object)mcpServer, "mcpServer");
        Intrinsics.checkNotNullParameter((Object)mcpService, "mcpService");
        mcpServer.addTool("openDiff", "Opens a diff in the IDE", ToolModelsKt.argsClassToToolInputSchema((KClass<?>)Reflection.getOrCreateKotlinClass((Class)OpenDiffToolArgs.class)), (Function2)new DiffTools$addTools.DiffTools$addTools$1(project, mcpService, (Continuation)null));
    }
    
    static {
        INSTANCE = new DiffTools();
    }
}`
mcpServer.addTool 是什么意思？是MCP（Model Context Protocol）服务器向Claude注册一个可用工具的方法？
真的是这个意思吗？

3.官方插件的mcp工具是如何让claude code 知道可以调用的
`public final class ToolManager
{
@NotNull
private final MCPService mcpService;

    public ToolManager(@NotNull final MCPService mcpService) {
        Intrinsics.checkNotNullParameter((Object)mcpService, "mcpService");
        this.mcpService = mcpService;
    }
    
    public final void addTools(@NotNull final Project project, @NotNull final Server mcpServer) {
        Intrinsics.checkNotNullParameter((Object)project, "project");
        Intrinsics.checkNotNullParameter((Object)mcpServer, "mcpServer");
        DiffTools.INSTANCE.addTools(project, mcpServer, this.mcpService);
        FileTools.INSTANCE.addTools(project, mcpServer);
        EditorTools.INSTANCE.addTools(project, mcpServer);
        DiagnosticTools.INSTANCE.addTools(project, mcpServer, this.mcpService);
    }
}
`

#### 分析官方插件的mcp工具
[claude-code-jetbrains-plugin-0.1.11-beta.jar](../.res/claude-code-jetbrains-plugin-0.1.11-beta.jar)
[decompiled_source](../decompiled_source)
[jar1](../decompiled_jars/class/jar1)

分析decompiled_source文件夹的反编译后的官方插件源码。然后制订实现官方插件的mcp工具功能开发计划





