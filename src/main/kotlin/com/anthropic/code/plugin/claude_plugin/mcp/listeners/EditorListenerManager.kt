package com.anthropic.code.plugin.claude_plugin.mcp.listeners

import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.editor.event.EditorFactoryEvent
import com.intellij.openapi.editor.event.EditorFactoryListener
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.ProjectManager
import com.intellij.openapi.startup.ProjectActivity
import java.util.concurrent.ConcurrentHashMap

/**
 * 编辑器监听器管理器
 * 负责管理所有编辑器相关的监听器，包括选择变更通知
 */
class EditorListenerManager : ProjectActivity, EditorFactoryListener {
    private val logger = logger<EditorListenerManager>()
    
    // 存储每个编辑器对应的选择监听器
    private val selectionListeners = ConcurrentHashMap<Editor, SelectionChangeNotifier>()
    
    // 存储每个项目的管理器实例
    companion object {
        private val instances = ConcurrentHashMap<Project, EditorListenerManager>()
        
        fun getInstance(project: Project): EditorListenerManager {
            return instances.computeIfAbsent(project) { EditorListenerManager() }
        }
    }

    override suspend fun execute(project: Project) {
        logger.info("启动编辑器监听器管理器: ${project.name}")
        instances[project] = this
        
        // 注册编辑器工厂监听器
        EditorFactory.getInstance().addEditorFactoryListener(this, project)
        
        // 为已存在的编辑器添加监听器
        val existingEditors = EditorFactory.getInstance().allEditors
        for (editor in existingEditors) {
            if (editor.project == project) {
                addSelectionListener(editor, project)
            }
        }
        
        logger.info("编辑器监听器管理器启动完成，已注册 ${selectionListeners.size} 个编辑器监听器")
    }

    override fun editorCreated(event: EditorFactoryEvent) {
        val editor = event.editor
        val project = editor.project
        
        if (project != null && instances.containsKey(project)) {
            logger.debug("新编辑器创建，添加选择监听器: ${editor.document.hashCode()}")
            addSelectionListener(editor, project)
        }
    }

    override fun editorReleased(event: EditorFactoryEvent) {
        val editor = event.editor
        logger.debug("编辑器释放，移除选择监听器: ${editor.document.hashCode()}")
        removeSelectionListener(editor)
    }

    /**
     * 为编辑器添加选择变更监听器
     */
    private fun addSelectionListener(editor: Editor, project: Project) {
        try {
            // 避免重复添加
            if (selectionListeners.containsKey(editor)) {
                return
            }
            
            val notifier = SelectionChangeNotifier(project)
            editor.selectionModel.addSelectionListener(notifier)
            selectionListeners[editor] = notifier
            
            logger.debug("已为编辑器添加选择监听器，当前总数: ${selectionListeners.size}")
        } catch (e: Exception) {
            logger.error("添加选择监听器失败", e)
        }
    }

    /**
     * 移除编辑器的选择变更监听器
     */
    private fun removeSelectionListener(editor: Editor) {
        try {
            val notifier = selectionListeners.remove(editor)
            if (notifier != null) {
                editor.selectionModel.removeSelectionListener(notifier)
                notifier.dispose()
                logger.debug("已移除编辑器选择监听器，剩余总数: ${selectionListeners.size}")
            }
        } catch (e: Exception) {
            logger.error("移除选择监听器失败", e)
        }
    }

    /**
     * 清理所有监听器
     */
    fun dispose(project: Project) {
        logger.info("清理编辑器监听器管理器: ${project.name}")
        
        try {
            // 移除所有选择监听器
            val editorsToRemove = selectionListeners.keys.filter { it.project == project }
            for (editor in editorsToRemove) {
                removeSelectionListener(editor)
            }
            
            // 从实例映射中移除
            instances.remove(project)
            
            logger.info("编辑器监听器管理器清理完成")
        } catch (e: Exception) {
            logger.error("清理编辑器监听器管理器失败", e)
        }
    }

    /**
     * 获取当前监听器统计信息
     */
    fun getStatistics(): String {
        return "活跃编辑器监听器: ${selectionListeners.size}"
    }

    /**
     * 启用/禁用选择变更通知
     */
    fun setSelectionNotificationEnabled(enabled: Boolean, project: Project) {
        logger.info("${if (enabled) "启用" else "禁用"}选择变更通知: ${project.name}")
        
        if (enabled) {
            // 重新添加监听器
            val editors = EditorFactory.getInstance().allEditors.filter { it.project == project }
            for (editor in editors) {
                addSelectionListener(editor, project)
            }
        } else {
            // 移除监听器
            val editorsToRemove = selectionListeners.keys.filter { it.project == project }
            for (editor in editorsToRemove) {
                removeSelectionListener(editor)
            }
        }
    }
}