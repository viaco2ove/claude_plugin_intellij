package com.anthropic.code.plugin.claude_plugin

import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindowManager
import com.intellij.terminal.ui.TerminalWidget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jetbrains.plugins.terminal.ShellTerminalWidget
import org.jetbrains.plugins.terminal.TerminalToolWindowManager

object TerminalHelper {
    private val logger = Logger.getInstance(TerminalHelper::class.java)

    fun sendToTerminalByTitle(project: Project, terminalTitle: String, message: String): TerminalResult {
        return try {
            logger.info("发送消息到终端'$terminalTitle': ${message.take(50)}...")
            
            if (!isTerminalPluginAvailable(project)) {
                return TerminalResult.NO_TERMINAL_PLUGIN
            }
            
            val terminalManager = TerminalToolWindowManager.getInstance(project)
            val toolWindow = terminalManager.toolWindow
            
            if (toolWindow == null || !toolWindow.isAvailable) {
                return TerminalResult.NO_ACTIVE_TERMINAL
            }
            
            // 直接使用ShellTerminalWidget执行命令
            val shellWidgets = terminalManager.terminalWidgets.filterIsInstance<ShellTerminalWidget>()
            if (shellWidgets.isNotEmpty()) {
                val widget = shellWidgets.first()
                widget.executeCommand(message)
                logger.info("成功执行命令")
                return TerminalResult.SUCCESS
            }
            
            // 通过ContentManager激活指定终端
            val contentManager = toolWindow.contentManager
            for (i in 0 until contentManager.contentCount) {
                val content = contentManager.getContent(i)
                if (content != null) {
                    val displayName = content.displayName ?: content.tabName ?: ""
                    if (displayName.contains(terminalTitle, ignoreCase = true)) {
                        contentManager.setSelectedContent(content)
                        val activeWidgets = terminalManager.terminalWidgets.filterIsInstance<ShellTerminalWidget>()
                        if (activeWidgets.isNotEmpty()) {
                            activeWidgets.first().executeCommand(message)
                            return TerminalResult.SUCCESS
                        }
                    }
                }
            }
            
            TerminalResult.ERROR("未找到可执行的终端")
            
        } catch (e: Exception) {
            logger.error("发送失败", e)
            TerminalResult.ERROR("发送失败: ${e.message}")
        }
    }

    fun getAllTerminalTitles(project: Project): Map<String, Any> {
        return try {
            if (!isTerminalPluginAvailable(project)) {
                return emptyMap()
            }
            
            val terminalManager = TerminalToolWindowManager.getInstance(project)
            val titleMap = mutableMapOf<String, Any>()
            
            val toolWindow = terminalManager.toolWindow
            if (toolWindow != null) {
                val contentManager = toolWindow.contentManager
                for (i in 0 until contentManager.contentCount) {
                    val content = contentManager.getContent(i)
                    if (content != null) {
                        val displayName = content.displayName ?: content.tabName ?: "终端 ${i + 1}"
                        titleMap[displayName] = content.component
                    }
                }
            }
            
            titleMap
        } catch (e: Exception) {
            logger.error("获取终端列表失败", e)
            emptyMap()
        }
    }

    private fun isTerminalPluginAvailable(project: Project): Boolean {
        return try {
            val toolWindowManager = ToolWindowManager.getInstance(project)
            val terminalToolWindow = toolWindowManager.getToolWindow("Terminal")
            terminalToolWindow != null && terminalToolWindow.isAvailable
        } catch (e: Exception) {
            false
        }
    }

    fun checkTerminalAvailability(project: Project): TerminalAvailability {
        return try {
            if (!isTerminalPluginAvailable(project)) {
                TerminalAvailability.NO_PLUGIN
            } else {
                val terminalManager = TerminalToolWindowManager.getInstance(project)
                val toolWindow = terminalManager.toolWindow
                when {
                    toolWindow == null -> TerminalAvailability.NOT_AVAILABLE
                    !toolWindow.isAvailable -> TerminalAvailability.NOT_AVAILABLE
                    else -> TerminalAvailability.READY
                }
            }
        } catch (e: Exception) {
            TerminalAvailability.ERROR
        }
    }

    fun activateTerminalWindow(project: Project): Boolean {
        return try {
            val terminalManager = TerminalToolWindowManager.getInstance(project)
            val toolWindow = terminalManager.toolWindow
            if (toolWindow != null && toolWindow.isAvailable) {
                if (!toolWindow.isActive) {
                    toolWindow.activate(null)
                }
                true
            } else {
                false
            }
        } catch (e: Exception) {
            false
        }
    }

    fun createNewTerminalWithCommand(project: Project, command: String, tabName: String): Any? {
        return try {
            logger.info("开始创建新终端，标签名: $tabName")
            
            // 1. 基础检查
            if (!isTerminalPluginAvailable(project)) {
                logger.error("终端插件不可用")
                showUserFriendlyError(project, "终端插件不可用", "请确保Terminal插件已启用")
                return null
            }
            
            val terminalManager = TerminalToolWindowManager.getInstance(project)
            if (terminalManager == null) {
                logger.error("无法获取TerminalToolWindowManager实例")
                showUserFriendlyError(project, "终端管理器不可用", "请重启IDE并重试")
                return null
            }
            
            val toolWindow = terminalManager.toolWindow
            if (toolWindow == null) {
                logger.error("无法获取终端工具窗口")
                showUserFriendlyError(project, "终端窗口不可用", "请手动打开Terminal窗口")
                return null
            }
            
            if (!toolWindow.isAvailable) {
                logger.error("终端工具窗口不可用")
                // 尝试激活终端插件
                try {
                    val toolWindowManager = com.intellij.openapi.wm.ToolWindowManager.getInstance(project)
                    val terminalToolWindow = toolWindowManager.getToolWindow("Terminal")
                    if (terminalToolWindow != null) {
                        terminalToolWindow.show(null)
                        Thread.sleep(500)
                        if (terminalToolWindow.isAvailable) {
                            logger.info("成功激活终端工具窗口")
                        }
                    }
                } catch (e: Exception) {
                    logger.warn("尝试激活终端失败: ${e.message}")
                }
                
                if (!toolWindow.isAvailable) {
                    showUserFriendlyError(project, "终端不可用", "请检查Terminal插件是否正常工作")
                    return null
                }
            }
            
            // 2. 确保在EDT线程中执行UI操作
            return createTerminalSafely(terminalManager, toolWindow, project, command, tabName)
            
        } catch (e: Exception) {
            logger.error("创建终端时发生异常: ${e.message}", e)
            showUserFriendlyError(project, "创建终端失败", "详细信息: ${e.message}")
            null
        }
    }
    
    /**
     * 显示用户友好的错误信息
     */
    private fun showUserFriendlyError(project: Project, title: String, message: String) {
        try {
            com.intellij.openapi.ui.Messages.showErrorDialog(
                project,
                "$message\n\n建议解决方案：\n" +
                "1. 检查Terminal插件是否启用\n" +
                "2. 重启IntelliJ IDEA\n" +
                "3. 手动打开Terminal窗口后重试\n" +
                "4. 检查IDE版本兼容性",
                title
            )
        } catch (e: Exception) {
            logger.warn("显示错误对话框失败: ${e.message}")
        }
    }
    
    /**
     * 显示终端发送失败的用户友好错误
     */
    private fun showTerminalSendError(project: Project, terminalTitle: String, error: TerminalResult) {
        try {
            val errorMessage = when (error) {
                is TerminalResult.NO_TERMINAL_PLUGIN -> {
                    "未检测到Terminal插件\n\n" +
                    "解决方案：\n" +
                    "1. 在 File → Settings → Plugins 中启用Terminal插件\n" +
                    "2. 重启 IDE 并重试"
                }
                is TerminalResult.NO_ACTIVE_TERMINAL -> {
                    "未找到活跃的终端\n\n" +
                    "解决方案：\n" +
                    "1. 打开 View → Tool Windows → Terminal\n" +
                    "2. 创建一个新的终端会话\n" +
                    "3. 确保终端窗口可见且正常工作"
                }
                is TerminalResult.ERROR -> {
                    "发送到终端 '$terminalTitle' 失败\n\n" +
                    "错误详情：${error.message}\n\n" +
                    "解决方案：\n" +
                    "1. 检查终端名称是否正确\n" +
                    "2. 尝试在终端中手动执行命令\n" +
                    "3. 重新启动终端会话\n" +
                    "4. 检查 IntelliJ 版本是否支持 (2025.1+)"
                }
                else -> "未知错误"
            }
            
            com.intellij.openapi.ui.Messages.showErrorDialog(
                project,
                errorMessage,
                "终端发送失败"
            )
        } catch (e: Exception) {
            logger.warn("显示终端发送错误对话框失败: ${e.message}")
        }
    }
    
