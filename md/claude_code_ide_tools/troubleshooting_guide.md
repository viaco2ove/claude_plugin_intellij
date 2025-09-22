# Claude Code Plugin 故障排除指南

基于反编译源码分析的常见问题解决方案。

## 常见问题分类

### 1. 连接问题

#### 问题 1.1: Claude CLI 无法连接到插件
**症状**:
- Claude CLI 启动后显示 "No IDE connection found"
- 插件日志显示没有客户端连接

**可能原因**:
1. MCP 服务器未启动
2. 端口被占用
3. 锁文件损坏或不存在
4. 认证令牌无效

**解决方案**:

**步骤 1: 检查服务器状态**
```bash
# 检查端口占用
netstat -an | grep 55335-55400

# 查看 IDE 日志
tail -f ~/.cache/JetBrains/IntelliJIdea2025.1/log/idea.log
```

**步骤 2: 清理锁文件**
```bash
# 删除所有锁文件
rm -rf ~/.claude/ide/*.lock

# 重启 IntelliJ IDEA
```

**步骤 3: 手动检查连接**
```python
import websocket
import json

def test_connection(port):
    try:
        ws = websocket.create_connection(f"ws://localhost:{port}/mcp")
        print(f"端口 {port} 连接成功")
        ws.close()
        return True
    except Exception as e:
        print(f"端口 {port} 连接失败: {e}")
        return False

# 测试端口范围
for port in range(55335, 55340):
    test_connection(port)
```

#### 问题 1.2: 连接频繁断开
**症状**:
- 连接建立后很快断开
- 日志显示 "Connection closed unexpectedly"

**可能原因**:
1. 网络不稳定
2. 认证令牌过期
3. 服务器内存不足
4. 防火墙阻断

**解决方案**:
```bash
# 1. 检查系统资源
top -p $(pgrep -f "IntelliJ")

# 2. 检查防火墙设置 (Windows)
netsh advfirewall firewall show rule name="IntelliJ IDEA"

# 3. 增加连接超时时间
# 在 IDE 启动参数中添加:
-Dide.websocket.timeout=30000
```

### 2. 认证问题

#### 问题 2.1: 认证失败
**症状**:
- 连接建立但工具调用被拒绝
- 错误消息: "Not authenticated"

**诊断步骤**:
```bash
# 1. 检查锁文件内容
cat ~/.claude/ide/*.lock | jq .

# 2. 验证令牌格式
echo "<token>" | base64 -d | wc -c  # 应该是 64 字节
```

**解决方案**:
```bash
# 1. 重新生成认证令牌
rm ~/.claude/ide/*.lock
# 重启 IDE 让插件重新生成锁文件

# 2. 手动验证认证
curl -H "Authorization: Bearer <token>" \
     -H "Upgrade: websocket" \
     -H "Connection: Upgrade" \
     "http://localhost:55335/mcp"
```

### 3. 工具调用问题

#### 问题 3.1: openFile 工具无响应
**症状**:
- 调用 openFile 后文件未打开
- 无错误消息返回

**排查步骤**:
1. **检查文件路径**:
```bash
# 验证文件存在且可读
ls -la "/absolute/path/to/file.java"
file "/absolute/path/to/file.java"
```

2. **检查权限**:
```bash
# 检查 IDE 进程权限
ps aux | grep IntelliJ
lsof -p <idea_pid> | grep "/path/to/file"
```

3. **启用详细日志**:
```kotlin
// 在 IDE 启动参数中添加
-Dlogback.configurationFile=debug-logback.xml
```

**解决方案**:
```json
// 确保使用绝对路径
{
  "name": "openFile",
  "arguments": {
    "filePath": "/Users/username/project/src/Main.java"  // 绝对路径
  }
}

// 而不是相对路径
{
  "name": "openFile", 
  "arguments": {
    "filePath": "src/Main.java"  // 错误：相对路径
  }
}
```

#### 问题 3.2: openDiff 不显示差异
**症状**:
- openDiff 调用成功但未显示差异窗口
- 或显示空白差异

**可能原因**:
1. EDT (Event Dispatch Thread) 阻塞
2. 内容格式问题
3. DiffManager 初始化失败

**解决方案**:
```kotlin
// 确保在 EDT 中执行 UI 操作
ApplicationManager.getApplication().invokeAndWait {
    DiffManager.getInstance().showDiff(project, request)
}

// 检查内容编码
val originalBytes = originalContent.toByteArray(Charsets.UTF_8)
val modifiedBytes = modifiedContent.toByteArray(Charsets.UTF_8)
```

#### 问题 3.3: getDiagnostics 返回空结果
**症状**:
- 文件明显有错误但诊断返回空

**排查步骤**:
```kotlin
// 检查 DaemonCodeAnalyzer 状态
val analyzer = DaemonCodeAnalyzer.getInstance(project)
val isRunning = analyzer.isRunning()

// 强制重新分析
analyzer.restart()
```

### 4. 性能问题

#### 问题 4.1: 大文件操作缓慢
**症状**:
- 打开或格式化大文件（>1MB）很慢
- IDE 出现冻结

**优化方案**:
```kotlin
// 异步处理大文件
scope.launch(Dispatchers.IO) {
    val content = file.readText()
    withContext(Dispatchers.EDT) {
        // UI 操作
    }
}

// 分块处理
val chunkSize = 1024 * 1024  // 1MB 块
content.chunked(chunkSize).forEach { chunk ->
    // 处理块
}
```

#### 问题 4.2: 内存泄漏
**症状**:
- IDE 内存使用持续增长
- 长时间使用后性能下降

