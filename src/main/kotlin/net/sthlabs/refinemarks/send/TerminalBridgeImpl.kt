package net.sthlabs.refinemarks.send

import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindowManager
import com.intellij.util.concurrency.AppExecutorUtil
import org.jetbrains.plugins.terminal.TerminalToolWindowManager
import java.util.concurrent.TimeUnit

/**
 * Types the message into a running CLI (Claude Code, Codex, ...) in an IntelliJ terminal tab.
 * Writes straight to the tab's pty, the way keystrokes arrive, then presses Enter a moment later
 * so the CLI does not treat text and Enter as one paste.
 */
class TerminalBridgeImpl : TerminalBridge {
  override fun send(project: Project, text: String, tabHint: String): String? {
    val toolWindow = ToolWindowManager.getInstance(project).getToolWindow("Terminal") ?: return null
    for (content in toolWindow.contentManager.contents) {
      val widget = TerminalToolWindowManager.findWidgetByContent(content) ?: continue
      val name = content.displayName.orEmpty()
      val title = runCatching { widget.terminalTitle.buildTitle() }.getOrDefault("")
      if (!name.contains(tabHint, ignoreCase = true) && !title.contains(tabHint, ignoreCase = true)) continue

      val tty = runCatching { widget.ttyConnector }.getOrNull()
      if (tty != null) {
        tty.write(text)
        AppExecutorUtil.getAppScheduledExecutorService().schedule({ runCatching { tty.write("\r") } }, 150, TimeUnit.MILLISECONDS)
      } else {
        widget.sendCommandToExecute(text)
      }
      toolWindow.contentManager.setSelectedContent(content)
      toolWindow.activate(null)
      return name.ifBlank { title }
    }
    return null
  }
}
