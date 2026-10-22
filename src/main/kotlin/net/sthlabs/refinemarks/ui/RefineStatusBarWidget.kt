package net.sthlabs.refinemarks.ui

import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.StatusBar
import com.intellij.openapi.wm.StatusBarWidget
import com.intellij.openapi.wm.StatusBarWidgetFactory
import com.intellij.openapi.wm.ToolWindowManager
import com.intellij.util.Consumer
import net.sthlabs.refinemarks.MarkStore
import java.awt.Component
import java.awt.event.MouseEvent

class RefineStatusBarWidgetFactory : StatusBarWidgetFactory {
  override fun getId() = ID
  override fun getDisplayName() = "Refine Marks"
  override fun createWidget(project: Project): StatusBarWidget = RefineStatusBarWidget(project)

  companion object {
    const val ID = "RefineMarksStatus"
  }
}

/** "Refine: 3 open" in the status bar; empty when nothing waits for the AI. */
class RefineStatusBarWidget(private val project: Project) : StatusBarWidget, StatusBarWidget.TextPresentation {
  override fun ID() = RefineStatusBarWidgetFactory.ID

  override fun install(statusBar: StatusBar) {
    MarkStore.get(project).addListener(this) { statusBar.updateWidget(ID()) }
  }

  override fun getPresentation() = this

  override fun getText(): String {
    val open = MarkStore.get(project).active().size
    return if (open == 0) "" else "Refine: $open open"
  }

  override fun getAlignment() = Component.CENTER_ALIGNMENT

  override fun getTooltipText() = "Marks waiting for the AI. Click to open Refine Marks."

  override fun getClickConsumer() = Consumer<MouseEvent> {
    ToolWindowManager.getInstance(project).getToolWindow(RefineMarksToolWindowFactory.ID)?.activate(null)
  }

  override fun dispose() {}
}