**监控和修复**:
```bash
# 监控内存使用
jcmd <idea_pid> GC.run
jcmd <idea_pid> VM.memory_usage

# 生成堆转储
jcmd <idea_pid> GC.dump /tmp/heap.hprof
```

```kotlin
// 及时清理资源
override fun dispose() {
    try {
        webSocketServer?.stop()
        activeConnections.clear()
        scope.cancel()
    } catch (e: Exception) {
        logger.error("清理资源失败", e)
    }
}
```

### 5. 兼容性问题

#### 问题 5.1: IntelliJ 版本不兼容
**症状**:
- 插件加载失败
- API 调用异常

**检查兼容性**:
```xml
<!-- plugin.xml 检查 -->
<idea-version since-build="251.0" until-build="251.*"/>

<!-- 检查 API 变更 -->
<depends>com.intellij.modules.platform</depends>
<depends>com.intellij.modules.lang</depends>
```

#### 问题 5.2: Kotlin/Java 版本冲突
**症状**:
- 编译错误
- 运行时类型转换异常

**解决方案**:
```kotlin
// 检查运行时版本
val kotlinVersion = KotlinVersion.CURRENT
val javaVersion = System.getProperty("java.version")
logger.info("Kotlin: $kotlinVersion, Java: $javaVersion")

// 使用兼容的 API
@Suppress("UNCHECKED_CAST")
val service = project.getService(MCPService::class.java)
```

### 6. 日志分析

#### 关键日志位置
```bash
# IntelliJ IDEA 日志
~/.cache/JetBrains/IntelliJIdea2025.1/log/idea.log

# 插件专用日志 (如果配置)
~/.cache/JetBrains/IntelliJIdea2025.1/log/claude-plugin.log

# 系统日志 (Linux)
/var/log/syslog

# Windows 事件日志
eventvwr.msc
```

#### 有用的日志模式
```bash
# 搜索连接相关问题
grep -i "websocket\|connection\|mcp" idea.log

# 搜索认证问题  
grep -i "auth\|token\|permission" idea.log

# 搜索工具调用问题
grep -i "tool\|openfile\|diff" idea.log

# 搜索错误和异常
grep -E "(ERROR|Exception|Failed)" idea.log
```

### 7. 诊断工具

#### 自定义诊断脚本
```python
#!/usr/bin/env python3
import os
import json
import subprocess
import socket

def check_claude_plugin_health():
    """检查 Claude 插件健康状态"""
    
    print("=== Claude Code Plugin 诊断 ===\n")
    
    # 1. 检查锁文件
    claude_dir = os.path.expanduser("~/.claude/ide")
    if os.path.exists(claude_dir):
        lock_files = [f for f in os.listdir(claude_dir) if f.endswith('.lock')]
        print(f"锁文件数量: {len(lock_files)}")
        for lock_file in lock_files:
            with open(os.path.join(claude_dir, lock_file)) as f:
                lock_data = json.load(f)
                port = lock_data.get('port')
                print(f"  - {lock_file}: 端口 {port}")
                
                # 测试端口连通性
                sock = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
                result = sock.connect_ex(('localhost', port))
                sock.close()
                status = "可用" if result == 0 else "不可用"
                print(f"    端口状态: {status}")
    else:
        print("锁文件目录不存在")
    
    # 2. 检查进程
    try:
        result = subprocess.run(['pgrep', '-f', 'IntelliJ'], 
                              capture_output=True, text=True)
        if result.stdout:
            print(f"\nIntelliJ 进程: {result.stdout.strip()}")
        else:
            print("\nIntelliJ 未运行")
    except FileNotFoundError:
        print("\n无法检查进程状态 (pgrep 未找到)")
    
    # 3. 检查网络
    for port in range(55335, 55340):
        sock = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        result = sock.connect_ex(('localhost', port))
        sock.close()
        if result == 0:
            print(f"端口 {port}: 监听中")
            break
    else:
        print("未找到监听的端口")

if __name__ == "__main__":
    check_claude_plugin_health()
```

#### WebSocket 连接测试器
```javascript
// websocket_test.js
const WebSocket = require('ws');

function testMCPConnection(port) {
    const ws = new WebSocket(`ws://localhost:${port}/mcp`);
    
    ws.on('open', () => {
        console.log(`连接到端口 ${port} 成功`);
        
        // 发送初始化消息
        const initMsg = {
            jsonrpc: "2.0",
            id: "1",
            method: "initialize", 
            params: {
                protocolVersion: "2024-11-05",
                capabilities: {}
            }
        };
        
        ws.send(JSON.stringify(initMsg));
    });
    
    ws.on('message', (data) => {
        console.log('收到消息:', data.toString());
        ws.close();
    });
    
    ws.on('error', (error) => {
        console.log(`端口 ${port} 连接失败:`, error.message);
    });
}

// 测试端口范围
for (let port = 55335; port < 55340; port++) {
    testMCPConnection(port);
}
```

### 8. 预防措施

#### 开发最佳实践
1. **资源管理**: 始终在 try-catch-finally 中清理资源
2. **异步处理**: 长时间操作使用协程避免阻塞 EDT
3. **错误处理**: 详细记录错误信息和上下文
4. **版本兼容**: 使用 API 版本检查避免兼容性问题

#### 监控建议
1. **性能监控**: 定期检查内存和 CPU 使用
2. **连接监控**: 实现连接健康检查
3. **日志轮转**: 避免日志文件过大
4. **自动重启**: 检测到异常时自动重启服务

这个故障排除指南涵盖了 Claude Code 插件使用过程中可能遇到的各种问题，提供了系统性的诊断和解决方案。