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