    /**
     * 记录详细的调试信息以便问题排查
     */
    private fun logDetailedDebugInfo(project: Project, terminalTitle: String, message: String) {
        logger.info("✨ === 终端发送调试信息 ====")
        logger.info("🎯 目标终端: '$terminalTitle'")
        logger.info("📝 发送消息: '${message.take(50)}${if (message.length > 50) "..." else ""}'")
        logger.info("🏠 项目路径: ${project.basePath}")
        logger.info("🔧 IntelliJ 版本: ${com.intellij.openapi.application.ApplicationInfo.getInstance().fullVersion}")
        
        try {
            val terminalManager = TerminalToolWindowManager.getInstance(project)
            val toolWindow = terminalManager.toolWindow
            
            logger.info("📊 终端管理器状态:")
            logger.info("  - 管理器存在: ${terminalManager != null}")
            logger.info("  - 工具窗口存在: ${toolWindow != null}")
            logger.info("  - 工具窗口可用: ${toolWindow?.isAvailable ?: false}")
            logger.info("  - 工具窗口激活: ${toolWindow?.isActive ?: false}")
            logger.info("  - 终端Widget数量: ${terminalManager.terminalWidgets.size}")
            
            val contentManager = toolWindow?.contentManager
            if (contentManager != null) {
                logger.info("  - 终端标签页数量: ${contentManager.contentCount}")
                for (i in 0 until contentManager.contentCount) {
                    val content = contentManager.getContent(i)
                    val displayName = content?.displayName ?: "<无名称>"
                    logger.info("    [$i] '$displayName'")
                }
            }
            
        } catch (e: Exception) {
            logger.warn("获取调试信息失败: ${e.message}")
        }
        
        logger.info("✨ === 调试信息结束 ====")
    }
    
    /**
     * 在EDT线程中安全地创建终端
     */
    private fun createTerminalSafely(
        terminalManager: TerminalToolWindowManager,
        toolWindow: com.intellij.openapi.wm.ToolWindow,
        project: Project,
        command: String,
        tabName: String
    ): Any? {
        val result = arrayOfNulls<Any>(1)
        val exception = arrayOfNulls<Exception>(1)
        
        try {
            // 在EDT线程中同步执行终端创建
            com.intellij.openapi.application.ApplicationManager.getApplication().invokeAndWait {
                try {
                    logger.info("在EDT线程中激活终端工具窗口")
                    toolWindow.activate(null)
                    
                    // 等待工具窗口完全激活
                    Thread.sleep(500)
                    
                    val workingDirectory = project.basePath ?: System.getProperty("user.dir")
                    logger.info("工作目录: $workingDirectory")
                    
                    // 尝试使用现代API创建终端
                    val newWidget = createTerminalWidgetSafely(terminalManager, workingDirectory, tabName)
                    if (newWidget != null) {
                        logger.info("成功创建终端Widget: $newWidget")
                        result[0] = newWidget
                    } else {
                        logger.error("创建终端Widget返回null")
                    }
                    
                } catch (e: Exception) {
                    logger.error("EDT线程中创建终端异常", e)
                    exception[0] = e
                }
            }
            
            // 检查是否有异常
            if (exception[0] != null) {
                throw exception[0]!!
            }
            
            val widget = result[0]
            if (widget != null) {
                // 在后台线程中执行命令
                executeCommandSafely(widget, command)
                return widget
            } else {
                logger.error("终端Widget创建失败")
                return null
            }
            
        } catch (e: Exception) {
            logger.error("安全创建终端失败", e)
            return null
        }
    }
    
    /**
     * 安全地创建终端Widget，包含多种降级方案
     * 专门针对IntelliJ 2025.1+优化
     */
    private fun createTerminalWidgetSafely(
        terminalManager: TerminalToolWindowManager,
        workingDirectory: String,
        tabName: String
    ): Any? {
        logger.info("开始创建终端Widget，工作目录: $workingDirectory, 标签: $tabName")
        
        // 方法1: 完全避免终端创建，直接使用现有终端
        try {
            logger.info("方法1: 优先使用现有终端避免创建问题")
            val existingWidgets = terminalManager.terminalWidgets.filterIsInstance<ShellTerminalWidget>()
            if (existingWidgets.isNotEmpty()) {
                logger.info("✅ 找到现有终端，数量: ${existingWidgets.size}")
                return existingWidgets.first()
            }
        } catch (e: Exception) {
            logger.warn("方法1失败: ${e.message}")
        }
        
        // 方法2: 激活终端窗口，等待系统自动创建终端
        try {
            logger.info("方法2: 激活终端窗口等待自动创建")
            val toolWindow = terminalManager.toolWindow
            if (toolWindow != null && toolWindow.isAvailable) {
                // 首先确保终端窗口显示
                if (!toolWindow.isVisible) {
                    toolWindow.show(null)
                    Thread.sleep(300)
                }
                
                // 激活终端窗口
                toolWindow.activate(null)
                Thread.sleep(500)
                
                // 检查是否有终端自动创建
                val widgets = terminalManager.terminalWidgets.filterIsInstance<ShellTerminalWidget>()
                if (widgets.isNotEmpty()) {
                    logger.info("✅ 激活后找到终端Widget，数量: ${widgets.size}")
                    return widgets.first()
                }
                
                // 尝试点击终端窗口的内容区域来触发创建
                val contentManager = toolWindow.contentManager
                if (contentManager.contentCount > 0) {
                    val content = contentManager.getContent(0)
                    if (content != null) {
                        contentManager.setSelectedContent(content)
                        Thread.sleep(300)
                        
                        val newWidgets = terminalManager.terminalWidgets.filterIsInstance<ShellTerminalWidget>()
                        if (newWidgets.isNotEmpty()) {
                            logger.info("✅ 选中内容后找到终端Widget")
                            return newWidgets.first()
                        }
                    }
                }
            }
        } catch (e: Exception) {
            logger.warn("方法2失败: ${e.message}")
        }
        
        // 方法3: 使用新的createShellWidget API (IntelliJ 2025.1+推荐)
        try {
            logger.info("方法3: 使用新的createShellWidget API")
            val widget = terminalManager.createShellWidget(workingDirectory, tabName, true, true)
            if (widget != null) {
                logger.info("✅ createShellWidget成功")
                return widget
            }
        } catch (e: NoSuchMethodError) {
            logger.warn("createShellWidget方法不存在，尝试旧API")
            
            // 降级到旧的API
            try {
                logger.info("降级: 尝试createLocalShellWidget")
                @Suppress("DEPRECATION")
                val widget = terminalManager.createLocalShellWidget(workingDirectory, null)
                if (widget != null) {
                    logger.info("✅ createLocalShellWidget成功")
                    return widget
                }
            } catch (e2: NoSuchMethodError) {
                logger.warn("createLocalShellWidget方法也不存在，API已完全移除")
            } catch (e2: Exception) {
                logger.warn("createLocalShellWidget失败: ${e2.message}")
            }
        } catch (e: Exception) {
            logger.warn("createShellWidget失败: ${e.message}")
        }
        
        // 方法4: 使用反射尝试新的API
        try {
            logger.info("方法4: 使用反射尝试现代终端API")
            
            // 尝试获取TerminalTabController或类似的新API
            val toolWindow = terminalManager.toolWindow
            if (toolWindow != null) {
                val contentManager = toolWindow.contentManager
                
                // 尝试通过反射创建新的终端session
                try {
                    val createSessionMethod = terminalManager.javaClass.getDeclaredMethod("createSession")
                    createSessionMethod.isAccessible = true
                    val session = createSessionMethod.invoke(terminalManager)
                    
                    if (session != null) {
                        logger.info("✅ 通过反射创建session成功")
                        Thread.sleep(500)
                        
                        val widgets = terminalManager.terminalWidgets.filterIsInstance<ShellTerminalWidget>()
                        if (widgets.isNotEmpty()) {
                            return widgets.last()
                        }
                    }
                } catch (e: NoSuchMethodException) {
                    logger.warn("createSession方法不存在")
                } catch (e: Exception) {
                    logger.warn("反射调用失败: ${e.message}")
                }
                
                // 尝试其他可能的方法名
                try {
                    val methodNames = arrayOf("newSession", "addSession", "openTerminal", "createTerminal")
                    for (methodName in methodNames) {
                        try {
                            val method = terminalManager.javaClass.getDeclaredMethod(methodName)
                            method.isAccessible = true
                            val result = method.invoke(terminalManager)
                            if (result != null) {
                                logger.info("✅ 成功调用方法: $methodName")
                                Thread.sleep(300)
                                val widgets = terminalManager.terminalWidgets.filterIsInstance<ShellTerminalWidget>()
                                if (widgets.isNotEmpty()) {
                                    return widgets.last()
                                }
                            }
                        } catch (e: NoSuchMethodException) {
                            // 忽略方法不存在的异常
                        }
                    }
                } catch (e: Exception) {
                    logger.warn("尝试其他方法失败: ${e.message}")
                }
            }
        } catch (e: Exception) {
            logger.warn("方法4失败: ${e.message}")
        }
        
        // 方法5: 最后的fallback - 返回null但提供友好的错误信息
        logger.error("所有终端创建方法都失败了")
        logger.error("这可能是因为：")
        logger.error("1. IntelliJ 2025.1+版本的Terminal API发生了重大变化")
        logger.error("2. 插件缓存问题导致API不兼容")
        logger.error("3. 终端插件被禁用或不可用")
        logger.error("4. 权限问题或环境配置问题")
        logger.error("建议用户手动打开终端窗口，插件将尝试使用现有终端")
        
        return null
    }
    
