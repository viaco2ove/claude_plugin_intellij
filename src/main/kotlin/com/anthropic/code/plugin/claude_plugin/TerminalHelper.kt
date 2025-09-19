package com.anthropic.code.plugin.claude_plugin

/**
 * IntelliJ 2025.1 版本 - 使用现代终端 API
 * Gradle: bundledPlugin:org.jetbrains.plugins.terminal:IC-251.23774.435
 * 移除了已废弃的 TerminalView 依赖，使用 TerminalToolWindowManager
 * 简化了代码结构，提高了可维护性
 */
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindowManager
import org.jetbrains.plugins.terminal.TerminalToolWindowManager
import org.jetbrains.plugins.terminal.ShellTerminalWidget
import com.intellij.terminal.JBTerminalWidget
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.progress.ProcessCanceledException
import kotlinx.coroutines.*

object TerminalHelper {
    private val logger = Logger.getInstance(TerminalHelper::class.java)
    private val coroutineScope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    /**
     * 向当前活跃的终端发送消息（异步版本）
     * 使用协程提供更好的用户体验
     */
    suspend fun sendToActiveTerminalAsync(project: Project, message: String): TerminalResult {
        return withContext(Dispatchers.Main) {
            try {
                logger.info("开始异步发送消息到终端: ${message.take(50)}...")

                // 1. 检查终端插件可用性
                if (!isTerminalPluginAvailable(project)) {
                    logger.warn("终端插件不可用")
                    return@withContext TerminalResult.NO_TERMINAL_PLUGIN
                }

                // 2. 获取或创建终端widget
                val terminalWidget = getOrCreateTerminalWidget(project)
                if (terminalWidget == null) {
                    logger.error("无法获取或创建终端widget - 详细检查终端状态")
                    
                    // 额外的诊断信息
                    val terminalManager = TerminalToolWindowManager.getInstance(project)
                    val allWidgets = terminalManager.terminalWidgets
                    logger.error("当前所有widgets数量: ${allWidgets.size}")
                    allWidgets.forEachIndexed { index, widget ->
                        logger.error("Widget[$index]: $widget, 类型: ${widget?.javaClass?.name}")
                    }
                    
                    return@withContext TerminalResult.NO_ACTIVE_TERMINAL
                }
                
                logger.info("成功获取到终端widget: $terminalWidget")

                // 3. 异步执行命令
                executeCommandInTerminalAsync(terminalWidget, message)

                logger.info("消息发送成功")
                TerminalResult.SUCCESS

            } catch (e: Exception) {
                logger.error("异步发送到终端失败", e)
                TerminalResult.ERROR("发送失败: ${e.message}")
            }
        }
    }

    /**
     * 向当前活跃的终端发送消息
     * 使用现代 API 优化的实现
     */
    fun sendToActiveTerminal(project: Project, message: String): TerminalResult {
        return try {
            logger.info("开始发送消息到终端: ${message.take(50)}...")

            // 1. 检查终端插件可用性
            if (!isTerminalPluginAvailable(project)) {
                logger.warn("终端插件不可用")
                return TerminalResult.NO_TERMINAL_PLUGIN
            }

            // 2. 获取或创建终端widget
            val terminalWidget = getOrCreateTerminalWidget(project)
            if (terminalWidget == null) {
                logger.error("同步方法：无法获取或创建终端widget - 详细检查终端状态")
                
                // 额外的诊断信息
                val terminalManager = TerminalToolWindowManager.getInstance(project)
                val allWidgets = terminalManager.terminalWidgets
                logger.error("同步方法：当前所有widgets数量: ${allWidgets.size}")
                allWidgets.forEachIndexed { index, widget ->
                    logger.error("同步方法Widget[$index]: $widget, 类型: ${widget?.javaClass?.name}")
                }
                
                return TerminalResult.NO_ACTIVE_TERMINAL
            }
            
            logger.info("同步方法：成功获取到终端widget: $terminalWidget")

            // 3. 执行命令
            executeCommandInTerminal(terminalWidget, message)

            logger.info("消息发送成功")
            TerminalResult.SUCCESS

        } catch (e: Exception) {
            logger.error("发送到终端失败", e)
            TerminalResult.ERROR("发送失败: ${e.message}")
        }
    }

    

