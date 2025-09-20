# IntelliJ插件开发常见问题解决指南

## 🚨 JDK/Java配置问题

### 问题1: instrumentCode任务失败
**错误信息**: `C:\Users\viaco\.jdks\ms-17.0.15\Packages does not exist.`

**原因**: Gradle尝试使用有问题的Microsoft OpenJDK路径

**解决方案**:
1. ✅ **已修复**: 在`gradle.properties`中添加了IDEA JBR路径配置
2. 清理构建缓存: `./gradlew clean`
3. 重新构建: `./gradlew buildPlugin`

### 问题2: Java版本不匹配
**错误信息**: `Dependency requires at least JVM runtime version 17`

**解决方案**:
- 确保使用JDK 17+
- 检查`JAVA_HOME`环境变量
- 在IDEA中设置正确的项目JDK

## 🛠️ 构建问题解决步骤

### 步骤1: 验证JDK配置
```bash
# 检查当前Java版本
java -version

# 检查JAVA_HOME
echo $JAVA_HOME  # Linux/Mac
echo %JAVA_HOME% # Windows
```

### 步骤2: 清理并重新构建
```bash
# 在项目根目录执行
./gradlew clean
./gradlew buildPlugin
```

### 步骤3: 如果仍然失败
1. 删除`.gradle`目录
2. 删除`build`目录  
3. 重新导入项目到IDEA
4. 确认项目设置中的JDK版本

## 🔧 IDEA中的解决方案

### 方式1: 通过IDEA Gradle工具窗口
1. 打开`Gradle`工具窗口
2. 点击刷新按钮(🔄)重新同步
3. 执行`clean`任务
4. 执行`buildPlugin`任务

### 方式2: 检查IDEA项目设置
1. `File` → `Project Structure`
2. `Project Settings` → `Project`
3. 确认`SDK`设置为JDK 17+
4. `Platform Settings` → `SDKs`
5. 验证JDK路径正确

### 方式3: Gradle设置检查
1. `File` → `Settings` → `Build, Execution, Deployment` → `Build Tools` → `Gradle`
2. 确认`Gradle JVM`设置正确
3. 选择`Project SDK`或具体的JDK路径

## 📋 测试构建成功的标志

构建成功时你会看到：
```
BUILD SUCCESSFUL in XXs
```

并且在`build/distributions/`目录下生成：
```
claude_plugin-1.0-SNAPSHOT.zip
```

## 🎯 下一步行动计划

1. **等待重新构建完成**
2. **如果构建成功**: 继续按照`DEBUG_TEST_GUIDE.md`测试
3. **如果仍然失败**: 检查错误信息并参考本指南

## 💡 预防措施

为避免类似问题：
1. 始终使用稳定的JDK版本（推荐OpenJDK 17或21）
2. 在`gradle.properties`中明确配置Java路径
3. 定期清理构建缓存
4. 保持IDEA和Gradle插件版本最新

## 🆘 如果问题持续

如果问题仍然存在：
1. 查看完整的错误堆栈跟踪：`./gradlew buildPlugin --stacktrace`
2. 启用详细输出：`./gradlew buildPlugin --info`
3. 检查是否有其他Java进程占用相关资源
4. 考虑重启IDEA和系统

---

**更新**: 已在`gradle.properties`中配置IDEA JBR路径，应该解决JDK路径问题。