    /**
     * 安全地执行终端命令
     */
    private fun executeCommandSafely(widget: Any, command: String) {
        try {
            // 等待终端完全初始化
            Thread.sleep(1000)
            
            logger.info("准备执行命令: $command")
            
            // 优先使用新的TerminalWidget API
            if (widget is TerminalWidget) {
                widget.sendCommandToExecute(command)
                logger.info("✅ 通过TerminalWidget.sendCommandToExecute执行命令成功")
            }
            // 兼容旧的ShellTerminalWidget
            else if (widget is ShellTerminalWidget) {
                widget.executeCommand(command)
                logger.info("✅ 通过ShellTerminalWidget.executeCommand执行命令成功")
            }
            // 使用反射方法
            else {
                try {
                    val sendCommandMethod = widget.javaClass.getMethod("sendCommandToExecute", String::class.java)
                    sendCommandMethod.invoke(widget, command)
                    logger.info("✅ 通过反射sendCommandToExecute执行命令成功")
                } catch (e: NoSuchMethodException) {
                    val executeCommandMethod = widget.javaClass.getMethod("executeCommand", String::class.java)
                    executeCommandMethod.invoke(widget, command)
                    logger.info("✅ 通过反射executeCommand执行命令成功")
                }
            }
            
        } catch (e: Exception) {
            logger.error("执行命令失败: ${e.message}", e)
        }
    }

    /**
     * 环境:IntelliJ 2025.1
     * 给打开codex 的终端发送文件信息和代码片段信息，目的是模仿calude code 插件的的发送到Claude Code 方法
     * 发送到Claude Code 的比较依赖claude code cli 本身的支持的。主要是通过webscoket +mcp 实现的
     * codex 貌似没有这样的机制，所以尝试直接向终端发送信息
     * 更健壮的按标题发送：直接使用终端API执行命令
     */
    fun sendToTerminalByTitleSafe(project: Project, terminalTitle: String, message: String): TerminalResult {
        return try {
            logger.info("开始发送消息到终端'$terminalTitle': ${message.take(50)}...")
            
            // 记录详细的调试信息
            logDetailedDebugInfo(project, terminalTitle, message)
            
            if (!isTerminalPluginAvailable(project)) {
                logger.warn("终端插件不可用")
                return TerminalResult.NO_TERMINAL_PLUGIN
            }
            
            val terminalManager = TerminalToolWindowManager.getInstance(project)
            val toolWindow = terminalManager.toolWindow
            
            if (toolWindow == null || !toolWindow.isAvailable) {
                logger.warn("终端工具窗口不可用")
                return TerminalResult.NO_ACTIVE_TERMINAL
            }
            
            // 步骤1: 根据标题找到终端
            logger.info("开始查找终端，目标标题: '$terminalTitle'")
            val contentManager = toolWindow.contentManager
            logger.info("终端内容管理器中共有 ${contentManager.contentCount} 个标签页")
            
            var foundContent: com.intellij.ui.content.Content? = null
            for (i in 0 until contentManager.contentCount) {
                val content = contentManager.getContent(i)
                if (content != null) {
                    val displayName = content.displayName ?: content.tabName ?: "终端 ${i + 1}"
                    logger.info("检查终端[$i]: 显示名称='$displayName', 标签名称='${content.tabName}', 工具提示='${content.description}'")
                    
                    // 改进的匹配逻辑：支持模糊匹配和大小写不敏感
                    if (displayName.contains(terminalTitle, ignoreCase = true) || 
                        (content.tabName?.contains(terminalTitle, ignoreCase = true) == true)) {
                        logger.info("找到匹配的终端: '$displayName'")
                        foundContent = content
                        break
                    }
                }
            }
            
            if (foundContent == null) {
                logger.error("未找到标题包含 '$terminalTitle' 的终端")
                return TerminalResult.ERROR("未找到目标终端 '$terminalTitle'")
            }
            
            // 步骤2: 查看是什么终端引擎类型什么具体的类
            analyzeTerminalDetails(terminalManager, foundContent)
            
            // 步骤3: 找到匹配内容的索引，然后发送消息到对应的widget
            val contentIndex = findContentIndex(contentManager, foundContent)
            logger.info("找到目标终端内容索引: $contentIndex")
            
            // 在EDT线程中激活终端，然后在后台线程发送消息
            return activateTerminalAndSend(terminalManager, contentManager, foundContent, contentIndex, terminalTitle, message)
        } catch (e: com.intellij.openapi.progress.ProcessCanceledException) {
            throw e
        } catch (e: Exception) {
            logger.error("按标题发送失败", e)
            val errorResult = TerminalResult.ERROR("发送失败: ${e.message}")
            // showTerminalSendError(project, terminalTitle, errorResult) // 暂时禁用，避免重复显示
            return errorResult
        }
    }
    
    /**
     * 分析终端的详细信息
     */
    private fun analyzeTerminalDetails(terminalManager: TerminalToolWindowManager, content: com.intellij.ui.content.Content) {
        logger.info("=== 开始分析终端详细信息 ===")
        
        // 分析content组件
        val component = content.component
        logger.info("Content组件类型: ${component?.javaClass?.name}")
        logger.info("Content组件字符串: $component")
        
        // 分析终端widgets
        val allWidgets = terminalManager.terminalWidgets
        logger.info("终端管理器中共有 ${allWidgets.size} 个终端widget")
        
        allWidgets.forEachIndexed { index, widget ->
            logger.info("--- 终端Widget[$index] 详细信息 ---")
            logger.info("Widget类型: ${widget.javaClass.name}")
            logger.info("Widget字符串: $widget")
            
            // 检查是否是ShellTerminalWidget
            if (widget is ShellTerminalWidget) {
                logger.info("这是一个ShellTerminalWidget实例")
                try {
                    logger.info("是否有焦点: ${safeHasFocus(widget)}")
                    
                    // 尝试获取更多信息
                    val terminalDisplay = widget.terminalDisplay
                    logger.info("终端显示器类型: ${terminalDisplay?.javaClass?.name}")
                    
                } catch (e: Exception) {
                    logger.warn("获取ShellTerminalWidget详细信息时出错: ${e.message}")
                }
            }
            
            // 使用反射获取更多信息
            try {
                val clazz = widget.javaClass
                logger.info("Widget类的所有方法: ${clazz.methods.map { it.name }.distinct().sorted()}")
                
                // 检查是否有executeCommand方法
                val executeCommandMethods = clazz.methods.filter { it.name == "executeCommand" }
                logger.info("executeCommand方法数量: ${executeCommandMethods.size}")
                executeCommandMethods.forEach { method ->
                    logger.info("executeCommand方法签名: ${method.parameterTypes.contentToString()} -> ${method.returnType}")
                }
                
            } catch (e: Exception) {
                logger.warn("反射分析Widget时出错: ${e.message}")
            }
        }
        
        logger.info("=== 终端详细信息分析完成 ===")
    }

    private fun safeHasFocus(widget: ShellTerminalWidget): Boolean {
        return try { widget.hasFocus() } catch (_: Throwable) { false }
    }
    
    /**
     * 发送消息到指定的终端
     */
    private fun sendMessageToSpecificTerminal(terminalManager: TerminalToolWindowManager, targetContent: com.intellij.ui.content.Content, message: String): TerminalResult {
        return try {
            logger.info("开始发送消息到指定终端: '${targetContent.displayName}'")
            
            val allWidgets = terminalManager.terminalWidgets
            logger.info("终端管理器中共有 ${allWidgets.size} 个终端widget")
            
            // 找到与目标内容对应的widget
            val targetWidget = findWidgetForContent(allWidgets, targetContent)
            if (targetWidget != null) {
                logger.info("找到目标widget: ${targetWidget.javaClass.name}")
                return sendMessageToWidget(targetWidget, message, 0)
            } else {
                logger.warn("未找到与目标终端对应的widget，尝试发送到活跃的终端")
                // 如果找不到对应的widget，尝试发送到当前活跃的终端
                return sendMessageToActiveTerminal(terminalManager, message)
            }
            
        } catch (e: Exception) {
            logger.error("发送消息到指定终端时发生错误", e)
            TerminalResult.ERROR("发送失败: ${e.message}")
        }
    }
    
