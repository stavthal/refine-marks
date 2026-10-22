package harness

import com.intellij.mcpserver.McpToolset
import com.intellij.diff.DiffContentFactory
import com.intellij.diff.DiffManager
import com.intellij.diff.requests.SimpleDiffRequest
import com.intellij.openapi.actionSystem.ActionUiKind
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.editor.EditorKind
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.util.ui.UIUtil
import java.awt.Window
import javax.swing.JDialog
import javax.swing.text.JTextComponent
import com.intellij.mcpserver.annotations.McpDescription
import com.intellij.mcpserver.annotations.McpTool
import com.intellij.mcpserver.project
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.ex.ActionUtil
import com.intellij.openapi.actionSystem.impl.SimpleDataContext
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.wm.ToolWindowManager
import com.intellij.openapi.wm.WindowManager
import kotlinx.coroutines.currentCoroutineContext
import org.jetbrains.plugins.terminal.TerminalToolWindowManager
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Path
import javax.imageio.ImageIO

/** Test helper for smoke/smoke.sh: drives the sandbox IDE over MCP. Never shipped with the plugin. */
@Suppress("FunctionName")
class Harness : McpToolset {
  private fun <T> edt(block: () -> T): T {
    var result: T? = null
    ApplicationManager.getApplication().invokeAndWait({ result = block() }, ModalityState.any())
    @Suppress("UNCHECKED_CAST") return result as T
  }

  private suspend fun p(): Project = currentCoroutineContext().project

  @McpTool(name = "harness_screenshot")
  @McpDescription(description = "Paint the project frame into a PNG file")
  suspend fun harness_screenshot(@McpDescription(description = "png path") path: String): String {
    val project = p()
    return edt {
      val root = WindowManager.getInstance().getFrame(project)!!.rootPane
      val img = BufferedImage(root.width, root.height, BufferedImage.TYPE_INT_RGB)
      val g = img.createGraphics()
      root.paint(g)
      g.dispose()
      ImageIO.write(img, "png", File(path))
      "saved ${root.width}x${root.height}"
    }
  }

  @McpTool(name = "harness_goto")
  @McpDescription(description = "Open a file at a 1 based line, optionally select lines to endLine")
  suspend fun harness_goto(@McpDescription(description = "relative path") path: String, @McpDescription(description = "line") line: Int, @McpDescription(description = "end line, 0 for none") endLine: Int = 0): String {
    val project = p()
    return edt {
      val vf = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(Path.of(project.basePath!!, path))!!
      OpenFileDescriptor(project, vf, line - 1, 0).navigate(true)
      val editor = FileEditorManager.getInstance(project).selectedTextEditor!!
      if (endLine > 0) {
        val d = editor.document
        editor.selectionModel.setSelection(d.getLineStartOffset(line - 1), d.getLineEndOffset(endLine - 1))
      }
      "at ${editor.caretModel.logicalPosition.line + 1}, selection=${editor.selectionModel.selectedText?.lines()?.size ?: 0} lines"
    }
  }

  @McpTool(name = "harness_action")
  @McpDescription(description = "Run an action id with the selected editor")
  suspend fun harness_action(@McpDescription(description = "action id") actionId: String): String {
    val project = p()
    return edt {
      val action = ActionManager.getInstance().getAction(actionId) ?: return@edt "no action $actionId"
      val editor = FileEditorManager.getInstance(project).selectedTextEditor
      val ctx = SimpleDataContext.builder().add(CommonDataKeys.PROJECT, project).add(CommonDataKeys.EDITOR, editor).build()
      ActionUtil.invokeAction(action, ctx, "harness", null, null)
      "ran $actionId"
    }
  }

  @McpTool(name = "harness_toolwindow")
  @McpDescription(description = "Show a tool window")
  suspend fun harness_toolwindow(@McpDescription(description = "id") id: String): String {
    val project = p()
    return edt { ToolWindowManager.getInstance(project).getToolWindow(id)?.show(); "shown $id" }
  }

  @McpTool(name = "harness_terminal")
  @McpDescription(description = "Open a terminal tab with a name and run a command in it")
  suspend fun harness_terminal(@McpDescription(description = "tab name") tabName: String, @McpDescription(description = "command") command: String): String {
    val project = p()
    return edt {
      val w = TerminalToolWindowManager.getInstance(project).createShellWidget(project.basePath!!, tabName, true, false)
      w.sendCommandToExecute(command)
      "opened $tabName"
    }
  }