    /**
     * 获取或创建终端widget
     * 使用现代API优先获取现有的终端，如果没有则创建新的
     * 支持多种终端widget类型的兼容性处理
     */
    private fun getOrCreateTerminalWidget(project: Project): ShellTerminalWidget? {
        return try {
            val terminalManager = TerminalToolWindowManager.getInstance(project)

            // 1. 尝试获取现有的终端widgets
            val allWidgets = terminalManager.terminalWidgets
            logger.info("所有终端widgets数量: ${allWidgets.size}")
            
            // 打印所有widgets的类型信息
            allWidgets.forEachIndexed { index, widget ->
                logger.info("AllWidget[$index]: $widget, 类型: ${widget?.javaClass?.name}")
            }
            
            val existingWidgets = allWidgets.filterIsInstance<ShellTerminalWidget>().toSet()
            logger.info("找到 ${existingWidgets.size} 个ShellTerminalWidget")
            
            // 打印每个ShellTerminalWidget的详细信息
            existingWidgets.forEachIndexed { index, widget ->
                logger.info("ShellWidget[$index]: $widget, hasFocus: ${try { widget.hasFocus() } catch (e: Exception) { "未知($e)" }}")
            }

            // 2. 选择最佳的终端widget
            val selectedWidget = selectBestTerminalWidget(existingWidgets)
            if (selectedWidget != null) {
                logger.info("使用现有终端widget: $selectedWidget")
                return selectedWidget
            }

            // 3. 如果没有合适的终端，创建新的
            logger.info("没有可用的终端widget，尝试创建新的")
            val toolWindow = terminalManager.toolWindow
            if (toolWindow != null && toolWindow.isAvailable) {
                // 激活终端工具窗口
                toolWindow.activate(null)

                // 使用兼容性方法创建终端widget
                val workingDirectory = project.basePath ?: "."
                val tabName = "Claude Terminal"
                val newWidget = createTerminalWidgetCompat(terminalManager, workingDirectory, tabName)
                logger.info("成功创建新终端widget: $newWidget, 类型: ${newWidget?.javaClass?.name}")
                logger.info("使用参数: workingDirectory=$workingDirectory, tabName=$tabName")
                
                // 使用统一的转换方法处理不同类型的widget
                return tryConvertToShellTerminalWidget(newWidget, terminalManager)
            } else {
                logger.warn("终端工具窗口不可用")
                return null
            }

        } catch (e: Exception) {
            logger.error("获取或创建终端widget失败", e)
            null
        }
    }

    /**
     * 创建终端widget的兼容性方法
     * 处理不同版本API的差异，优雅降级
     */
    private fun createTerminalWidgetCompat(
        terminalManager: TerminalToolWindowManager,
        workingDirectory: String,
        tabName: String
    ): Any? {
        return try {
            // 尝试使用IntelliJ 2025.1中的API（虽然标记为弃用但仍可用）
            logger.info("尝试使用createLocalShellWidget API (弃用但仍可用)")
            @Suppress("DEPRECATION")
            terminalManager.createLocalShellWidget(workingDirectory, tabName)
        } catch (e: NoSuchMethodError) {
            logger.warn("createLocalShellWidget方法不可用，尝试其他方式", e)
            try {
                // 尝试使用更通用的createShellWidget方法
                logger.info("尝试使用createShellWidget API")
                terminalManager.createShellWidget(workingDirectory, tabName, true, true)
            } catch (e2: Exception) {
                logger.error("创建终端widget失败，所有方法都不可用", e2)
                null
            }
        } catch (e: Exception) {
            logger.warn("创建终端widget时发生异常", e)
            null
        }
    }

    /**
     * 尝试从任意类型的终端widget转换为ShellTerminalWidget
     * 支持多种兼容性处理方案
     */
    private fun tryConvertToShellTerminalWidget(widget: Any?, terminalManager: TerminalToolWindowManager): ShellTerminalWidget? {
        return when {
            widget == null -> {
                logger.error("传入的widget为null")
                null
            }
            widget is ShellTerminalWidget -> {
                logger.info("widget已经是ShellTerminalWidget类型")
                widget
            }
            widget is JBTerminalWidget -> {
                logger.info("widget是JBTerminalWidget类型，尝试查找对应的ShellTerminalWidget")
                // 等待一段时间后重新获取，可能需要时间来注册
                Thread.sleep(300)
                val allWidgets = terminalManager.terminalWidgets.filterIsInstance<ShellTerminalWidget>()
                if (allWidgets.isNotEmpty()) {
                    logger.info("找到了 ${allWidgets.size} 个ShellTerminalWidget，使用最新的")
                    allWidgets.lastOrNull()
                } else {
                    logger.warn("JBTerminalWidget存在但找不到对应的ShellTerminalWidget")
                    null
                }
            }
            else -> {
                logger.info("widget类型: ${widget.javaClass.name}")
                if (widget.javaClass.name.contains("Terminal")) {
                    logger.info("widget看起来是终端相关类型，尝试重新获取")
                    // 等待一段时间后重新获取
                    Thread.sleep(300)
                    val allWidgets = terminalManager.terminalWidgets.filterIsInstance<ShellTerminalWidget>()
                    if (allWidgets.isNotEmpty()) {
                        logger.info("重新获取到 ${allWidgets.size} 个ShellTerminalWidget")
                        allWidgets.lastOrNull()
                    } else {
                        logger.warn("重新获取后仍然没有找到ShellTerminalWidget")
                        null
                    }
                } else {
                    logger.error("widget不是终端类型，无法转换")
                    null
                }
            }
        }
    }

