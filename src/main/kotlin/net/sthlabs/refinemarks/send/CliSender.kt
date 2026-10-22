package net.sthlabs.refinemarks.send

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.util.ExecUtil
import com.intellij.notification.NotificationType
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.project.Project
import net.sthlabs.refinemarks.MarkStore
import net.sthlabs.refinemarks.core.MarkStatus
import net.sthlabs.refinemarks.core.MarksPaths
import net.sthlabs.refinemarks.core.PromptBuilder
import net.sthlabs.refinemarks.core.RefineMark
import net.sthlabs.refinemarks.ui.MarkOps
import java.awt.datatransfer.StringSelection
import java.nio.file.Files

/** Implemented in refine-marks-terminal.xml, only when the Terminal plugin is on. */
interface TerminalBridge {
  /** Types [text] into the first terminal tab whose name contains [tabHint]. Returns the tab name, or null when none matched. */
  fun send(project: Project, text: String, tabHint: String): String?
}

/** Hands the open marks to the CLI the way Settings > Tools > Refine Marks says. */
object CliSender {
  fun send(project: Project) {
    val store = MarkStore.get(project)
    val marks = store.active()
    if (marks.isEmpty()) return MarkOps.notify(project, "No open marks to send.")

    val settings = RefineSettings.get()
    val message = settings.message?.ifBlank { null } ?: RefineSettings.DEFAULT_MESSAGE
    val hint = settings.terminalTabHint?.ifBlank { null } ?: RefineSettings.DEFAULT_TAB_HINT
    store.saveNow()

    when (settings.target) {
      SendTarget.AUTO -> sendToTerminal(project, message, hint, marks) ?: copyPrompt(project, marks, "No terminal tab named \"$hint\". ")
      SendTarget.TERMINAL -> sendToTerminal(project, message, hint, marks)
        ?: MarkOps.notify(project, "No IntelliJ terminal tab with \"$hint\" in its name. Start your CLI in one.", NotificationType.WARNING)
      SendTarget.COMMAND -> runCommand(project, settings.customCommand.orEmpty(), message, marks)
      SendTarget.CLIPBOARD -> copyPrompt(project, marks, "")
    }
  }

  /** Puts the full prompt on the clipboard. Works with any CLI, no skill needed. */
  fun copyPrompt(project: Project, marks: List<RefineMark>, prefix: String) {
    val store = MarkStore.get(project)
    CopyPasteManager.getInstance().setContents(StringSelection(PromptBuilder.build(marks, store.marksPath.toString())))
    markSent(project, marks)
    MarkOps.notify(project, "${prefix}Copied ${marks.size} mark(s) as a prompt. Paste it into your CLI.")
  }

  private fun sendToTerminal(project: Project, message: String, hint: String, marks: List<RefineMark>): Unit? {
    val bridge = project.getService(TerminalBridge::class.java) ?: return null
    val tab = bridge.send(project, message, hint) ?: return null
    markSent(project, marks)
    MarkOps.notify(project, "Sent ${marks.size} mark(s) to terminal tab \"$tab\".")
    return Unit
  }

  private fun runCommand(project: Project, template: String, message: String, marks: List<RefineMark>) {
    if (template.isBlank()) {
      return MarkOps.notify(project, "Set a custom command in Settings > Tools > Refine Marks.", NotificationType.WARNING)
    }
    val store = MarkStore.get(project)
    val promptFile = MarksPaths.promptFile(store.projectPath)
    Files.createDirectories(promptFile.parent)
    Files.writeString(promptFile, PromptBuilder.build(marks, store.marksPath.toString()))
    val command = template
      .replace("{message}", shellQuote(message))
      .replace("{promptFile}", shellQuote(promptFile.toString()))
      .replace("{project}", shellQuote(store.projectPath))

    ApplicationManager.getApplication().executeOnPooledThread {
      val output = ExecUtil.execAndGetOutput(GeneralCommandLine("/bin/zsh", "-lc", command).withWorkDirectory(store.projectPath), 15_000)
      if (output.exitCode == 0 && !output.isTimeout) {
        markSent(project, marks)
        MarkOps.notify(project, "Sent ${marks.size} mark(s) with the custom command.")
      } else {
        val why = if (output.isTimeout) "timed out after 15 s" else "exit ${output.exitCode}: ${output.stderr.trim().take(300)}"
        MarkOps.notify(project, "Custom command failed, $why", NotificationType.ERROR)
      }
    }
  }

  private fun markSent(project: Project, marks: List<RefineMark>) {
    MarkStore.get(project).setStatus(marks.filter { it.status == MarkStatus.OPEN }.map(RefineMark::id), MarkStatus.SENT)
  }

  fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
}