  @McpTool(name = "harness_terminal_text")
  @McpDescription(description = "Text of the terminal tab with that name")
  suspend fun harness_terminal_text(@McpDescription(description = "tab name") tabName: String): String {
    val project = p()
    return edt {
      val tw = ToolWindowManager.getInstance(project).getToolWindow("Terminal")!!
      val content = tw.contentManager.contents.firstOrNull { it.displayName == tabName } ?: return@edt "no tab; tabs=" + tw.contentManager.contents.map { it.displayName }
      TerminalToolWindowManager.findWidgetByContent(content)!!.getText().toString().trimEnd().takeLast(1500)
    }
  }
  @McpTool(name = "harness_diff")
  @McpDescription(description = "Open a diff of HEAD vs the working file")
  suspend fun harness_diff(@McpDescription(description = "relative path") path: String): String {
    val project = p()
    val head = ProcessBuilder("git", "show", "HEAD:$path").directory(File(project.basePath!!)).start().inputStream.readBytes().decodeToString()
    return edt {
      val vf = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(Path.of(project.basePath!!, path))!!
      val factory = DiffContentFactory.getInstance()
      DiffManager.getInstance().showDiff(project, SimpleDiffRequest("HEAD vs local", factory.create(project, head, vf.fileType), factory.create(project, vf), "HEAD", "Local"))
      "diff opened"
    }
  }

  @McpTool(name = "harness_mark")
  @McpDescription(description = "Select lines in the main or diff editor of a file and start the Mark action (its dialog stays open)")
  suspend fun harness_mark(@McpDescription(description = "relative path") path: String, @McpDescription(description = "start line") startLine: Int, @McpDescription(description = "end line") endLine: Int, @McpDescription(description = "use the diff editor") inDiff: Boolean): String {
    val project = p()
    return edt {
      val vf = LocalFileSystem.getInstance().findFileByNioFile(Path.of(project.basePath!!, path))!!
      val doc = FileDocumentManager.getInstance().getDocument(vf)!!
      val editor = EditorFactory.getInstance().getEditors(doc, project).firstOrNull { (it.editorKind == EditorKind.DIFF) == inDiff }
        ?: return@edt "no editor; kinds=" + EditorFactory.getInstance().getEditors(doc, project).map { it.editorKind }
      editor.selectionModel.setSelection(doc.getLineStartOffset(startLine - 1), doc.getLineEndOffset(endLine - 1))
      val action = ActionManager.getInstance().getAction("RefineMarks.Mark")
      val ctx = SimpleDataContext.builder().add(CommonDataKeys.PROJECT, project).add(CommonDataKeys.EDITOR, editor).build()
      val event = AnActionEvent.createEvent(action, ctx, null, "harness", ActionUiKind.NONE, null)
      action.update(event)
      if (!event.presentation.isEnabledAndVisible) return@edt "action disabled in ${editor.editorKind}"
      ApplicationManager.getApplication().invokeLater({ ActionUtil.invokeAction(action, ctx, "harness", null, null) }, ModalityState.nonModal())
      "mark dialog opening for ${editor.editorKind}"
    }
  }

  @McpTool(name = "harness_fill_dialog")
  @McpDescription(description = "Type text into the open dialog, screenshot it, and press OK")
  suspend fun harness_fill_dialog(@McpDescription(description = "text") text: String, @McpDescription(description = "png path for the dialog") shot: String): String = edt {
    val dialog = Window.getWindows().filterIsInstance<JDialog>().firstOrNull { it.isShowing } ?: return@edt "no dialog"
    val field = UIUtil.findComponentsOfType(dialog.rootPane, JTextComponent::class.java).first { it.isEditable }
    field.text = text
    val root = dialog.rootPane
    val img = BufferedImage(root.width, root.height, BufferedImage.TYPE_INT_RGB)
    val g = img.createGraphics(); root.paint(g); g.dispose()
    ImageIO.write(img, "png", File(shot))
    DialogWrapper.findInstance(field)!!.clickDefaultButton()
    "filled '${dialog.title}'"
  }
}
