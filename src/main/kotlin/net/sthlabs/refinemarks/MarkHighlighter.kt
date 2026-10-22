package net.sthlabs.refinemarks

import com.intellij.openapi.Disposable
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.editor.event.DocumentEvent
import com.intellij.openapi.editor.event.DocumentListener
import com.intellij.openapi.editor.event.EditorFactoryEvent
import com.intellij.openapi.editor.event.EditorFactoryListener
import com.intellij.openapi.editor.impl.DocumentMarkupModel
import com.intellij.openapi.editor.markup.HighlighterLayer
import com.intellij.openapi.editor.markup.HighlighterTargetArea
import com.intellij.openapi.editor.markup.RangeHighlighter
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.util.Alarm
import net.sthlabs.refinemarks.core.Cut
import net.sthlabs.refinemarks.core.RefineMark
import net.sthlabs.refinemarks.core.cutEdges
import net.sthlabs.refinemarks.core.relocate
import net.sthlabs.refinemarks.core.repairCut
import net.sthlabs.refinemarks.ui.MarkGutterRenderer
import net.sthlabs.refinemarks.ui.MarkLook
import java.util.concurrent.ConcurrentHashMap

/**
 * Draws each mark as a coloured band with a gutter icon, in every editor of the file,
 * diff viewers included (they share the document's markup). The band moves with edits,
 * and its new lines are written back to the store.
 */
@Service(Service.Level.PROJECT)
class MarkHighlighter(private val project: Project) : Disposable {
  private class Shown(val document: Document, var highlighter: RangeHighlighter, var mark: RefineMark)

  private val shown = ConcurrentHashMap<String, Shown>()
  private val cuts = ConcurrentHashMap<String, Cut>()
  private val lineSync = Alarm(Alarm.ThreadToUse.SWING_THREAD, this)

  init {
    MarkStore.get(project).addListener(this) { refresh() }
    EditorFactory.getInstance().eventMulticaster.addDocumentListener(object : DocumentListener {
      override fun beforeDocumentChange(event: DocumentEvent) {
        for ((id, s) in shown) {
          if (s.document !== event.document || !s.highlighter.isValid) continue
          val cut = cutEdges(s.highlighter.startOffset, s.highlighter.endOffset, event.offset, event.oldLength)
          if (cut.start || cut.end) cuts.merge(id, cut, Cut::plus)
        }
      }

      override fun documentChanged(event: DocumentEvent) {
        if (shown.values.any { it.document === event.document }) {
          lineSync.cancelAllRequests()
          lineSync.addRequest({ syncLines() }, 300)
        }
      }
    }, this)
  }

  /** Brings the bands in line with the store. Runs on the EDT. */
  fun refresh() {
    if (project.isDisposed) return
    val store = MarkStore.get(project)
    val marks = store.all().associateBy(RefineMark::id)
    shown.entries.removeIf { (id, s) -> (id !in marks).also { gone -> if (gone) s.highlighter.dispose() } }
    for (mark in marks.values) {
      val s = shown[mark.id]
      if (s == null) {
        val document = store.findFile(mark)?.let { FileDocumentManager.getInstance().getCachedDocument(it) } ?: continue
        if (document.textLength == 0) continue
        shown[mark.id] = Shown(document, draw(document, storedLines(document, mark), mark), mark)
      } else if (s.mark.status != mark.status || s.mark.note != mark.note || s.mark.reply != mark.reply || !s.highlighter.isValid) {
        // The AI just answered and has usually edited the file on disk: reload it now, not on the next IDE focus.
        if (s.mark.status != mark.status && !mark.status.isActive) {
          store.findFile(mark)?.let { VfsUtil.markDirtyAndRefresh(true, false, false, it) }
        }
        redraw(s, mark, if (s.highlighter.isValid) linesOf(s) else storedLines(s.document, mark))
      }
    }
  }

  private fun syncLines() {
    if (project.isDisposed) return
    val store = MarkStore.get(project)
    for ((id, s) in shown) {
      val mark = store.get(id) ?: continue
      val cut = cuts.remove(id)
      // A reload after the AI edited the file on disk can replace the whole range or cut one edge.
      val found = when {
        !s.highlighter.isValid -> relocate(s.document.text, mark.code, mark.startLine - 1, mark.endLine - 1)
        cut != null -> repairCut(s.document.text, mark.code, linesOf(s), mark.endLine - mark.startLine, cut)
        else -> null
      }
      found?.let {
        LOG.info("Refine mark $id was moved by a replacement, found again at lines ${it.first + 1}..${it.last + 1}")
        redraw(s, mark, it)
      }
      val lines = found ?: linesOf(s)
      if (lines.first + 1 != mark.startLine || lines.last + 1 != mark.endLine) {
        store.updateLines(id, lines.first + 1, lines.last + 1)
      }
    }
  }

  private fun redraw(s: Shown, mark: RefineMark, lines: IntRange) {
    s.highlighter.dispose()
    s.highlighter = draw(s.document, lines, mark)
    s.mark = mark
  }

  private fun linesOf(s: Shown): IntRange =
    s.document.getLineNumber(s.highlighter.startOffset)..s.document.getLineNumber(s.highlighter.endOffset)

  private fun storedLines(document: Document, mark: RefineMark): IntRange {
    val last = document.lineCount - 1
    val start = (mark.startLine - 1).coerceIn(0, last)
    return start..(mark.endLine - 1).coerceIn(start, last)
  }

  private fun draw(document: Document, lines: IntRange, mark: RefineMark): RangeHighlighter {
    val markup = DocumentMarkupModel.forDocument(document, project, true)
    return markup.addRangeHighlighter(
      document.getLineStartOffset(lines.first),
      document.getLineEndOffset(lines.last),
      HighlighterLayer.SELECTION - 1,
      MarkLook.attributes(mark.status),
      HighlighterTargetArea.LINES_IN_RANGE,
    ).apply {
      gutterIconRenderer = MarkGutterRenderer(project, mark)
      errorStripeTooltip = "${mark.id}: ${mark.note}"
    }
  }

  override fun dispose() {
    shown.values.forEach { it.highlighter.dispose() }
    shown.clear()
  }

  companion object {
    private val LOG = logger<MarkHighlighter>()

    fun get(project: Project): MarkHighlighter = project.service()
  }
}

/** Draws marks when a file opens, in a normal editor or a diff. */
class MarkEditorListener : EditorFactoryListener {
  override fun editorCreated(event: EditorFactoryEvent) {
    val project = event.editor.project ?: return
    if (!project.isDisposed) MarkHighlighter.get(project).refresh()
  }
}

class RefineStartup : ProjectActivity {
  override suspend fun execute(project: Project) {
    ApplicationManager.getApplication().invokeLater({ MarkHighlighter.get(project).refresh() }, project.disposed)
  }
}
