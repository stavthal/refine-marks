package net.sthlabs.refinemarks.actions

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.LocalFileSystem
import net.sthlabs.refinemarks.MarkStore
import net.sthlabs.refinemarks.core.MarkStatus
import net.sthlabs.refinemarks.core.selectedLines
import net.sthlabs.refinemarks.send.CliSender
import net.sthlabs.refinemarks.ui.MarkOps
import net.sthlabs.refinemarks.ui.NoteDialog

/** Select lines (or put the caret on one), write what the AI should change. Works in diffs too. */
class MarkLinesAction : DumbAwareAction() {
  override fun getActionUpdateThread() = ActionUpdateThread.BGT

  override fun update(e: AnActionEvent) {
    val editor = e.getData(CommonDataKeys.EDITOR)
    val file = editor?.let { FileDocumentManager.getInstance().getFile(it.document) }
    // The left side of a diff is an old revision with no real file: nothing to mark there.
    e.presentation.isEnabledAndVisible = e.project != null && file != null && file.isInLocalFileSystem
  }

  override fun actionPerformed(e: AnActionEvent) {
    val project = e.project ?: return
    val editor = e.getData(CommonDataKeys.EDITOR) ?: return
    val document = editor.document
    val file = FileDocumentManager.getInstance().getFile(document) ?: return
    val selection = editor.selectionModel
    val startLine = document.getLineNumber(selection.selectionStart)
    val endLine = document.getLineNumber(selection.selectionEnd)
    val lines = selectedLines(startLine, endLine, selection.selectionEnd - document.getLineStartOffset(endLine), selection.hasSelection())
    val code = document.getText(TextRange(document.getLineStartOffset(lines.first), document.getLineEndOffset(lines.last)))
    val where = if (lines.first == lines.last) "line ${lines.first + 1}" else "lines ${lines.first + 1} to ${lines.last + 1}"

    val note = NoteDialog.ask(project, "What should the AI change in ${file.name}, $where?", "Mark for AI Refinement") ?: return
    MarkStore.get(project).add(file, lines.first, lines.last, code, note)
    selection.removeSelection()
  }
}

class SendToCliAction : DumbAwareAction() {
  override fun getActionUpdateThread() = ActionUpdateThread.BGT

  override fun update(e: AnActionEvent) {
    val project = e.project
    e.presentation.isEnabled = project != null && MarkStore.get(project).active().isNotEmpty()
  }

  override fun actionPerformed(e: AnActionEvent) {
    CliSender.send(e.project ?: return)
  }
}

class CopyPromptAction : DumbAwareAction() {
  override fun getActionUpdateThread() = ActionUpdateThread.BGT

  override fun update(e: AnActionEvent) {
    val project = e.project
    e.presentation.isEnabled = project != null && MarkStore.get(project).active().isNotEmpty()
  }

  override fun actionPerformed(e: AnActionEvent) {
    val project = e.project ?: return
    CliSender.copyPrompt(project, MarkStore.get(project).active(), "")
  }
}

class ClearDoneAction : DumbAwareAction() {
  override fun getActionUpdateThread() = ActionUpdateThread.BGT

  override fun update(e: AnActionEvent) {
    val project = e.project
    e.presentation.isEnabled = project != null && MarkStore.get(project).all().any { it.status == MarkStatus.DONE }
  }

  override fun actionPerformed(e: AnActionEvent) {
    val project = e.project ?: return
    val store = MarkStore.get(project)
    store.remove(store.all().filter { it.status == MarkStatus.DONE }.map { it.id })
  }
}

class OpenMarksFileAction : DumbAwareAction() {
  override fun getActionUpdateThread() = ActionUpdateThread.BGT

  override fun update(e: AnActionEvent) {
    e.presentation.isEnabled = e.project != null
  }

  override fun actionPerformed(e: AnActionEvent) {
    val project = e.project ?: return
    val store = MarkStore.get(project)
    store.saveNow()
    val file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(store.marksPath)
      ?: return MarkOps.notify(project, "Could not open ${store.marksPath}")
    FileEditorManager.getInstance(project).openFile(file, true)
  }
}
