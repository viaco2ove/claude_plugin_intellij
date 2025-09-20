package com.anthropic.code.plugin.claude_plugin

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindowManager
import org.jetbrains.plugins.terminal.TerminalToolWindowManager
import org.jetbrains.plugins.terminal.ShellTerminalWidget
import com.intellij.openapi.diagnostic.Logger
import kotlinx.coroutines.*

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

    suspend fun createNewTerminalWithCommand(project: Project, command: String, tabName: String): ShellTerminalWidget? {
        return withContext(Dispatchers.Main) {
            try {
                val terminalManager = TerminalToolWindowManager.getInstance(project)
                val toolWindow = terminalManager.toolWindow
                
                if (toolWindow != null && toolWindow.isAvailable) {
                    toolWindow.activate(null)
                    val workingDirectory = project.basePath ?: System.getProperty("user.dir")
                    
                    @Suppress("DEPRECATION")
                    @SuppressWarnings("deprecated")
                    val newWidget = terminalManager.createLocalShellWidget(workingDirectory, tabName)
                    
                    delay(1000)
                    newWidget.executeCommand(command)
                    return@withContext newWidget
                }
                null
            } catch (e: Exception) {
                logger.error("创建终端失败", e)
                null
            }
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
            
            // 激活找到的终端
            contentManager.setSelectedContent(foundContent)
            logger.info("已激活终端: '${foundContent.displayName}'")
            
            // 步骤2: 查看是什么终端引擎类型什么具体的类
            analyzeTerminalDetails(terminalManager, foundContent)
            
            TerminalResult.ERROR("功能开发中 - 终端分析完成")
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