    /**
     * 从现有终端中选择最佳的widget
     * 优先选择有焦点的，然后选择最近使用的
     */
    private fun selectBestTerminalWidget(widgets: Set<ShellTerminalWidget>): ShellTerminalWidget? {
        if (widgets.isEmpty()) return null

        // 优先选择有焦点的终端
        for (widget in widgets) {
            try {
                if (widget.hasFocus()) {
                    logger.info("选择有焦点的终端")
                    return widget
                }
            } catch (e: Exception) {
                logger.debug("检查终端焦点状态时出错", e)
            }
        }

        // 如果没有焦点终端，选择第一个可用的
        logger.info("选择第一个可用终端")
        return widgets.firstOrNull()
    }

    /**
     * 检查终端插件是否可用
     */
    private fun isTerminalPluginAvailable(project: Project): Boolean {
        return try {
            val toolWindowManager = ToolWindowManager.getInstance(project)
            val terminalToolWindow = toolWindowManager.getToolWindow("Terminal")
            terminalToolWindow != null && terminalToolWindow.isAvailable
        } catch (e: Exception) {
            logger.warn("检查终端插件可用性时出错", e)
            false
        }
    }


    /**
     * 在任意类型的终端中执行命令
     * 支持ShellTerminalWidget和JBTerminalWidget等
     */
    private fun executeCommandInAnyTerminal(terminalWidget: Any, command: String) {
        try {
            logger.info("开始在终端执行命令: $command")
            logger.info("目标widget类型: ${terminalWidget.javaClass.name}")
            
            when (terminalWidget) {
                is ShellTerminalWidget -> {
                    // 使用原有的ShellTerminalWidget处理方式
                    executeCommandInTerminal(terminalWidget, command)
                }
                else -> {
                    // 处理其他类型的widget（如JBTerminalWidget$TerminalWidgetBridge）
                    executeCommandInGenericTerminal(terminalWidget, command)
                }
            }
            
        } catch (e: Exception) {
            logger.error("在任意终端执行命令失败: ${e.message}", e)
            throw e
        }
    }
    
    /**
     * 在通用终端widget中执行命令
     */
    private fun executeCommandInGenericTerminal(terminalWidget: Any, command: String) {
        try {
            logger.info("尝试在通用终端执行命令: $command")
            
            // 方法1: 尝试executeCommand方法
            try {
                val executeMethod = terminalWidget.javaClass.getMethod("executeCommand", String::class.java)
                executeMethod.invoke(terminalWidget, command)
                logger.info("通过executeCommand方法成功执行")
                return
            } catch (e: Exception) {
                logger.debug("executeCommand方法失败: ${e.message}")
            }
            
            // 方法2: 尝试sendText方法
            try {
                val sendTextMethod = terminalWidget.javaClass.getMethod("sendText", String::class.java)
                sendTextMethod.invoke(terminalWidget, command)
                logger.info("通过sendText方法成功执行")
                return
            } catch (e: Exception) {
                logger.debug("sendText方法失败: ${e.message}")
            }
            
            // 方法3: 尝试通过内部terminal对象
            try {
                if (terminalWidget.javaClass.name.contains("JBTerminalWidget")) {
                    val terminalField = terminalWidget.javaClass.getDeclaredField("terminal")
                        ?: terminalWidget.javaClass.superclass?.getDeclaredField("terminal")
                    
                    terminalField?.let { field ->
                        field.isAccessible = true
                        val terminal = field.get(terminalWidget)
                        if (terminal != null) {
                            // 尝试在terminal对象上执行命令
                            executeCommandOnTerminalObject(terminal, command)
                            logger.info("通过terminal对象成功执行")
                            return
                        }
                    }
                }
            } catch (e: Exception) {
                logger.debug("通过terminal对象执行失败: ${e.message}")
            }
            
            // 方法4: 尝试通过输入流写入
            try {
                val inputStreamField = terminalWidget.javaClass.getDeclaredField("inputStream")
                    ?: terminalWidget.javaClass.getDeclaredField("myInputStream")
                    
                inputStreamField?.let { field ->
                    field.isAccessible = true
                    val inputStream = field.get(terminalWidget)
                    if (inputStream != null) {
                        // 通过反射调用写入方法
                        val writeMethod = inputStream.javaClass.getMethod("write", ByteArray::class.java)
                        writeMethod.invoke(inputStream, (command + "\n").toByteArray())
                        logger.info("通过输入流成功执行")
                        return
                    }
                }
            } catch (e: Exception) {
                logger.debug("通过输入流执行失败: ${e.message}")
            }
            
            logger.error("所有通用终端执行方法都失败了")
            throw RuntimeException("无法在通用终端widget中执行命令")
            
        } catch (e: Exception) {
            logger.error("通用终端执行命令失败", e)
            throw e
        }
    }
    