    /**
     * 找到与内容对应的widget
     */
    private fun findWidgetForContent(allWidgets: Set<*>, targetContent: com.intellij.ui.content.Content): Any? {
        // 尝试通过组件匹配
        val targetComponent = targetContent.component
        logger.info("目标内容组件: ${targetComponent?.javaClass?.name}")
        
        for ((index, widget) in allWidgets.toList().withIndex()) {
            try {
                val componentMethod = widget?.javaClass?.getMethod("getComponent")
                val widgetComponent = componentMethod?.invoke(widget)
                logger.info("Widget[$index]组件: ${widgetComponent?.javaClass?.name}")
                
                // 如果组件相同，这就是我们要的widget
                if (widgetComponent == targetComponent || 
                    (widgetComponent != null && targetComponent != null && 
                     widgetComponent.toString().contains(targetComponent.toString().substringAfter("@").take(8)))) {
                    logger.info("找到匹配的widget[$index]通过组件匹配")
                    return widget
                }
            } catch (e: Exception) {
                logger.warn("检查widget[$index]组件时出错: ${e.message}")
            }
        }
        
        // 如果通过组件匹配失败，尝试通过终端标题匹配
        val targetDisplayName = targetContent.displayName
        for ((index, widget) in allWidgets.toList().withIndex()) {
            try {
                val titleMethod = widget?.javaClass?.getMethod("getTerminalTitle")
                val widgetTitle = titleMethod?.invoke(widget) as? String
                logger.info("Widget[$index]标题: '$widgetTitle'")
                
                if (widgetTitle != null && targetDisplayName != null && 
                    widgetTitle.contains(targetDisplayName, ignoreCase = true)) {
                    logger.info("找到匹配的widget[$index]通过标题匹配")
                    return widget
                }
            } catch (e: Exception) {
                logger.warn("检查widget[$index]标题时出错: ${e.message}")
            }
        }
        
        return null
    }
    
    /**
     * 发送消息到活跃的终端
     */
    private fun sendMessageToActiveTerminal(terminalManager: TerminalToolWindowManager, message: String): TerminalResult {
        val allWidgets = terminalManager.terminalWidgets
        logger.info("尝试向活跃终端发送消息，共有 ${allWidgets.size} 个widget")
        
        // 尝试找到有焦点的widget
        for ((index, widget) in allWidgets.toList().withIndex()) {
            try {
                val hasFocusMethod = widget?.javaClass?.getMethod("hasFocus")
                val hasFocus = hasFocusMethod?.invoke(widget) as? Boolean ?: false
                if (hasFocus) {
                    logger.info("找到有焦点的widget[$index]")
                    return sendMessageToWidget(widget, message, index)
                }
            } catch (e: Exception) {
                logger.warn("检查widget[$index]焦点时出错: ${e.message}")
            }
        }
        
        // 如果没有找到有焦点的，使用第一个widget
        if (allWidgets.isNotEmpty()) {
            logger.info("未找到有焦点的widget，使用第一个widget")
            return sendMessageToWidget(allWidgets.first(), message, 0)
        }
        
        return TerminalResult.ERROR("没有可用的终端widget")
    }
    
    /**
     * 发送消息到TerminalWidgetBridge - 针对IntelliJ 2025.1优化
     */
    private fun sendMessageToTerminalWidgetBridge(widget: Any, message: String, index: Int): TerminalResult {
        logger.info("尝试向TerminalWidgetBridge[$index]发送消息")
        
        // 方法1: 检查是否为ReworkedTerminalWidget类型 (IntelliJ 2025.1+)
        if (widget.javaClass.name.contains("ReworkedTerminalWidget")) {
            return sendMessageToReworkedTerminalWidget(widget, message, index)
        }
        
        // 方法2: 使用新的TerminalWidget API (2025.1推荐)
        if (widget is TerminalWidget) {
            try {
                logger.info("检测到TerminalWidget实例，使用sendCommandToExecute")
                widget.sendCommandToExecute(message)
                logger.info("✅ 成功通过TerminalWidget.sendCommandToExecute发送消息到终端[$index]")
                return TerminalResult.SUCCESS
            } catch (e: Exception) {
                logger.warn("TerminalWidget.sendCommandToExecute失败: ${e.message}")
            }
        }
        
        // 方法2: 使用反射调用sendCommandToExecute方法 (降级方案)
        try {
            val sendCommandMethod = widget.javaClass.getMethod("sendCommandToExecute", String::class.java)
            sendCommandMethod.isAccessible = true
            sendCommandMethod.invoke(widget, message)
            logger.info("✅ 成功通过反射sendCommandToExecute发送消息到终端[$index]")
            return TerminalResult.SUCCESS
        } catch (e: Exception) {
            logger.warn("使用反射sendCommandToExecute失败: ${e.message}")
        }
        
        // 方法2: 使用writePlainMessage方法
        try {
            val writeMessageMethod = widget.javaClass.getMethod("writePlainMessage", String::class.java)
            writeMessageMethod.isAccessible = true
            writeMessageMethod.invoke(widget, message + "\n")
            logger.info("✅ 成功通过writePlainMessage发送消息到终端[$index]")
            return TerminalResult.SUCCESS
        } catch (e: Exception) {
            logger.warn("使用writePlainMessage失败: ${e.message}")
        }
        
        // 方法3: 通过TTY连接器发送
        try {
            val ttyConnectorMethod = widget.javaClass.getMethod("getTtyConnector")
            ttyConnectorMethod.isAccessible = true
            val ttyConnector = ttyConnectorMethod.invoke(widget)
            if (ttyConnector != null) {
                logger.info("获取到TTY连接器: ${ttyConnector.javaClass.name}")
                
                // 尝试write方法
                try {
                    val writeMethod = ttyConnector.javaClass.getMethod("write", String::class.java)
                    writeMethod.isAccessible = true
                    writeMethod.invoke(ttyConnector, message + "\n")
                    logger.info("✅ 成功通过TTY连接器write发送消息到终端[$index]")
                    return TerminalResult.SUCCESS
                } catch (e: Exception) {
                    logger.warn("TTY write方法失败: ${e.message}")
                }
                
                // 尝试writeBytes方法
                try {
                    val writeBytesMethod = ttyConnector.javaClass.getMethod("write", ByteArray::class.java)
                    writeBytesMethod.isAccessible = true
                    writeBytesMethod.invoke(ttyConnector, (message + "\n").toByteArray())
                    logger.info("✅ 成功通过TTY连接器writeBytes发送消息到终端[$index]")
                    return TerminalResult.SUCCESS
                } catch (e: Exception) {
                    logger.warn("TTY writeBytes方法失败: ${e.message}")
                }
            }
        } catch (e: Exception) {
            logger.warn("获取TTY连接器失败: ${e.message}")
        }
        
        // 方法4: 通过Session发送
        try {
            val sessionMethod = widget.javaClass.getMethod("getSession")
            sessionMethod.isAccessible = true
            val session = sessionMethod.invoke(widget)
            if (session != null) {
                logger.info("获取到Session: ${session.javaClass.name}")
                
                // 尝试通过session的stdin
                try {
                    val getStdinMethod = session.javaClass.getMethod("getStdin")
                    getStdinMethod.isAccessible = true
                    val stdin = getStdinMethod.invoke(session)
                    if (stdin != null) {
                        val writeMethod = stdin.javaClass.getMethod("write", ByteArray::class.java)
                        writeMethod.isAccessible = true
                        writeMethod.invoke(stdin, (message + "\n").toByteArray())
                        logger.info("✅ 成功通过Session stdin发送消息到终端[$index]")
                        return TerminalResult.SUCCESS
                    }
                } catch (e: Exception) {
                    logger.warn("Session stdin方法失败: ${e.message}")
                }
            }
        } catch (e: Exception) {
            logger.warn("获取Session失败: ${e.message}")
        }
        
        return TerminalResult.ERROR("所有TerminalWidgetBridge发送方法都失败了")
    }
    
