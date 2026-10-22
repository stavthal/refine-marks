package net.sthlabs.refinemarks.ui

import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextArea
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import java.awt.BorderLayout
import java.awt.event.ActionEvent
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import javax.swing.AbstractAction
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.KeyStroke
import javax.swing.text.DefaultEditorKit

/** Asks for a mark's note. Wraps long text. Enter saves, Shift+Enter adds a line. */
class NoteDialog(project: Project, private val question: String, title: String, initial: String) : DialogWrapper(project) {
  private val area = JBTextArea(initial, 4, 60).apply {
    lineWrap = true
    wrapStyleWord = true
  }

  init {
    this.title = title
    area.inputMap.put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "refine.save")
    area.inputMap.put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, InputEvent.SHIFT_DOWN_MASK), DefaultEditorKit.insertBreakAction)
    area.actionMap.put("refine.save", object : AbstractAction() {
      override fun actionPerformed(e: ActionEvent?) = doOKAction()
    })
    init()
  }

  override fun createCenterPanel(): JComponent = JPanel(BorderLayout(0, JBUI.scale(6))).apply {
    add(JBLabel(question), BorderLayout.NORTH)
    add(JBScrollPane(area), BorderLayout.CENTER)
    add(JBLabel("Enter saves, Shift+Enter adds a line").apply {
      foreground = UIUtil.getContextHelpForeground()
      font = JBUI.Fonts.smallFont()
    }, BorderLayout.SOUTH)
  }

  override fun getPreferredFocusedComponent(): JComponent = area

  companion object {
    /** The trimmed note, or null when cancelled or left empty. */
    fun ask(project: Project, question: String, title: String, initial: String = ""): String? {
      val dialog = NoteDialog(project, question, title, initial)
      return if (dialog.showAndGet()) dialog.area.text.trim().ifEmpty { null } else null
    }
  }
}
