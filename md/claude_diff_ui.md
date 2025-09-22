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
@..\..\..\..\..\mnt\d\Users\viaco\idea\plugin\claude_plugin\src\main\kotlin\Test.java#L3 测试claude code 修改代码后的差异对比框， 修改代码看看会不会弹出差异对比框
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
需要建立一个真实可用的MCP服务器连接到Claude Code，然后Claude Code才能调用官方插件的MCP工具
官方插件的反编译代码
[decompiled_source](../decompiled_source)

官方的架构是：
* MCPService: 只是管理mcpServerInfos的Map，并不直接创建ToolManager
   MCPService 到底是个什么？
   非常关键的代码是： final LockFileJsonContent lockFile = LockFileUtil.INSTANCE.createLockFile(this.port, this.project);
   也就是要创建读取.lock文件 也就是跟ClaudeCodeServer 部分功能重叠
   [MCPService.kt](../src/main/kotlin/com/anthropic/code/plugin/claude_plugin/service/MCPService.kt)
   [ClaudeCodeServer.kt](../src/main/kotlin/com/anthropic/code/plugin/claude_plugin/startup/ClaudeCodeServer.kt)
   [McpServerInfo.kt](../src/main/kotlin/com/anthropic/code/plugin/claude_plugin/service/McpServerInfo.kt)
   要重新设计，尽量靠近官方插件的架构，MCPService和McpServerInfo 不要使用简化版要使用完整版
* McpServerInfo: 包含Server、ToolManager、NotificationManager
* ToolManager: 独立创建，然后放到McpServerInfo中
lock文件是示例：55335.lock 的内容如下
[samp_lock_55335.lock](samp_lock_55335.lock)
4.如何检查是否真的启动了真实可用的MCP服务器，如何检查是否真的增加了mcp 工具：ToolManager》DiffTools 绑定成功)。
由于/mcp 命令无法查看这个MCPService 所以很难让人信服他的确是个mcp. 会不会只是个类MCP服务器而已？
也许是隐藏式的mcp,因为依赖websocket 以及claude code cli 的内部idea 插件函数支持，所以它干脆黑盒操作了。
要说是个mcp 插件更像是个websocket 服务器, 
calude code cli 通过lock 文件建立链接后进行通讯，实现服务器发送内容，cli根据业务需求智能的调用内部函数发起对比差异等功能。

关注的日志：
`收到Claude Code消息:`
有这个日志证明触发了cli 的ide 插件函数。

回答您的核心问题

Q: 如何检查是否真的启动了真实可用的MCP服务器？
A: 现在通过MCPDiagnosticAction可以全面检查MCP服务器状态，包括端口、认证令牌、Lock文件和连接就绪状态。

Q: 如何检查是否真的增加了MCP工具？
A: 诊断工具会验证所有7个官方工具的注册状态，显示注册完成率和具体的工具列表。
在IDE中选择"工具 → MCP服务诊断"

Q: 这是真的MCP还是类MCP服务器？
A: 这确实是"隐藏式MCP"架构 - 虽然不会出现在/mcp命令中，但它实现了完整的MCP协议，通过WebSocket与Claude Code CLI直接通信，并使用标准的Lock文件发现机制。

Q: 为什么 /mcp不显示官方工具
A: 
特权通道：官方插件使用直接集成而非标准MCP发现
性能优化：避免重复的工具协商开销
安全考虑：减少攻击面，防止未授权工具调用

Q:我想问官方插件是在接受,拒绝,关闭,打开差异对话框后都会发消息给claude code cli.而我们的程序有没有发
这是一个关键问题。从我刚才的实现来看，我确实在Accept和Reject按钮的处理中添加了响应发送：
- Accept时发送：continuation?.resume(createSuccessResponse("Changes accepted and applied successfully"))
- Reject时发送：continuation?.resume(createSuccessResponse("Changes rejected"))

但是需要检查：
1. 我们是否正确发送了消息给Claude Code CLI
2. 消息格式是否正确
3. 是否覆盖了所有的操作场景（打开、接受、拒绝、关闭）

#### 分析官方插件的mcp工具
[claude-code-jetbrains-plugin-0.1.11-beta.jar](../.res/claude-code-jetbrains-plugin-0.1.11-beta.jar)
[decompiled_source](../decompiled_source)
[jar1](../decompiled_jars/class/jar1)

## 官方插件MCP工具架构分析与开发计划

### 分析结果总览

基于对官方Claude Code插件（v0.1.11-beta）反编译源码的深入分析，发现以下关键架构：

#### 1. 整体MCP工具架构
```
ToolManager (主入口)
├── DiffTools      - 差异对比工具
├── FileTools      - 文件操作工具  
├── EditorTools    - 编辑器工具
└── DiagnosticTools - 诊断工具
```

#### 2. 官方工具清单