    /**
     * 在terminal对象上执行命令
     */
    private fun executeCommandOnTerminalObject(terminal: Any, command: String) {
        val possibleMethods = listOf(
            "executeCommand" to arrayOf(String::class.java),
            "sendText" to arrayOf(String::class.java),
            "write" to arrayOf(String::class.java),
            "processInput" to arrayOf(String::class.java)
        )
        
        for ((methodName, paramTypes) in possibleMethods) {
            try {
                val method = terminal.javaClass.getMethod(methodName, *paramTypes)
                method.invoke(terminal, command)
                logger.info("通过terminal对象的${methodName}方法成功执行")
                return
            } catch (e: Exception) {
                logger.debug("terminal对象的${methodName}方法失败: ${e.message}")
            }
        }
        
        throw RuntimeException("无法在terminal对象上执行命令")
    }
    
    /**
     * 在任意类型的终端中异步执行命令
     */
    private suspend fun executeCommandInAnyTerminalAsync(terminalWidget: Any, command: String) {
        withContext(Dispatchers.Main) {
            try {
                logger.info("开始异步在终端执行命令: $command")
                logger.info("目标widget类型: ${terminalWidget.javaClass.name}")
                
                when (terminalWidget) {
                    is ShellTerminalWidget -> {
                        // 使用原有的ShellTerminalWidget异步处理方式
                        executeCommandInTerminalAsync(terminalWidget, command)
                    }
                    else -> {
                        // 异步处理其他类型的widget
                        executeCommandInGenericTerminal(terminalWidget, command)
                    }
                }
                
            } catch (e: Exception) {
                logger.error("异步在任意终端执行命令失败: ${e.message}", e)
                throw e
            }
        }
    }
    
    /**
     * 在终端中异步执行命令
     * 使用协程替代Thread.sleep，提供更好的异步体验
     */
    private suspend fun executeCommandInTerminalAsync(terminalWidget: ShellTerminalWidget, command: String) {
        withContext(Dispatchers.Main) {
            try {
                logger.info("开始异步执行命令: $command")
                logger.info("异步目标widget: $terminalWidget")
                logger.info("异步widget状态: hasFocus=${try { terminalWidget.hasFocus() } catch (e: Exception) { "无法获取($e)" }}")

                // 检查widget状态
                if (terminalWidget.isSessionRunning()) {
                    logger.info("异步：终端会话正在运行，可以执行命令")
                } else {
                    logger.warn("异步：终端会话未运行，可能无法执行命令")
                }

                // 使用官方API直接执行命令
                terminalWidget.executeCommand(command)
                logger.info("异步命令执行完成：使用官方API")

            } catch (e: Exception) {
                logger.error("异步执行终端命令失败: ${e.message}", e)
                logger.error("异步错误类型: ${e.javaClass.name}")
                logger.error("异步widget状态详情: $terminalWidget")
                throw e
            }
        }
    }

    /**
     * 在终端中执行命令（同步版本）
     */
    private fun executeCommandInTerminal(terminalWidget: ShellTerminalWidget, command: String) {
        try {
            logger.info("开始执行命令: $command")
            logger.info("目标widget: $terminalWidget")
            logger.info("widget状态: hasFocus=${try { terminalWidget.hasFocus() } catch (e: Exception) { "无法获取($e)" }}")

            // 检查widget状态
            if (terminalWidget.isSessionRunning()) {
                logger.info("终端会话正在运行，可以执行命令")
            } else {
                logger.warn("终端会话未运行，可能无法执行命令")
            }

            // 使用官方API直接执行命令
            terminalWidget.executeCommand(command)
            logger.info("命令执行完成：使用官方API")

        } catch (e: Exception) {
            logger.error("执行终端命令失败: ${e.message}", e)
            logger.error("错误类型: ${e.javaClass.name}")
            logger.error("widget状态详情: $terminalWidget")
            throw e
        }
    }


