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

    fun createNewTerminalWithCommand(project: Project, command: String, tabName: String): ShellTerminalWidget? {
        return try {
            logger.info("开始创建新终端，标签名: $tabName")
            
            // 1. 基础检查
            if (!isTerminalPluginAvailable(project)) {
                logger.error("终端插件不可用")
                return null
            }
            
            val terminalManager = TerminalToolWindowManager.getInstance(project)
            if (terminalManager == null) {
                logger.error("无法获取TerminalToolWindowManager实例")
                return null
            }
            
            val toolWindow = terminalManager.toolWindow
            if (toolWindow == null) {
                logger.error("无法获取终端工具窗口")
                return null
            }
            
            if (!toolWindow.isAvailable) {
                logger.error("终端工具窗口不可用")
                return null
            }
            
            // 2. 确保在EDT线程中执行UI操作
            return createTerminalSafely(terminalManager, toolWindow, project, command, tabName)
            
        } catch (e: Exception) {
            logger.error("创建终端时发生异常: ${e.message}", e)
            null
        }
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
    ): ShellTerminalWidget? {
        val result = arrayOfNulls<ShellTerminalWidget>(1)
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
     */
    private fun createTerminalWidgetSafely(
        terminalManager: TerminalToolWindowManager,
        workingDirectory: String,
        tabName: String
    ): ShellTerminalWidget? {
        logger.info("开始创建终端Widget，工作目录: $workingDirectory, 标签: $tabName")
        
        // 方法1: 尝试使用现代的API - createSession
        try {
            logger.info("方法1: 尝试使用createSession方法")
            val toolWindow = terminalManager.toolWindow
            if (toolWindow != null) {
                // 激活终端工具窗口
                toolWindow.activate(null)
                
                // 尝试使用新的API创建终端会话
                val sessionManager = terminalManager
                
                // 使用反射调用可能的新方法
                try {
                    val createSessionMethod = sessionManager.javaClass.getMethod("createNewSession")
                    val session = createSessionMethod.invoke(sessionManager)
                    if (session != null) {
                        logger.info("✅ createNewSession成功")
                        // 尝试从session获取widget
                        val widgets = terminalManager.terminalWidgets.filterIsInstance<ShellTerminalWidget>()
                        if (widgets.isNotEmpty()) {
                            return widgets.last() // 返回最新创建的
                        }
                    }
                } catch (e: Exception) {
                    logger.warn("createNewSession失败: ${e.message}")
                }
                
                // 尝试通过工具窗口的content manager创建新标签
                try {
                    val contentManager = toolWindow.contentManager
                    val existingCount = contentManager.contentCount
                    
                    // 尝试激活终端并创建新标签
                    toolWindow.show(null)
                    Thread.sleep(200) // 等待UI初始化
                    
                    // 检查是否有新的终端创建
                    val newCount = contentManager.contentCount
                    if (newCount > existingCount) {
                        logger.info("✅ 检测到新终端标签创建")
                        val widgets = terminalManager.terminalWidgets.filterIsInstance<ShellTerminalWidget>()
                        if (widgets.isNotEmpty()) {
                            return widgets.last()
                        }
                    }
                } catch (e: Exception) {
                    logger.warn("通过content manager创建失败: ${e.message}")
                }
            }
        } catch (e: Exception) {
            logger.warn("方法1失败: ${e.message}")
        }
        
        // 方法2: 尝试使用标准的createLocalShellWidget (可能已废弃但仍可用)
        try {
            logger.info("方法2: 尝试使用createLocalShellWidget方法")
            @Suppress("DEPRECATION")
            val widget = terminalManager.createLocalShellWidget(workingDirectory, tabName)
            if (widget != null) {
                logger.info("✅ createLocalShellWidget成功")
                return widget
            }
        } catch (e: Exception) {
            logger.warn("createLocalShellWidget失败: ${e.message}")
        }
        
        // 方法3: 尝试使用无标签名的版本
        try {
            logger.info("方法3: 尝试使用无标签名的createLocalShellWidget")
            @Suppress("DEPRECATION")
            val widget = terminalManager.createLocalShellWidget(workingDirectory, null)
            if (widget != null) {
                logger.info("✅ 无标签名的createLocalShellWidget成功")
                return widget
            }
        } catch (e: Exception) {
            logger.warn("无标签名的createLocalShellWidget失败: ${e.message}")
        }
        
        // 方法4: 尝试直接从现有终端复用
        try {
            logger.info("方法4: 尝试从现有终端复用")
            val existingWidgets = terminalManager.terminalWidgets.filterIsInstance<ShellTerminalWidget>()
            if (existingWidgets.isNotEmpty()) {
                val widget = existingWidgets.first()
                logger.info("✅ 复用现有终端成功")
                return widget
            }
        } catch (e: Exception) {
            logger.warn("复用现有终端失败: ${e.message}")
        }
        
        // 方法5: 最后的降级方案 - 简单激活终端窗口并等待自动创建
        try {
            logger.info("方法5: 降级方案 - 激活终端窗口等待自动创建")
            val toolWindow = terminalManager.toolWindow
            if (toolWindow != null && toolWindow.isAvailable) {
                toolWindow.show(null)
                toolWindow.activate(null)
                
                // 等待终端自动创建
                Thread.sleep(1000)
                
                val widgets = terminalManager.terminalWidgets.filterIsInstance<ShellTerminalWidget>()
                if (widgets.isNotEmpty()) {
                    logger.info("✅ 降级方案成功，找到 ${widgets.size} 个终端")
                    return widgets.first()
                }
            }
        } catch (e: Exception) {
            logger.warn("降级方案失败: ${e.message}")
        }
        
        logger.error("所有终端创建方法都失败了")
        return null
    }
    
    /**
     * 安全地执行终端命令
     */
    private fun executeCommandSafely(widget: ShellTerminalWidget, command: String) {
        try {
            // 等待终端完全初始化
            Thread.sleep(1000)
            
            logger.info("准备执行命令: $command")
            widget.executeCommand(command)
            logger.info("✅ 命令执行成功")
            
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
            TerminalResult.ERROR("发送失败: ${e.message}")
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
        
        // 方法1: 使用sendCommandToExecute方法
        try {
            val sendCommandMethod = widget.javaClass.getMethod("sendCommandToExecute", String::class.java)
            sendCommandMethod.isAccessible = true
            sendCommandMethod.invoke(widget, message)
            logger.info("✅ 成功通过sendCommandToExecute发送消息到终端[$index]")
            return TerminalResult.SUCCESS
        } catch (e: Exception) {
            logger.warn("使用sendCommandToExecute失败: ${e.message}")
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
     * 发送消息到指定的widget - 兼容旧版本
     */
    private fun sendMessageToWidget(widget: Any?, message: String, index: Int): TerminalResult {
        if (widget == null) {
            return TerminalResult.ERROR("Widget为空")
        }
        
        logger.info("尝试向Widget[$index]发送消息: ${widget.javaClass.name}")
        
        // 如果是TerminalWidgetBridge，使用专门的方法
        if (widget.javaClass.name.contains("TerminalWidgetBridge")) {
            return sendMessageToTerminalWidgetBridge(widget, message, index)
        }
        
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
                // 尝试通过stdin发送
                try {
                    val getStdinMethod = session.javaClass.getMethod("getStdin")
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
        
        return TerminalResult.ERROR("所有发送方法都失败了")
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
            return sendMessageDirectly(terminalManager, contentIndex, terminalTitle, message)
            
        } catch (e: com.intellij.openapi.progress.ProcessCanceledException) {
            throw e
        } catch (e: Exception) {
            logger.error("EDT安全的终端激活和发送过程中发生错误", e)
            TerminalResult.ERROR("发送失败: ${e.message}")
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
                    if(widgetjavaClassName == "com.intellij.terminal.JBTerminalWidget\$TerminalWidgetBridge"){
                        val widgetBridge = widget as TerminalWidget
                        widgetTitle = widgetBridge.terminalTitle.defaultTitle
                        logger.info("Widget[$index] TerminalWidgetBridge 标题: '$widgetTitle'")
                    } else {
                        logger.info("Widget[$index] 其他类型: '$widgetjavaClassName'")
                        val titleMethod = widget.javaClass.getMethod("getTerminalTitle")
                        titleMethod.isAccessible = true
                        widgetTitle = titleMethod.invoke(widget) as? String
                        logger.info("Widget[$index] 反射获取标题: '$widgetTitle'")
                    }
                    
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

    fun getErrorMessage(): String = when (this) {
        is SUCCESS -> ""
        is NO_TERMINAL_PLUGIN -> "终端插件不可用"
        is NO_ACTIVE_TERMINAL -> "没有活跃的终端"
        is ERROR -> message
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