**FileTools** (4个工具):
- `close_tab` - 关闭IDE标签页
- `openFile` - 打开指定文件  
- `open_files` - 批量打开文件
- `get_all_opened_file_paths` - 获取所有已打开文件路径

**EditorTools** (1个工具):
- `reformat_file` - 格式化指定文件

**DiagnosticTools** (1个工具):
- `getDiagnostics` - 获取诊断信息

**DiffTools** (1个工具):
- `openDiff` - 在IDE中打开差异对比

#### 3. 关键参数模型

**OpenFileArgs** (最复杂的参数模型):
```kotlin
@Serializable
data class OpenFileArgs(
    val filePath: String,           // 文件绝对路径
    val preview: Boolean = false,   // 预览模式
    val startText: String? = null,  // 起始文本定位
    val endText: String? = null,    // 结束文本定位
    val selectToEndOfLine: Boolean = false,  // 选择到行尾
    val makeFrontmost: Boolean = false       // 置于前台
)
```

其他参数模型：`OpenDiffToolArgs`, `CloseTabToolArgs`, `OpenFilesInEditorArgs`, `ReformatFileArgs`, `GetDiagnosticsArgs`, `NoArgs`

### 开发计划（按优先级）

#### 🚀 阶段1：基础设施搭建（高优先级）
1. **MCP Server SDK集成**
   - 集成真正的`io.modelcontextprotocol.kotlin.sdk.server.Server`
   - 实现标准MCP协议支持
   - 建立工具注册机制

2. **参数模型定义**
   - 创建所有官方兼容的`@Serializable`数据类
   - 实现序列化/反序列化支持
   - 建立schema生成机制

3. **工具架构统一**
   - 采用官方的单例模式（`object` + `INSTANCE`）
   - 标准化`addTools`方法签名
   - 统一错误处理机制

#### 🔧 阶段2：核心工具实现（高优先级）
1. **FileTools完整实现**
   ```kotlin
   object FileTools {
       fun addTools(project: Project, mcpServer: Server) {
           mcpServer.addTool("openFile", ...) { handleOpenFile(project, it) }
           mcpServer.addTool("close_tab", ...) { handleCloseTab(project, it) }
           mcpServer.addTool("open_files", ...) { handleOpenFiles(project, it) }
           mcpServer.addTool("get_all_opened_file_paths", ...) { handleGetOpenedFiles(project, it) }
       }
   }
   ```

2. **EditorTools实现**
   - 实现`reformat_file`工具
   - 支持各种文件类型的格式化
   - 集成IntelliJ的代码格式化API

3. **DiagnosticTools实现**
   - 实现`getDiagnostics`工具
   - 支持错误、警告、信息级别诊断
   - 返回标准化的诊断信息格式

#### 🎨 阶段3：差异对比增强（中优先级）
1. **DiffTools官方兼容**
   - 对齐`OpenDiffToolArgs`参数模型
   - 实现官方兼容的差异对比界面
   - 支持Accept/Reject按钮功能

2. **差异对比UI增强**
   - 基于IntelliJ DiffAPI实现
   - 集成Claude特定操作按钮
   - 支持代码应用和回滚

#### 🔄 阶段4：高级功能（低优先级）
1. **通知系统**
   - 实现`NotificationManager`
   - 支持at_mentioned、selection_changed等通知
   - 集成IDE事件监听

2. **智能代码定位**
   - 基于`startText`/`endText`的文本定位
   - 支持模糊匹配算法
   - 错误处理和降级策略

### 技术实现要点

#### 1. 工具注册模式
```kotlin
// 官方标准注册方式
mcpServer.addTool(
    name = "openFile",
    description = "Opens the specified file in the IDE", 
    inputSchema = ToolModelsKt.argsClassToToolInputSchema(OpenFileArgs::class),
    handler = { args -> handleOpenFile(project, args) }
)
```

#### 2. 错误处理标准
```kotlin
// MCP标准错误响应
fun createMCPError(code: Int, message: String) = JsonObject().apply {
    addProperty("jsonrpc", "2.0")
    add("error", JsonObject().apply {
        addProperty("code", code)
        addProperty("message", message)
    })
}
```

#### 3. 异步处理架构
- 所有工具调用使用Kotlin协程
- UI操作确保在EDT线程执行
- 支持工具调用的取消和超时

### 开发里程碑

**Week 1-2**: 基础设施 + FileTools
**Week 3-4**: EditorTools + DiagnosticTools  
**Week 5-6**: DiffTools增强 + 集成测试
**Week 7-8**: 高级功能 + 性能优化

### 预期收益
1. **完全兼容**: 与官方Claude Code CLI完全兼容
2. **功能完整**: 支持所有7个官方MCP工具
3. **用户体验**: 提供原生IDE集成体验
4. **扩展性**: 便于后续功能扩展和维护

这个分析和计划确保我们能够实现一个功能完整、架构合理的MCP工具系统，为Claude Code用户提供完整的IDE集成体验。