    /**
     * 专门处理IntelliJ 2025.1的ReworkedTerminalWidget
     */
    private fun sendMessageToReworkedTerminalWidget(widget: Any, message: String, index: Int): TerminalResult {
        logger.info("处理ReworkedTerminalWidget[$index]: ${widget.javaClass.name}")
        
        // 方法1: 尝试sendCommandToExecute方法 (优先)
        try {
            val sendCommandMethod = widget.javaClass.getMethod("sendCommandToExecute", String::class.java)
            sendCommandMethod.invoke(widget, message)
            logger.info("✅ ReworkedTerminalWidget.sendCommandToExecute成功")
            return TerminalResult.SUCCESS
        } catch (e: Exception) {
            logger.warn("ReworkedTerminalWidget.sendCommandToExecute失败: ${e.message}")
        }
        
        // 方法2: 尝试通过getSession获取会话
        try {
            val sessionMethod = widget.javaClass.getMethod("getSession")
            val session = sessionMethod.invoke(widget)
            if (session != null) {
                logger.info("获取到ReworkedTerminalWidget的Session: ${session.javaClass.name}")
                
                // 尝试发送命令到会话
                return sendCommandToSession(session, message, index)
            }
        } catch (e: Exception) {
            logger.warn("获取ReworkedTerminalWidget Session失败: ${e.message}")
        }
        
        // 方法3: 尝试通过getTtyConnector
        try {
            val ttyMethod = widget.javaClass.getMethod("getTtyConnector")
            val ttyConnector = ttyMethod.invoke(widget)
            if (ttyConnector != null) {
                logger.info("获取到ReworkedTerminalWidget的TTY: ${ttyConnector.javaClass.name}")
                return sendCommandToTty(ttyConnector, message, index)
            }
        } catch (e: Exception) {
            logger.warn("获取ReworkedTerminalWidget TTY失败: ${e.message}")
        }
        
        // 方法4: 尝试writePlainMessage
        try {
            val writeMethod = widget.javaClass.getMethod("writePlainMessage", String::class.java)
            writeMethod.invoke(widget, message + "\n")
            logger.info("✅ ReworkedTerminalWidget.writePlainMessage成功")
            return TerminalResult.SUCCESS
        } catch (e: Exception) {
            logger.warn("ReworkedTerminalWidget.writePlainMessage失败: ${e.message}")
        }
        
        return TerminalResult.ERROR("ReworkedTerminalWidget所有发送方法都失败了")
    }
    
    /**
     * 发送命令到Terminal Session
     */
    private fun sendCommandToSession(session: Any, message: String, index: Int): TerminalResult {
        logger.info("尝试通过Session发送命令: ${session.javaClass.name}")
        
        // 检查Session的所有可用方法
        val sessionMethods = session.javaClass.methods.map { it.name }.distinct().sorted()
        logger.info("Session可用方法: $sessionMethods")
        
        // 方法1: 尝试executeCommand (如果存在)
        try {
            val executeMethod = session.javaClass.getMethod("executeCommand", String::class.java)
            executeMethod.invoke(session, message)
            logger.info("✅ Session.executeCommand成功")
            return TerminalResult.SUCCESS
        } catch (e: NoSuchMethodException) {
            logger.info("Session没有executeCommand方法")
        } catch (e: Exception) {
            logger.warn("Session.executeCommand失败: ${e.message}")
        }
        
        // 方法2: 尝试通过stdin发送
        try {
            val stdinMethod = session.javaClass.getMethod("getStdin")
            val stdin = stdinMethod.invoke(session)
            if (stdin != null) {
                logger.info("获取到stdin: ${stdin.javaClass.name}")
                
                // 尝试不同的write方法
                val stdinMethods = stdin.javaClass.methods.filter { it.name == "write" }
                logger.info("stdin可用的write方法: ${stdinMethods.map { it.parameterTypes.contentToString() }}")
                
                for (writeMethod in stdinMethods) {
                    try {
                        when {
                            writeMethod.parameterTypes.contentEquals(arrayOf(String::class.java)) -> {
                                writeMethod.invoke(stdin, message + "\n")
                                logger.info("✅ stdin.write(String)成功")
                                return TerminalResult.SUCCESS
                            }
                            writeMethod.parameterTypes.contentEquals(arrayOf(ByteArray::class.java)) -> {
                                writeMethod.invoke(stdin, (message + "\n").toByteArray())
                                logger.info("✅ stdin.write(ByteArray)成功")
                                return TerminalResult.SUCCESS
                            }
                            writeMethod.parameterTypes.contentEquals(arrayOf(CharArray::class.java)) -> {
                                writeMethod.invoke(stdin, (message + "\n").toCharArray())
                                logger.info("✅ stdin.write(CharArray)成功")
                                return TerminalResult.SUCCESS
                            }
                        }
                    } catch (e: Exception) {
                        logger.warn("stdin.write方法${writeMethod.parameterTypes.contentToString()}失败: ${e.message}")
                    }
                }
            }
        } catch (e: Exception) {
            logger.warn("获取Session stdin失败: ${e.message}")
        }
        
        // 方法3: 尝试sendText方法
        try {
            val sendTextMethod = session.javaClass.getMethod("sendText", String::class.java)
            sendTextMethod.invoke(session, message + "\n")
            logger.info("✅ Session.sendText成功")
            return TerminalResult.SUCCESS
        } catch (e: Exception) {
            logger.warn("Session.sendText失败: ${e.message}")
        }
        
        return TerminalResult.ERROR("Session所有发送方法都失败了")
    }
    
