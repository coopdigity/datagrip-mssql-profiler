package com.github.sqlserverprofiler.actions

import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.wm.ToolWindowManager

/**
 * Action to start profiling from the database view context menu
 */
class StartProfilingAction : AnAction() {

    companion object {
        private val LOG = Logger.getInstance(StartProfilingAction::class.java)
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return

        LOG.info("Start profiling action triggered")

        // Open the profiler tool window
        val toolWindowManager = ToolWindowManager.getInstance(project)
        val toolWindow = toolWindowManager.getToolWindow("SQL Server Profiler")
        toolWindow?.show()

        // TODO: Get selected data source and start profiling
    }

    override fun update(e: AnActionEvent) {
        // Only enable this action when a project is open
        e.presentation.isEnabled = e.project != null
    }
}