    /**
     * 检查终端可用性（优化版本）
     */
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
                    else -> {
                        // 检查是否有可用的终端widget
                        val widgets = terminalManager.terminalWidgets.filterIsInstance<ShellTerminalWidget>()
                        logger.info("检查到 ${widgets.size} 个终端widget")
                        TerminalAvailability.READY
                    }
                }
            }
        } catch (e: Exception) {
            logger.error("检查终端可用性失败", e)
            TerminalAvailability.ERROR
        }
    }

    /**
     * 激活终端工具窗口（协程版本）
     * 专门负责激活终端窗口，不创建终端
     */
    suspend fun activateTerminalWindowAsync(project: Project): Boolean {
        return withContext(Dispatchers.Main) {
            try {
                val terminalManager = TerminalToolWindowManager.getInstance(project)
                val toolWindow = terminalManager.toolWindow

                if (toolWindow != null && toolWindow.isAvailable) {
                    if (!toolWindow.isActive) {
                        toolWindow.activate(null)
                        logger.info("终端窗口已激活")
                    } else {
                        logger.info("终端窗口已处于激活状态")
                    }

                    // 简短延迟确保激活完成
                    delay(200)
                    true
                } else {
                    logger.warn("Terminal工具窗口不存在或不可用")
                    false
                }

            } catch (e: Exception) {
                logger.error("激活终端窗口失败", e)
                false
            }
        }
    }

    /**
     * 激活终端工具窗口（同步版本，兼容旧代码）
     * 警告: 这个方法使用runBlocking，可能阻塞UI线程，建议使用异步版本
     */
    @Deprecated("使用activateTerminalWindowAsync避免阻塞UI线程", ReplaceWith("activateTerminalWindowAsync(project)"))
    fun activateTerminalWindow(project: Project): Boolean {
        logger.warn("使用了同步版本的activateTerminalWindow，建议使用异步版本")
        return runBlocking {
            try {
                // 添加超时保护
                withTimeout(10000) { // 10秒超时
                    activateTerminalWindowAsync(project)
                }
            } catch (timeout: kotlinx.coroutines.TimeoutCancellationException) {
                logger.error("同步激活终端超时")
                false
            }
        }
    }
    
    /**
     * 获取所有终端的标题列表
     * 返回Map: 标题 -> Any (支持多种终端widget类型)
     */
    fun getAllTerminalTitles(project: Project): Map<String, Any> {
        return try {
            if (!isTerminalPluginAvailable(project)) {
                logger.warn("终端插件不可用，无法获取终端列表")
                return emptyMap()
            }
            
            val terminalManager = TerminalToolWindowManager.getInstance(project)
            val allWidgets = terminalManager.terminalWidgets
            val shellWidgets = allWidgets.filterIsInstance<ShellTerminalWidget>()
            
            logger.info("总共获取到 ${allWidgets.size} 个widget，其中 ${shellWidgets.size} 个是ShellTerminalWidget")
            
            val titleMap = mutableMapOf<String, Any>()
            
            // 优先处理ShellTerminalWidget
            shellWidgets.forEachIndexed { index, widget ->
                try {
                    val title = getTerminalTitleFromShellWidget(widget) ?: generateFallbackTitle(index, "Shell")
                    titleMap[title] = widget
                    logger.info("ShellWidget[$index]: 标题='$title'")
                } catch (e: Exception) {
                    logger.warn("获取ShellWidget[$index]标题失败: ${e.message}")
                    titleMap["Shell终端 ${index + 1}"] = widget
                }
            }
            
            // 处理其他类型的widget（如JBTerminalWidget$TerminalWidgetBridge）
            val otherWidgets = allWidgets.filterNot { it is ShellTerminalWidget }
            otherWidgets.forEachIndexed { index, widget ->
                try {
                    val title = getTerminalTitleFromGenericWidget(widget) ?: generateFallbackTitle(index, "Terminal")
                    titleMap[title] = widget
                    logger.info("GenericWidget[$index]: 标题='$title', 类型=${widget?.javaClass?.name}")
                } catch (e: Exception) {
                    logger.warn("获取GenericWidget[$index]标题失败: ${e.message}")
                    titleMap["终端 ${index + 1}"] = widget
                }
            }
            
            logger.info("成功获取 ${titleMap.size} 个终端标题: ${titleMap.keys}")
            titleMap
            
        } catch (e: Exception) {
            logger.error("获取终端标题列表失败", e)
            emptyMap()
        }
    }
    
    /**
     * 生成备用标题
     */
    private fun generateFallbackTitle(index: Int, type: String): String {
        return "${type}终端 ${index + 1}"
    }
    
    /**
     * 从ShellTerminalWidget获取标题
     */
    private fun getTerminalTitleFromShellWidget(widget: ShellTerminalWidget): String? {
        return getTerminalTitle(widget)
    }
    
    /**
     * 从通用widget获取标题（支持JBTerminalWidget等）
     */
    private fun getTerminalTitleFromGenericWidget(widget: Any?): String? {
        return try {
            if (widget == null) return null
            
            logger.info("开始获取通用widget标题，类型: ${widget.javaClass.name}")
            
            // 方法1: 尝试getPresentableName方法
            try {
                val presentableNameMethod = widget.javaClass.getMethod("getPresentableName")
                val presentableName = presentableNameMethod.invoke(widget) as? String
                if (!presentableName.isNullOrBlank()) {
                    logger.info("通过getPresentableName获取标题: $presentableName")
                    return presentableName
                }
            } catch (e: Exception) {
                logger.debug("getPresentableName方法失败: ${e.message}")
            }
            
            // 方法2: 尝试常见的标题字段
            val possibleFields = listOf("myTabName", "tabName", "title", "name", "myName", "myPresentableName")
            for (fieldName in possibleFields) {
                try {
                    val field = widget.javaClass.getDeclaredField(fieldName)
                    field.isAccessible = true
                    val value = field.get(widget) as? String
                    if (!value.isNullOrBlank()) {
                        logger.info("通过字段'$fieldName'获取标题: $value")
                        return value
                    }
                } catch (e: Exception) {
                    // 继续尝试下一个字段
                }
            }
            
            // 方法3: 尝试从JBTerminalWidget的内部获取
            try {
                // JBTerminalWidget$TerminalWidgetBridge可能有特殊的获取方式
                if (widget.javaClass.name.contains("JBTerminalWidget")) {
                    // 尝试获取terminal字段
                    val terminalField = widget.javaClass.getDeclaredField("terminal") 
                        ?: widget.javaClass.superclass?.getDeclaredField("terminal")
                        ?: widget.javaClass.getDeclaredField("myTerminal")
                    
                    terminalField?.let { field ->
                        field.isAccessible = true
                        val terminal = field.get(widget)
                        if (terminal != null) {
                            // 从terminal对象获取标题
                            val titleFromTerminal = getTerminalTitleFromObject(terminal)
                            if (!titleFromTerminal.isNullOrBlank()) {
                                logger.info("从terminal对象获取标题: $titleFromTerminal")
                                return titleFromTerminal
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                logger.debug("从JBTerminalWidget获取标题失败: ${e.message}")
            }
            
            // 方法4: toString解析
            val widgetStr = widget.toString()
            logger.info("Widget toString: $widgetStr")
            
            val patterns = listOf(
                """name[=:]?\s*([^,\]]+)""".toRegex(RegexOption.IGNORE_CASE),
                """title[=:]?\s*([^,\]]+)""".toRegex(RegexOption.IGNORE_CASE),
                """tab[=:]?\s*([^,\]]+)""".toRegex(RegexOption.IGNORE_CASE)
            )
            
            for (pattern in patterns) {
                val match = pattern.find(widgetStr)
                if (match != null) {
                    val extracted = match.groupValues[1].trim()
                    if (extracted.isNotBlank()) {
                        logger.info("从toString解析获取标题: $extracted")
                        return extracted
                    }
                }
            }
            
            logger.warn("所有方法都无法获取通用widget标题")
            null
            
        } catch (e: Exception) {
            logger.error("获取通用widget标题时发生严重错误", e)
            null
        }
    }
    
    /**
     * 从任意对象获取终端标题
     */
    private fun getTerminalTitleFromObject(obj: Any): String? {
        return try {
            val possibleMethods = listOf("getName", "getTitle", "getPresentableName")
            for (methodName in possibleMethods) {
                try {
                    val method = obj.javaClass.getMethod(methodName)
                    val result = method.invoke(obj) as? String
                    if (!result.isNullOrBlank()) {
                        return result
                    }
                } catch (e: Exception) {
                    // 继续下一个方法
                }
            }
            null
        } catch (e: Exception) {
            null
        }
    }
    
    /**
     * 获取单个终端的标题
     * 尝试多种方法获取终端标题
     */
    private fun getTerminalTitle(widget: ShellTerminalWidget): String? {
        return try {
            logger.info("开始获取终端标题，widget类型: ${widget.javaClass.name}")
            
            // 方法1: 尝试通过TerminalWidget的presentableName方法
            try {
                val presentableNameMethod = widget.javaClass.getMethod("getPresentableName")
                val presentableName = presentableNameMethod.invoke(widget) as? String
                if (!presentableName.isNullOrBlank()) {
                    logger.info("通过getPresentableName获取标题: $presentableName")
                    return presentableName
                }
            } catch (e: Exception) {
                logger.debug("getPresentableName方法失败: ${e.message}")
            }
            
            // 方法2: 尝试通过反射获取各种可能的字段
            val possibleFields = listOf("myTabName", "tabName", "title", "name", "myName", "myPresentableName")
            for (fieldName in possibleFields) {
                try {
                    val field = widget.javaClass.getDeclaredField(fieldName)
                    field.isAccessible = true
                    val value = field.get(widget) as? String
                    if (!value.isNullOrBlank()) {
                        logger.info("通过字段'$fieldName'获取标题: $value")
                        return value
                    }
                } catch (e: NoSuchFieldException) {
                    logger.debug("字段'$fieldName'不存在")
                } catch (e: Exception) {
                    logger.debug("获取字段'$fieldName'失败: ${e.message}")
                }
            }
            
            // 方法3: 尝试从父类或接口获取
            try {
                val allFields = widget.javaClass.declaredFields
                logger.info("所有可用字段: ${allFields.map { it.name }}")
                
                for (field in allFields) {
                    if (field.name.contains("name", ignoreCase = true) || 
                        field.name.contains("title", ignoreCase = true)) {
                        try {
                            field.isAccessible = true
                            val value = field.get(widget)
                            if (value is String && value.isNotBlank()) {
                                logger.info("通过字段扫描'${field.name}'获取标题: $value")
                                return value
                            }
                        } catch (e: Exception) {
                            logger.debug("获取字段'${field.name}'失败: ${e.message}")
                        }
                    }
                }
            } catch (e: Exception) {
                logger.debug("字段扫描失败: ${e.message}")
            }
            
            // 方法4: 尝试通过toString解析
            val widgetStr = widget.toString()
            logger.info("Widget toString: $widgetStr")
            
            // 尝试从toString中提取标题信息
            val patterns = listOf(
                """name[=:]?\s*([^,\]]+)""".toRegex(RegexOption.IGNORE_CASE),
                """title[=:]?\s*([^,\]]+)""".toRegex(RegexOption.IGNORE_CASE),
                """tab[=:]?\s*([^,\]]+)""".toRegex(RegexOption.IGNORE_CASE)
            )
            
            for (pattern in patterns) {
                val match = pattern.find(widgetStr)
                if (match != null) {
                    val extracted = match.groupValues[1].trim()
                    if (extracted.isNotBlank()) {
                        logger.info("从toString解析获取标题: $extracted")
                        return extracted
                    }
                }
            }
            
            logger.warn("所有方法都无法获取终端标题")
            null
            
        } catch (e: Exception) {
            logger.error("获取终端标题时发生严重错误", e)
            null
        }
    }
    
    /**
     * 根据终端标题发送消息
     * @param project 项目实例
     * @param terminalTitle 终端标题（部分匹配）
     * @param message 要发送的消息
     * @return 发送结果
     */
    fun sendToTerminalByTitle(project: Project, terminalTitle: String, message: String): TerminalResult {
        return try {
            logger.info("尝试发送消息到终端'$terminalTitle': ${message.take(50)}...")
            
            if (!isTerminalPluginAvailable(project)) {
                logger.warn("终端插件不可用")
                return TerminalResult.NO_TERMINAL_PLUGIN
            }
            
            val terminalTitles = getAllTerminalTitles(project)
            if (terminalTitles.isEmpty()) {
                logger.warn("没有找到任何终端")
                return TerminalResult.NO_ACTIVE_TERMINAL
            }
            
            // 查找匹配的终端（支持部分匹配，忽略大小写）
            val matchingTerminal = terminalTitles.entries.find { (title, _) ->
                title.contains(terminalTitle, ignoreCase = true)
            }
            
            if (matchingTerminal == null) {
                logger.warn("没有找到标题包含'$terminalTitle'的终端")
                logger.info("可用的终端标题: ${terminalTitles.keys}")
                return TerminalResult.ERROR("未找到标题包含'$terminalTitle'的终端。可用终端: ${terminalTitles.keys.joinToString(", ")}")
            }
            
            val (foundTitle, terminalWidget) = matchingTerminal
            logger.info("找到匹配终端: '$foundTitle'")
            
            // 执行命令 - 支持多种widget类型
            executeCommandInAnyTerminal(terminalWidget, message)
            logger.info("成功发送消息到终端'$foundTitle'")
            
            TerminalResult.SUCCESS
            
        } catch (e: Exception) {
            logger.error("按标题发送到终端失败", e)
            TerminalResult.ERROR("发送失败: ${e.message}")
        }
    }
    
    /**
     * 异步版本：根据终端标题发送消息
     */
    suspend fun sendToTerminalByTitleAsync(project: Project, terminalTitle: String, message: String): TerminalResult {
        return withContext(Dispatchers.Main) {
            try {
                logger.info("异步发送消息到终端'$terminalTitle': ${message.take(50)}...")
                
                if (!isTerminalPluginAvailable(project)) {
                    logger.warn("终端插件不可用")
                    return@withContext TerminalResult.NO_TERMINAL_PLUGIN
                }
                
                val terminalTitles = getAllTerminalTitles(project)
                if (terminalTitles.isEmpty()) {
                    logger.warn("没有找到任何终端")
                    return@withContext TerminalResult.NO_ACTIVE_TERMINAL
                }
                
                // 查找匹配的终端
                val matchingTerminal = terminalTitles.entries.find { (title, _) ->
                    title.contains(terminalTitle, ignoreCase = true)
                }
                
                if (matchingTerminal == null) {
                    logger.warn("没有找到标题包含'$terminalTitle'的终端")
                    return@withContext TerminalResult.ERROR("未找到标题包含'$terminalTitle'的终端。可用终端: ${terminalTitles.keys.joinToString(", ")}")
                }
                
                val (foundTitle, terminalWidget) = matchingTerminal
                logger.info("找到匹配终端: '$foundTitle'")
                
                // 异步执行命令 - 支持多种widget类型
                executeCommandInAnyTerminalAsync(terminalWidget, message)
                logger.info("异步成功发送消息到终端'$foundTitle'")
                
                TerminalResult.SUCCESS
                
            } catch (e: Exception) {
                logger.error("异步按标题发送到终端失败", e)
                TerminalResult.ERROR("发送失败: ${e.message}")
            }
        }
    }
    
    /**
     * 创建新的终端并执行命令
     * 专门用于启动Codex等特定CLI工具
     */
    suspend fun createNewTerminalWithCommand(project: Project, command: String, tabName: String): ShellTerminalWidget? {
        return withContext(Dispatchers.Main) {
            try {
                logger.info("创建新终端: $tabName, 命令: $command")
                
                // 1. 检查终端插件可用性
                if (!isTerminalPluginAvailable(project)) {
                    logger.warn("终端插件不可用")
                    return@withContext null
                }
                
                // 2. 获取终端管理器
                val terminalManager = TerminalToolWindowManager.getInstance(project)
                val toolWindow = terminalManager.toolWindow
                
                if (toolWindow != null && toolWindow.isAvailable) {
                    // 3. 激活终端窗口
                    if (!toolWindow.isActive) {
                        toolWindow.activate(null)
                    }
                    
                    // 4. 创建新终端标签
                    val workingDirectory = project.basePath ?: System.getProperty("user.dir")
                    val newWidget = createTerminalWidgetCompat(terminalManager, workingDirectory, tabName)
                    
                    if (newWidget != null) {
                        logger.info("成功创建新终端: $newWidget")
                        
                        // 5. 转换为可操作的widget
                        val shellWidget = tryConvertToShellTerminalWidget(newWidget, terminalManager)
                        
                        if (shellWidget != null) {
                            // 6. 等待终端初始化
                            delay(1500)
                            
                            // 7. 执行命令
                            executeCommandInTerminalAsync(shellWidget, command)
                            logger.info("已在新终端中执行命令: $command")
                            
                            return@withContext shellWidget
                        } else {
                            logger.error("无法转换widget为ShellTerminalWidget")
                        }
                    } else {
                        logger.error("创建终端widget失败")
                    }
                } else {
                    logger.error("终端工具窗口不可用")
                }
                
                null
                
            } catch (e: Exception) {
                logger.error("创建新终端失败", e)
                null
            }
        }
    }
}

/**
 * 终端发送结果
 */
sealed class TerminalResult {
    object SUCCESS : TerminalResult()
    object NO_TERMINAL_PLUGIN : TerminalResult()
    object NO_ACTIVE_TERMINAL : TerminalResult()
    data class ERROR(val message: String) : TerminalResult()

    fun isSuccess(): Boolean = this is SUCCESS

    fun getErrorMessage(): String = when (this) {
        is SUCCESS -> ""
        is NO_TERMINAL_PLUGIN -> "终端插件不可用，请确保终端插件已启用"
        is NO_ACTIVE_TERMINAL -> "没有活跃的终端会话，请先打开终端"
        is ERROR -> message
    }
}

/**
 * 终端可用性状态（简化版本）
 */
enum class TerminalAvailability {
    READY,              // 终端可用
    NO_PLUGIN,          // 终端插件不存在
    NOT_AVAILABLE,      // 终端插件不可用
    ERROR;              // 检查过程出错

    /**
     * 获取用户友好的帮助信息
     */
    fun getHelpMessage(): String {
        return when (this) {
            READY -> "终端已准备就绪"
            NO_PLUGIN -> "终端插件未安装或已禁用。\n解决方案：\n1. 在设置中启用Terminal插件\n2. 重启IntelliJ IDEA"
            NOT_AVAILABLE -> "终端功能当前不可用。\n解决方案：\n1. 检查项目是否正确打开\n2. 尝试重新打开Terminal窗口"
            ERROR -> "检查终端状态时发生错误。\n请查看IDE日志了解详细信息。"
        }
    }
}