    /**
     * 发送命令到TTY连接器
     */
    private fun sendCommandToTty(ttyConnector: Any, message: String, index: Int): TerminalResult {
        logger.info("尝试通过TTY发送命令: ${ttyConnector.javaClass.name}")
        
        // 方法1: 尝试write(String)
        try {
            val writeStringMethod = ttyConnector.javaClass.getMethod("write", String::class.java)
            writeStringMethod.invoke(ttyConnector, message + "\n")
            logger.info("✅ TTY.write(String)成功")
            return TerminalResult.SUCCESS
        } catch (e: Exception) {
            logger.warn("TTY.write(String)失败: ${e.message}")
        }
        
        // 方法2: 尝试write(ByteArray)
        try {
            val writeByteMethod = ttyConnector.javaClass.getMethod("write", ByteArray::class.java)
            writeByteMethod.invoke(ttyConnector, (message + "\n").toByteArray())
            logger.info("✅ TTY.write(ByteArray)成功")
            return TerminalResult.SUCCESS
        } catch (e: Exception) {
            logger.warn("TTY.write(ByteArray)失败: ${e.message}")
        }
        
        // 方法3: 尝试write(char[], int, int)
        try {
            val charArray = (message + "\n").toCharArray()
            val writeCharMethod = ttyConnector.javaClass.getMethod("write", CharArray::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            writeCharMethod.invoke(ttyConnector, charArray, 0, charArray.size)
            logger.info("✅ TTY.write(CharArray, int, int)成功")
            return TerminalResult.SUCCESS
        } catch (e: Exception) {
            logger.warn("TTY.write(CharArray, int, int)失败: ${e.message}")
        }
        
        return TerminalResult.ERROR("TTY所有发送方法都失败了")
    }
    
    /**
     * 安全地获取终端标题 - 支持多种IntelliJ版本
     */
    private fun getTerminalTitleSafely(widget: Any, index: Int): String? {
        val widgetClass = widget.javaClass
        val className = widgetClass.name
        
        logger.info("尝试获取Widget[$index]标题，类型: $className")
        
        // 方法1: 针对TerminalWidgetBridge的特殊处理
        if (className.contains("TerminalWidgetBridge") || widget is TerminalWidget) {
            try {
                val widgetBridge = widget as TerminalWidget
                val titleObj = widgetBridge.terminalTitle
                val title = try { titleObj?.defaultTitle } catch (e: Exception) { null }
                if (title != null) {
                    logger.info("✅ TerminalWidgetBridge标题获取成功: '$title'")
                    return title
                }
            } catch (e: Exception) {
                logger.warn("TerminalWidgetBridge标题获取失败: ${e.message}")
            }
        }
        
        // 方法2: 针对ReworkedTerminalWidget的特殊处理
        if (className.contains("ReworkedTerminalWidget")) {
            // 2.1: 尝试getTerminalTitle方法
            try {
                val titleMethod = widgetClass.getMethod("getTerminalTitle")
                val title = titleMethod.invoke(widget) as? String
                if (title != null && title.isNotBlank()) {
                    logger.info("✅ ReworkedTerminalWidget.getTerminalTitle成功: '$title'")
                    return title
                }
            } catch (e: Exception) {
                logger.warn("ReworkedTerminalWidget.getTerminalTitle失败: ${e.message}")
            }
            
            // 2.2: 尝试通过Session获取标题
            try {
                val sessionMethod = widgetClass.getMethod("getSession")
                val session = sessionMethod.invoke(widget)
                if (session != null) {
                    val sessionTitle = getSessionTitle(session)
                    if (sessionTitle != null) {
                        logger.info("✅ 通过Session获取标题成功: '$sessionTitle'")
                        return sessionTitle
                    }
                }
            } catch (e: Exception) {
                logger.warn("通过Session获取标题失败: ${e.message}")
            }
            
            // 2.3: 尝试反射获取私有字段
            try {
                val titleField = widgetClass.getDeclaredField("myTitle")
                titleField.isAccessible = true
                val title = titleField.get(widget) as? String
                if (title != null) {
                    logger.info("✅ 通过反射获取myTitle成功: '$title'")
                    return title
                }
            } catch (e: Exception) {
                logger.warn("反射获取myTitle失败: ${e.message}")
            }
        }
        
        // 方法3: 通用的getTerminalTitle方法
        try {
            val titleMethod = widgetClass.getMethod("getTerminalTitle")
            titleMethod.isAccessible = true
            val title = titleMethod.invoke(widget) as? String
            if (title != null && title.isNotBlank()) {
                logger.info("✅ 通用getTerminalTitle成功: '$title'")
                return title
            }
        } catch (e: Exception) {
            logger.warn("通用getTerminalTitle失败: ${e.message}")
        }
        
        // 方法4: 尝试获取会话相关信息作为标题
        try {
            val sessionMethod = widgetClass.getMethod("getSession")
            val session = sessionMethod.invoke(widget)
            if (session != null) {
                // 尝试从会话获取命令行或工作目录作为标识
                val sessionInfo = getSessionIdentifier(session)
                if (sessionInfo != null) {
                    logger.info("✅ 通过会话信息获取标识: '$sessionInfo'")
                    return sessionInfo
                }
            }
        } catch (e: Exception) {
            logger.warn("获取会话信息失败: ${e.message}")
        }
        
        // 方法5: 使用索引作为后备标题
        val fallbackTitle = "Terminal $index"
        logger.info("使用后备标题: '$fallbackTitle'")
        return fallbackTitle
    }
    
    /**
     * 从Session获取标题信息
     */
    private fun getSessionTitle(session: Any): String? {
        try {
            // 尝试getName方法
            val nameMethod = session.javaClass.getMethod("getName")
            val name = nameMethod.invoke(session) as? String
            if (name != null && name.isNotBlank()) {
                return name
            }
        } catch (e: Exception) {
            logger.warn("Session.getName失败: ${e.message}")
        }
        
        try {
            // 尝试getTitle方法
            val titleMethod = session.javaClass.getMethod("getTitle")
            val title = titleMethod.invoke(session) as? String
            if (title != null && title.isNotBlank()) {
                return title
            }
        } catch (e: Exception) {
            logger.warn("Session.getTitle失败: ${e.message}")
        }
        
        return null
    }
    
    /**
     * 从Session获取标识信息
     */
    private fun getSessionIdentifier(session: Any): String? {
        try {
            // 尝试获取命令行
            val commandLineMethod = session.javaClass.getMethod("getCommandLine")
            val commandLine = commandLineMethod.invoke(session) as? String
            if (commandLine != null && commandLine.isNotBlank()) {
                return "CMD: ${commandLine.take(20)}..."
            }
        } catch (e: Exception) {
            logger.warn("获取CommandLine失败: ${e.message}")
        }
        
        try {
            // 尝试获取工作目录
            val workingDirMethod = session.javaClass.getMethod("getWorkingDirectory")
            val workingDir = workingDirMethod.invoke(session)
            if (workingDir != null) {
                val dirPath = workingDir.toString()
                if (dirPath.isNotBlank()) {
                    val dirName = dirPath.substringAfterLast('/', dirPath.substringAfterLast('\\'))
                    return "DIR: $dirName"
                }
            }
        } catch (e: Exception) {
            logger.warn("获取WorkingDirectory失败: ${e.message}")
        }
        
        return null
    }
    
    /**
     * 检查终端标题是否匹配 - 支持多种匹配策略
     */
    private fun isTerminalTitleMatch(widgetTitle: String?, targetTitle: String): Boolean {
        if (widgetTitle == null || targetTitle.isBlank()) {
            return false
        }
        
        // 1. 精确匹配
        if (widgetTitle == targetTitle) {
            return true
        }
        
        // 2. 忽略大小写匹配
        if (widgetTitle.equals(targetTitle, ignoreCase = true)) {
            return true
        }
        
        // 3. 包含匹配
        if (widgetTitle.contains(targetTitle, ignoreCase = true) || 
            targetTitle.contains(widgetTitle, ignoreCase = true)) {
            return true
        }
        
        // 4. 去除空格后匹配
        val cleanWidget = widgetTitle.replace("\\s+".toRegex(), "")
        val cleanTarget = targetTitle.replace("\\s+".toRegex(), "")
        if (cleanWidget.equals(cleanTarget, ignoreCase = true)) {
            return true
        }
        
        return false
    }
    
    /**
     * 智能匹配最佳终端 - 使用多种策略
     */
    private fun findBestTerminalMatch(
        allWidgets: List<Any>, 
        widgetTitles: Map<Int, String?>, 
        targetTitle: String
    ): Pair<Any, Int>? {
        
        // 策略1：查找部分匹配
        for ((index, widget) in allWidgets.withIndex()) {
            val widgetTitle = widgetTitles[index]
            if (widgetTitle != null) {
                // 检查是否包含目标关键词
                if (widgetTitle.contains(targetTitle, ignoreCase = true) ||
                    targetTitle.contains(widgetTitle, ignoreCase = true)) {
                    logger.info("策略1匹配: Widget[$index] '$widgetTitle' 包含 '$targetTitle'")
                    return Pair(widget, index)
                }
            }
        }
        
        // 策略2：检查特殊的终端名称模式
        val specialPatterns = listOf(
            "Terminal", "Shell", "Bash", "PowerShell", "CMD", "Command",
            "Codex", "Local", "Ubuntu", "WSL"
        )
        
        for (pattern in specialPatterns) {
            if (targetTitle.contains(pattern, ignoreCase = true)) {
                for ((index, widget) in allWidgets.withIndex()) {
                    val widgetTitle = widgetTitles[index]
                    if (widgetTitle != null && widgetTitle.contains(pattern, ignoreCase = true)) {
                        logger.info("策略2匹配: Widget[$index] '$widgetTitle' 匹配模式 '$pattern'")
                        return Pair(widget, index)
                    }
                }
            }
        }
        
        // 策略3：数字匹配 (如 "Terminal 1", "Terminal 2")
        val targetNumber = extractNumber(targetTitle)
        if (targetNumber != null) {
            for ((index, widget) in allWidgets.withIndex()) {
                val widgetTitle = widgetTitles[index]
                if (widgetTitle != null) {
                    val widgetNumber = extractNumber(widgetTitle)
                    if (widgetNumber == targetNumber) {
                        logger.info("策略3匹配: Widget[$index] '$widgetTitle' 数字匹配 $targetNumber")
                        return Pair(widget, index)
                    }
                }
            }
        }
        
        return null
    }
    
    /**
     * 获取默认终端 Widget
     */
    private fun getDefaultTerminalWidget(allWidgets: List<Any>): Pair<Any, Int>? {
        if (allWidgets.isEmpty()) {
            return null
        }
        
        // 策略：优先使用最新的终端（最后一个）
        if (allWidgets.size == 1) {
            logger.info("默认策略: 只有一个终端，使用它")
            return Pair(allWidgets[0], 0)
        } else {
            val lastIndex = allWidgets.size - 1
            logger.info("默认策略: 使用最新的终端 Widget[$lastIndex]")
            return Pair(allWidgets[lastIndex], lastIndex)
        }
    }
    
    /**
     * 从字符串中提取数字
     */
    private fun extractNumber(text: String): Int? {
        return try {
            val regex = "\\d+".toRegex()
            val match = regex.find(text)
            match?.value?.toInt()
        } catch (e: Exception) {
            null
        }
    }
    
    /**
     * 发送消息到指定的widget - 增强版，支持IntelliJ 2025.1+
     */
    private fun sendMessageToWidget(widget: Any?, message: String, index: Int): TerminalResult {
        if (widget == null) {
            return TerminalResult.ERROR("Widget为空")
        }
        
        val widgetClassName = widget.javaClass.name
        logger.info("尝试向Widget[$index]发送消息: $widgetClassName")
        
        // 针对不同类型的Widget使用不同的策略
        return when {
            // 1. IntelliJ 2025.1+ 的 ReworkedTerminalWidget
            widgetClassName.contains("ReworkedTerminalWidget") -> {
                sendMessageToReworkedTerminalWidget(widget, message, index)
            }
            
            // 2. TerminalWidgetBridge 类型
            widgetClassName.contains("TerminalWidgetBridge") -> {
                sendMessageToTerminalWidgetBridge(widget, message, index)
            }
            
            // 3. 标准的 TerminalWidget 接口
            widget is TerminalWidget -> {
                sendMessageToStandardTerminalWidget(widget, message, index)
            }
            
            // 4. 旧版本的 ShellTerminalWidget
            widget is ShellTerminalWidget -> {
                sendMessageToShellTerminalWidget(widget, message, index)
            }
            
            // 5. 通用方法（通过反射）
            else -> {
                sendMessageToGenericWidget(widget, message, index)
            }
        }
    }
    
    /**
     * 向标准TerminalWidget发送消息
     */
    private fun sendMessageToStandardTerminalWidget(widget: TerminalWidget, message: String, index: Int): TerminalResult {
        logger.info("使用标准TerminalWidget API发送消息")
        
        // 方法1: sendCommandToExecute (推荐)
        try {
            widget.sendCommandToExecute(message)
            logger.info("✅ 标准TerminalWidget.sendCommandToExecute成功")
            return TerminalResult.SUCCESS
        } catch (e: Exception) {
            logger.warn("标准TerminalWidget.sendCommandToExecute失败: ${e.message}")
        }
        
        // 方法2: writePlainMessage
        try {
            val writeMethod = widget.javaClass.getMethod("writePlainMessage", String::class.java)
            writeMethod.invoke(widget, message + "\n")
            logger.info("✅ 标准TerminalWidget.writePlainMessage成功")
            return TerminalResult.SUCCESS
        } catch (e: Exception) {
            logger.warn("标准TerminalWidget.writePlainMessage失败: ${e.message}")
        }
        
        return TerminalResult.ERROR("标准TerminalWidget所有方法都失败了")
    }
    
    /**
     * 向旧版本ShellTerminalWidget发送消息
     */
    private fun sendMessageToShellTerminalWidget(widget: ShellTerminalWidget, message: String, index: Int): TerminalResult {
        logger.info("使用旧版本ShellTerminalWidget API发送消息")
        
        try {
            widget.executeCommand(message)
            logger.info("✅ ShellTerminalWidget.executeCommand成功")
            return TerminalResult.SUCCESS
        } catch (e: Exception) {
            logger.warn("ShellTerminalWidget.executeCommand失败: ${e.message}")
            // 尝试通过其他方式
            return sendMessageToGenericWidget(widget, message, index)
        }
    }
    
    /**
     * 通用Widget消息发送（通过反射和多种降级方案）
     */
    private fun sendMessageToGenericWidget(widget: Any, message: String, index: Int): TerminalResult {
        logger.info("使用通用方法发送消息到Widget[$index]")
        
        val widgetClass = widget.javaClass
        val allMethods = widgetClass.methods.map { it.name }.distinct().sorted()
        logger.info("Widget可用方法: ${allMethods.take(10)}...")
        
        // 策略1: 尝试常见的发送方法
        val sendMethods = listOf(
            "sendCommandToExecute" to arrayOf(String::class.java),
            "executeCommand" to arrayOf(String::class.java),
            "sendText" to arrayOf(String::class.java),
            "writePlainMessage" to arrayOf(String::class.java),
            "paste" to arrayOf(String::class.java),
            "typeText" to arrayOf(String::class.java)
        )
        
        for ((methodName, paramTypes) in sendMethods) {
            try {
                val method = widgetClass.getMethod(methodName, *paramTypes)
                method.invoke(widget, message + if (methodName == "writePlainMessage") "\n" else "")
                logger.info("✅ 通过反射调用${methodName}成功")
                return TerminalResult.SUCCESS
            } catch (e: NoSuchMethodException) {
                // 方法不存在，继续尝试
            } catch (e: Exception) {
                logger.warn("反射调用${methodName}失败: ${e.message}")
            }
        }
        
        // 策略2: 尝试通过TTY连接器
        try {
            val ttyConnectorMethod = widgetClass.getMethod("getTtyConnector")
            val ttyConnector = ttyConnectorMethod.invoke(widget)
            if (ttyConnector != null) {
                val result = sendCommandToTty(ttyConnector, message, index)
                if (result.isSuccess()) {
                    return result
                }
            }
        } catch (e: Exception) {
            logger.warn("获取TTY连接器失败: ${e.message}")
        }
        
        // 策略3: 尝试通过Session
        try {
            val sessionMethod = widgetClass.getMethod("getSession")
            val session = sessionMethod.invoke(widget)
            if (session != null) {
                val result = sendCommandToSession(session, message, index)
                if (result.isSuccess()) {
                    return result
                }
            }
        } catch (e: Exception) {
            logger.warn("获取Session失败: ${e.message}")
        }
        
        // 策略4: 尝试获取内部终端组件
        try {
            val componentMethod = widgetClass.getMethod("getComponent")
            val component = componentMethod.invoke(widget)
            if (component != null && component != widget) {
                logger.info("找到内部组件: ${component.javaClass.name}")
                // 递归尝试内部组件
                return sendMessageToGenericWidget(component, message, index)
            }
        } catch (e: Exception) {
            logger.warn("获取内部组件失败: ${e.message}")
        }
        
        return TerminalResult.ERROR("所有通用发送方法都失败了")
    }
    
    /**
     * 找到内容在内容管理器中的索引
     */
    private fun findContentIndex(contentManager: com.intellij.ui.content.ContentManager, targetContent: com.intellij.ui.content.Content): Int {
        for (i in 0 until contentManager.contentCount) {
            val content = contentManager.getContent(i)
            if (content == targetContent) {
                logger.info("找到内容匹配，索引为: $i")
                return i
            }
        }
        logger.warn("未找到内容匹配，返回-1")
        return -1
    }
    
    /**
     * EDT安全的终端激活和消息发送
     */
    private fun activateTerminalAndSend(
        terminalManager: TerminalToolWindowManager, 
        contentManager: com.intellij.ui.content.ContentManager,
        targetContent: com.intellij.ui.content.Content,
        contentIndex: Int, 
        terminalTitle: String, 
        message: String
    ): TerminalResult {
        return try {
            logger.info("🔄 EDT安全的终端激活和发送流程开始")
            
            // 在EDT线程中执行UI操作
            com.intellij.openapi.application.ApplicationManager.getApplication().invokeAndWait {
                try {
                    // 激活找到的终端
                    contentManager.setSelectedContent(targetContent)
                    logger.info("已激活终端: '${targetContent.displayName}'")
                    
                    // 强制刷新终端状态
                    val toolWindow = terminalManager.toolWindow
                    toolWindow?.activate(null)
                    logger.info("🔄 强制激活工具窗口")
                    
                    // 再次确认选中状态
                    contentManager.setSelectedContent(targetContent)
                    logger.info("🔄 再次确认选中状态")
                    
                } catch (e: Exception) {
                    logger.error("EDT线程激活终端时出错", e)
                }
            }
            
            // 等待UI更新完成
            Thread.sleep(500)
            
            // 验证激活是否成功
            val currentSelectedContent = contentManager.selectedContent
            if (currentSelectedContent?.displayName != targetContent.displayName) {
                logger.error("激活终端失败！目标: '${targetContent.displayName}', 当前激活: '${currentSelectedContent?.displayName}'")
                return TerminalResult.ERROR("激活终端失败，期望激活'${targetContent.displayName}'，实际激活了'${currentSelectedContent?.displayName}'")
            }
            
            logger.info("✅ 验证成功：当前激活的终端确实是 '${currentSelectedContent.displayName}'")
            
            // 现在在后台线程发送消息
            val result = sendMessageDirectly(terminalManager, contentIndex, terminalTitle, message)
            
            // 检查result是否成功，如果失败则记录日志
            if (!result.isSuccess()) {
                logger.warn("终端发送失败: ${result.getErrorMessage()}")
                // showTerminalSendError(project, terminalTitle, result) // 暂时禁用，避免重复显示
            }
            
            return result
            
        } catch (e: com.intellij.openapi.progress.ProcessCanceledException) {
            throw e
        } catch (e: Exception) {
            logger.error("EDT安全的终端激活和发送过程中发生错误", e)
            val errorResult = TerminalResult.ERROR("发送失败: ${e.message}")
            // showTerminalSendError(project, terminalTitle, errorResult) // 暂时禁用，避免重复显示
            return errorResult
        }
    }

    /**
     * 直接发送消息到指定终端 - 纯标题匹配版本（避免toList乱序问题）
     */
    private fun sendMessageDirectly(terminalManager: TerminalToolWindowManager, contentIndex: Int, terminalTitle: String, message: String): TerminalResult {
        return try {
            logger.info("🚀 开始纯标题匹配发送，目标终端标题: '$terminalTitle'（忽略contentIndex: $contentIndex，因为toList会乱序）")
            
            val allWidgets = terminalManager.terminalWidgets.toList()
            logger.info("查找对应的widget，共有 ${allWidgets.size} 个widget")
            logger.warn("⚠️ 注意：toList可能导致Widget顺序与Content顺序不匹配")
            
            // 第一步：收集所有Widget的标题信息，同时寻找匹配的Widget
            var targetWidget: Any? = null
            var targetIndex = -1
            val widgetTitles = mutableMapOf<Int, String?>()
            
            allWidgets.forEachIndexed { index, widget ->
                try {
                    val widgetjavaClass = widget.javaClass
                    val widgetjavaClassName = widget.javaClass.name
                    
                    var widgetTitle: String? = null
                    
                    // 多种方式尝试获取终端标题
                    widgetTitle = getTerminalTitleSafely(widget, index)
                    
                    logger.info("Widget[$index] 类型: '$widgetjavaClassName', 标题: '$widgetTitle'")
                    
                    widgetTitles[index] = widgetTitle
                    
                    // 立即检查是否匹配目标标题
                    if (widgetTitle == terminalTitle && targetWidget == null) {
                        targetWidget = widget
                        targetIndex = index
                        logger.info("🎯 找到精确匹配的Widget[$index]: '$widgetTitle'")
                    }
                    
                } catch (e: Exception) {
                    widgetTitles[index] = null
                    logger.info("Widget[$index] 无法获取标题: ${e.message}")
                }
            }
            
            // 第二步：如果没有精确匹配，尝试模糊匹配或使用后备方案
            if (targetWidget == null) {
                logger.warn("❌ 未找到精确匹配的终端标题")
                
                // 显示所有可用的标题供调试
                val availableTitles = widgetTitles.values.filterNotNull()
                logger.info("📋 可用的终端标题: $availableTitles")
                
                // 后备方案：如果只有一个Widget，使用它
                if (allWidgets.size == 1) {
                    targetWidget = allWidgets[0]
                    targetIndex = 0
                    logger.warn("🔄 后备方案：只有一个Widget，使用它")
                }
                // 后备方案：使用最后一个Widget
                else if (allWidgets.isNotEmpty()) {
                    targetWidget = allWidgets.last()
                    targetIndex = allWidgets.size - 1
                    logger.warn("🔄 后备方案：使用最后一个Widget[$targetIndex]")
                }
            }
            
            // 第三步：发送消息
            if (targetWidget != null) {
                val finalTitle = widgetTitles[targetIndex]
                logger.info("📌 最终选择Widget[$targetIndex]，标题: '$finalTitle'，开始发送消息")
                
                // 如果标题不匹配，发出警告
                if (finalTitle != terminalTitle) {
                    logger.warn("⚠️ 最终警告：将发送到不匹配的终端！期望: '$terminalTitle'，实际: '$finalTitle'")
                }
                
                return sendMessageToWidget(targetWidget, message, targetIndex)
            } else {
                logger.error("❌ 未找到任何可用的Widget")
                return TerminalResult.ERROR("未找到可用的终端Widget")
            }
            
        } catch (e: Exception) {
            logger.error("发送消息时发生错误", e)
            TerminalResult.ERROR("发送失败: ${e.message}")
        }
    }

    /**
     * 发送消息到终端（保持原有方法用于兼容）
     */
    private fun sendMessageToTerminal(terminalManager: TerminalToolWindowManager, message: String): TerminalResult {
        return try {
            logger.info("开始发送消息到终端")
            
            val allWidgets = terminalManager.terminalWidgets
            logger.info("尝试向 ${allWidgets.size} 个终端widget发送消息")
            
            // 优先尝试活跃的终端
            for ((index, widget) in allWidgets.toList().withIndex()) {
                logger.info("尝试终端Widget[$index]: ${widget.javaClass.name}")
                
                // 如果是ShellTerminalWidget，尝试executeCommand
                if (widget is ShellTerminalWidget) {
                    try {
                        widget.executeCommand(message)
                        logger.info("成功通过executeCommand发送消息到终端[$index]")
                        return TerminalResult.SUCCESS
                    } catch (e: Exception) {
                        logger.warn("使用executeCommand发送消息失败: ${e.message}")
                    }
                }
                
                // 尝试通过TTY连接器发送数据
                try {
                    val ttyConnectorMethod = widget.javaClass.getMethod("getTtyConnector")
                    val ttyConnector = ttyConnectorMethod.invoke(widget)
                    if (ttyConnector != null) {
                        val writeMethod = ttyConnector.javaClass.getMethod("write", String::class.java)
                        writeMethod.invoke(ttyConnector, message + "\n")
                        logger.info("成功通过TTY连接器发送消息到终端[$index]")
                        return TerminalResult.SUCCESS
                    }
                } catch (e: Exception) {
                    logger.warn("使用TTY连接器发送消息失败: ${e.message}")
                }
                
                // 尝试更底层的方法：通过Session发送
                try {
                    val sessionMethod = widget.javaClass.getMethod("getSession")
                    val session = sessionMethod.invoke(widget)
                    if (session != null) {
                        // 尝试找到会话的输出流
                        val sessionClass = session.javaClass
                        logger.info("会话类型: ${sessionClass.name}")
                        val methods = sessionClass.methods.map { it.name }.distinct().sorted()
                        logger.info("会话可用方法: $methods")
                        
                        // 尝试通过stdin发送
                        try {
                            val getStdinMethod = sessionClass.getMethod("getStdin")
                            val stdin = getStdinMethod.invoke(session)
                            if (stdin != null) {
                                val writeMethod = stdin.javaClass.getMethod("write", ByteArray::class.java)
                                writeMethod.invoke(stdin, (message + "\n").toByteArray())
                                logger.info("成功通过Session stdin发送消息到终端[$index]")
                                return TerminalResult.SUCCESS
                            }
                        } catch (e: Exception) {
                            logger.warn("使用Session stdin发送消息失败: ${e.message}")
                        }
                    }
                } catch (e: Exception) {
                    logger.warn("使用Session发送消息失败: ${e.message}")
                }
                
                // 最后尝试直接向终端组件写入
                try {
                    val componentMethod = widget.javaClass.getMethod("getComponent")
                    val component = componentMethod.invoke(widget)
                    logger.info("组件类型: ${component?.javaClass?.name}")
                    // 这里可以进一步探索组件的可用方法
                } catch (e: Exception) {
                    logger.warn("获取组件失败: ${e.message}")
                }
            }
            
            logger.error("所有发送方法都失败了")
            TerminalResult.ERROR("无法找到可用的终端发送方法")
            
        } catch (e: Exception) {
            logger.error("发送消息到终端时发生错误", e)
            TerminalResult.ERROR("发送失败: ${e.message}")
        }
    }
}

sealed class TerminalResult {
    object SUCCESS : TerminalResult()
    object NO_TERMINAL_PLUGIN : TerminalResult()
    object NO_ACTIVE_TERMINAL : TerminalResult()
    data class ERROR(val message: String) : TerminalResult()

