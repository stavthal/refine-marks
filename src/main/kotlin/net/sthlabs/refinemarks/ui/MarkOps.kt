package net.sthlabs.refinemarks.ui

import com.intellij.icons.AllIcons
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.editor.markup.GutterIconRenderer
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.text.StringUtil
import net.sthlabs.refinemarks.MarkStore
import net.sthlabs.refinemarks.core.MarkStatus
import net.sthlabs.refinemarks.core.RefineMark
import javax.swing.Icon

/** What you can do to a mark, from the gutter or from the tool window. */
object MarkOps {
  fun editNote(project: Project, id: String) {
    val store = MarkStore.get(project)
    val mark = store.get(id) ?: return
    val note = NoteDialog.ask(project, "Note for ${mark.id}, ${mark.file} ${mark.lineLabel}", "Edit Refine Mark", mark.note)
    if (note == null || note == mark.note) return
    // A new note on a finished mark means you want another round.
    store.update(id) { it.copy(note = note, status = if (it.status.isActive) it.status else MarkStatus.OPEN) }
  }

  fun setStatus(project: Project, ids: List<String>, status: MarkStatus) = MarkStore.get(project).setStatus(ids, status)

  fun delete(project: Project, ids: List<String>) = MarkStore.get(project).remove(ids)

  fun navigate(project: Project, id: String) {
    val store = MarkStore.get(project)
    val mark = store.get(id) ?: return
    val file = store.findFile(mark) ?: return notify(project, "${mark.file} no longer exists.", NotificationType.WARNING)
    OpenFileDescriptor(project, file, mark.startLine - 1, 0).navigate(true)
  }

  fun actions(ids: () -> List<String>): DefaultActionGroup = DefaultActionGroup(
    MarkIdsAction("Edit Note", AllIcons.Actions.Edit, ids) { p, list -> editNote(p, list.first()) },
    MarkIdsAction("Mark Done", AllIcons.Actions.Checked, ids) { p, list -> setStatus(p, list, MarkStatus.DONE) },
    MarkIdsAction("Reopen", AllIcons.Actions.Rollback, ids) { p, list -> setStatus(p, list, MarkStatus.OPEN) },
    MarkIdsAction("Delete Mark", AllIcons.General.Remove, ids) { p, list -> delete(p, list) },
  )

  fun notify(project: Project, text: String, type: NotificationType = NotificationType.INFORMATION) {
    NotificationGroupManager.getInstance().getNotificationGroup("Refine Marks").createNotification(text, type).notify(project)
  }
}

class MarkIdsAction(
  text: String,
  icon: Icon?,
  private val ids: () -> List<String>,
  private val run: (Project, List<String>) -> Unit,
) : DumbAwareAction(text, null, icon) {
  override fun getActionUpdateThread() = ActionUpdateThread.EDT

  override fun update(e: AnActionEvent) {
    e.presentation.isEnabled = e.project != null && ids().isNotEmpty()
  }

  override fun actionPerformed(e: AnActionEvent) {
    val project = e.project ?: return
    val list = ids()
    if (list.isNotEmpty()) run(project, list)
  }
}

class MarkGutterRenderer(private val project: Project, private val mark: RefineMark) : GutterIconRenderer() {
  override fun getIcon(): Icon = MarkLook.icon(mark.status)

  override fun getTooltipText(): String = buildString {
    append("<html><b>${mark.id}</b> &middot; ${mark.status.name.lowercase()}<br>")
    append(StringUtil.escapeXmlEntities(mark.note).replace("\n", "<br>"))
    mark.reply?.let { append("<br><br><i>AI: ${StringUtil.escapeXmlEntities(it)}</i>") }
    append("<br><br><small>Click to edit the note, right click for more.</small></html>")
  }

  override fun getClickAction() = MarkIdsAction("Edit Note", null, { listOf(mark.id) }) { p, list -> MarkOps.editNote(p, list.first()) }

  override fun getPopupMenuActions() = MarkOps.actions { listOf(mark.id) }

  override fun getAlignment() = Alignment.LEFT

  override fun isNavigateAction() = true

  override fun isDumbAware() = true

  override fun equals(other: Any?) = other is MarkGutterRenderer && other.mark == mark && other.project == project

  override fun hashCode() = mark.hashCode()
}
