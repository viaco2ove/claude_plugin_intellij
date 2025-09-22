- 项目名称:claude_plugin（模仿claude code 官方插件的claude code idea 加强工具）
- 环境:IntelliJ 2025.1
- IntelliJ IDEA IU-251.26927.53 (Microsoft OpenJDK 17.0.15)
- Gradle: bundledPlugin:org.jetbrains.plugins.terminal:IC-251.23774.435
- 注意jdk版本，gradlew 版本，kt 版本,IntelliJ 版本
- gradlew 命令执行方式
- 例如.\gradlew.bat build，不能通过
- Bash(cd "D:\Users\viaco\idea\plugin\claude_plugin" && .\gradlew.bat build)
  来执行，而是直接在Windows命令提示符中执行：
  D:\Users\viaco\idea\plugin\claude_plugin>.\gradlew.bat build
- 改为bash(cmd ...)
  Bash(cmd /c "D:\Users\viaco\idea\plugin\claude_plugin\gradlew.bat runIde --stacktrace")
- 已反编译的claude code 官方插件代码
  [claude-code-jetbrains-plugin-0.1.11-beta.jar](../.res/claude-code-jetbrains-plugin-0.1.11-beta.jar)
  [decompiled_source](../decompiled_source)
  [jar1](../decompiled_jars/class/jar1)

- 文件尽量不要放到根目录下
* test文件 全部写到tests文件夹下
* report 文件全部写到report文件夹下
* md 文件全部写到md文件夹下