    fun isSuccess(): Boolean = this is SUCCESS
    fun isFailure(): Boolean = !isSuccess()

    fun getErrorMessage(): String = when (this) {
        is SUCCESS -> ""
        is NO_TERMINAL_PLUGIN -> "终端插件不可用"
        is NO_ACTIVE_TERMINAL -> "没有活跃的终端"
        is ERROR -> message
    }
    
    fun getUserFriendlyMessage(): String = when (this) {
        is SUCCESS -> "发送成功"
        is NO_TERMINAL_PLUGIN -> "终端插件未安装或已禁用，请在设置中启用Terminal插件"
        is NO_ACTIVE_TERMINAL -> "未找到活跃的终端，请打开Terminal窗口并创建终端会话"
        is ERROR -> "发送失败：$message"
    }
    
    fun getSuggestedActions(): List<String> = when (this) {
        is SUCCESS -> emptyList()
        is NO_TERMINAL_PLUGIN -> listOf(
            "在 File → Settings → Plugins 中启用Terminal插件",
            "重启 IntelliJ IDEA",
            "检查IDE版本是否支持 (2025.1+)"
        )
        is NO_ACTIVE_TERMINAL -> listOf(
            "打开 View → Tool Windows → Terminal",
            "创建一个新的终端会话",
            "确保终端窗口可见且正常工作"
        )
        is ERROR -> listOf(
            "检查终端名称是否正确",
            "尝试在终端中手动执行命令",
            "重新启动终端会话",
            "检查日志获取详细错误信息"
        )
    }
}

enum class TerminalAvailability {
    READY, NO_PLUGIN, NOT_AVAILABLE, ERROR;

    fun getHelpMessage(): String {
        return when (this) {
            READY -> "终端已准备就绪"
            NO_PLUGIN -> "终端插件未安装或已禁用"
            NOT_AVAILABLE -> "终端功能当前不可用"
            ERROR -> "检查终端状态时发生错误"
        }
    }
}
