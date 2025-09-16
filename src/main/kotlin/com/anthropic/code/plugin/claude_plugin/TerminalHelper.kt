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
     * 使用协程提供更好的异步体验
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
                    }

                    // 检查是否需要创建新的终端会话
                    val widgets = terminalManager.terminalWidgets.filterIsInstance<ShellTerminalWidget>()
                    if (widgets.isEmpty()) {
                        logger.info("没有终端会话，创建新的")
                        try {
                            val workingDirectory = project.basePath ?: "."
                            val tabName = "Claude Terminal ${System.currentTimeMillis()}"
                            val newWidget = createTerminalWidgetCompat(terminalManager, workingDirectory, tabName)
                            logger.info("成功创建新的终端会话: $newWidget, 类型: ${newWidget?.javaClass?.name}")
                            logger.info("异步创建使用参数: workingDirectory=$workingDirectory, tabName=$tabName")
                            
                            // 验证创建是否成功
                            if (newWidget != null) {
                                delay(200) // 等待widget完全初始化
                                val refreshedWidgets = terminalManager.terminalWidgets.filterIsInstance<ShellTerminalWidget>()
                                logger.info("创建后重新检查，现在有 ${refreshedWidgets.size} 个ShellTerminalWidget")
                                
                                // 额外检查新创建的widget类型
                                if (newWidget is ShellTerminalWidget) {
                                    logger.info("异步创建的widget确认为ShellTerminalWidget类型")
                                } else {
                                    logger.info("异步创建的widget类型: ${newWidget.javaClass.name}")
                                }
                            }
                        } catch (e: Exception) {
                            logger.warn("创建新终端会话失败", e)
                        }
                    } else {
                        logger.info("找到 ${widgets.size} 个现有终端会话")
                    }

                    // 使用协程延迟确保激活完成，但限制最大等待时间
                    delay(500)  // 减少延迟时间，提高响应速度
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