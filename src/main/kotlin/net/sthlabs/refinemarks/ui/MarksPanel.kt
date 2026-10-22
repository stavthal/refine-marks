package net.sthlabs.refinemarks.ui

import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.fileTypes.FileTypeManager
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.SimpleToolWindowPanel
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.ui.ColoredTreeCellRenderer
import com.intellij.ui.DoubleClickListener
import com.intellij.ui.PopupHandler
import com.intellij.ui.ScrollPaneFactory
import com.intellij.ui.SimpleTextAttributes
import com.intellij.ui.content.ContentFactory
import com.intellij.ui.treeStructure.Tree
import com.intellij.util.ui.tree.TreeUtil
import net.sthlabs.refinemarks.MarkStore
import net.sthlabs.refinemarks.core.RefineMark
import java.awt.event.KeyAdapter
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import javax.swing.JTree
import javax.swing.tree.DefaultMutableTreeNode
import javax.swing.tree.DefaultTreeModel
import javax.swing.tree.TreePath

class RefineMarksToolWindowFactory : ToolWindowFactory, DumbAware {
  override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
    val panel = MarksPanel(project)
    val content = ContentFactory.getInstance().createContent(panel, "", false)
    content.setDisposer(panel)
    toolWindow.contentManager.addContent(content)
  }

  companion object {
    const val ID = "Refine Marks"
  }
}

/** Marks grouped by file. Double click or Enter jumps to the code. */
class MarksPanel(private val project: Project) : SimpleToolWindowPanel(true, true), Disposable {
  private data class FileItem(val path: String, val count: Int)

  private val root = DefaultMutableTreeNode()
  private val model = DefaultTreeModel(root)
  private val tree = Tree(model)

  init {
    tree.isRootVisible = false
    tree.showsRootHandles = true
    tree.cellRenderer = Renderer()
    tree.emptyText.text = "No marks yet"
    tree.emptyText.appendSecondaryText(
      "Select lines in an editor or diff, then right click > Mark for AI Refinement",
      SimpleTextAttributes.GRAYED_ATTRIBUTES,
      null,
    )
    object : DoubleClickListener() {
      override fun onDoubleClick(event: MouseEvent): Boolean {
        selectedIds().firstOrNull()?.let { MarkOps.navigate(project, it) }
        return true
      }
    }.installOn(tree)
    tree.addKeyListener(object : KeyAdapter() {
      override fun keyPressed(e: KeyEvent) {
        if (e.keyCode == KeyEvent.VK_ENTER) selectedIds().firstOrNull()?.let { MarkOps.navigate(project, it) }
      }
    })

    val markActions = MarkOps.actions(::selectedIds)
    PopupHandler.installPopupMenu(tree, markActions, "RefineMarksPopup")

    val actions = ActionManager.getInstance()
    val toolbarGroup = DefaultActionGroup().apply {
      add(actions.getAction("RefineMarks.Send"))
      add(actions.getAction("RefineMarks.CopyPrompt"))
      addSeparator()
      addAll(*markActions.childActionsOrStubs)
      addSeparator()
      add(actions.getAction("RefineMarks.ClearDone"))
      add(actions.getAction("RefineMarks.OpenFile"))
    }
    toolbar = actions.createActionToolbar("RefineMarksToolbar", toolbarGroup, true)
      .apply { targetComponent = tree }
      .component
    setContent(ScrollPaneFactory.createScrollPane(tree))

    MarkStore.get(project).addListener(this) { rebuild() }
    rebuild()
  }

  /** Selected marks; a selected file means all its marks. */
  private fun selectedIds(): List<String> = (tree.selectionPaths ?: emptyArray()).flatMap { path ->
    val node = path.lastPathComponent as? DefaultMutableTreeNode ?: return@flatMap emptyList()
    when (val item = node.userObject) {
      is RefineMark -> listOf(item.id)
      is FileItem -> node.children().toList().mapNotNull { ((it as DefaultMutableTreeNode).userObject as? RefineMark)?.id }
      else -> emptyList()
    }
  }.distinct()

  private fun rebuild() {
    val selected = selectedIds().toSet()
    root.removeAllChildren()
    MarkStore.get(project).all().groupBy(RefineMark::file).toSortedMap().forEach { (file, marks) ->
      val fileNode = DefaultMutableTreeNode(FileItem(file, marks.size))
      marks.sortedBy(RefineMark::startLine).forEach { fileNode.add(DefaultMutableTreeNode(it)) }
      root.add(fileNode)
    }
    model.reload()
    TreeUtil.expandAll(tree)
    val paths = TreeUtil.treeNodeTraverser(root).filter(DefaultMutableTreeNode::class.java)
      .filter { (it.userObject as? RefineMark)?.id in selected }
      .map { TreePath(it.path) }
      .toList()
    if (paths.isNotEmpty()) tree.selectionPaths = paths.toTypedArray()
  }

  override fun dispose() {}

  private inner class Renderer : ColoredTreeCellRenderer() {
    override fun customizeCellRenderer(
      tree: JTree, value: Any?, selected: Boolean, expanded: Boolean, leaf: Boolean, row: Int, hasFocus: Boolean,
    ) {
      when (val item = (value as? DefaultMutableTreeNode)?.userObject) {
        is FileItem -> {
          val name = item.path.substringAfterLast('/')
          icon = FileTypeManager.getInstance().getFileTypeByFileName(name).icon
          append(name, SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES)
          append("  ${item.path.substringBeforeLast('/', "")}", SimpleTextAttributes.GRAYED_ATTRIBUTES)
          append("  ${item.count}", SimpleTextAttributes.GRAYED_ATTRIBUTES)
        }
        is RefineMark -> {
          icon = MarkLook.icon(item.status)
          append("${item.id}  ${item.lineLabel}  ", SimpleTextAttributes.GRAYED_ATTRIBUTES)
          append(item.note.lineSequence().first(), SimpleTextAttributes.REGULAR_ATTRIBUTES)
          append("  ${item.status.name.lowercase()}", SimpleTextAttributes(SimpleTextAttributes.STYLE_SMALLER, MarkLook.accent(item.status)))
          item.reply?.let { append("  AI: ${it.lineSequence().first()}", SimpleTextAttributes.GRAYED_ITALIC_ATTRIBUTES) }
          toolTipText = item.note
        }
      }
    }
  }
}
