package net.sthlabs.refinemarks.ui

import com.intellij.icons.AllIcons
import com.intellij.openapi.editor.markup.TextAttributes
import com.intellij.ui.JBColor
import net.sthlabs.refinemarks.core.MarkStatus
import java.awt.Font
import javax.swing.Icon

/** Colours and icons per status: yellow open, blue sent, green done, red rejected, grey stale. */
object MarkLook {
  fun background(status: MarkStatus): JBColor = when (status) {
    MarkStatus.OPEN -> JBColor(0xFFF4C2, 0x4B4223)
    MarkStatus.SENT -> JBColor(0xDCEBFF, 0x23364F)
    MarkStatus.DONE -> JBColor(0xDDF3DD, 0x233F29)
    MarkStatus.REJECTED -> JBColor(0xFADCDC, 0x4A2727)
    MarkStatus.STALE -> JBColor(0xEBEBEB, 0x393B40)
  }

  fun accent(status: MarkStatus): JBColor = when (status) {
    MarkStatus.OPEN -> JBColor(0xC79A00, 0xE0B83A)
    MarkStatus.SENT -> JBColor(0x3D7FD9, 0x5A9BF0)
    MarkStatus.DONE -> JBColor(0x3E9E4F, 0x5FB86E)
    MarkStatus.REJECTED -> JBColor(0xD64545, 0xE06C6C)
    MarkStatus.STALE -> JBColor(0x8C8C8C, 0x8C8C8C)
  }

  fun icon(status: MarkStatus): Icon = when (status) {
    MarkStatus.OPEN -> AllIcons.General.Balloon
    MarkStatus.SENT -> AllIcons.Vcs.Push
    MarkStatus.DONE -> AllIcons.General.InspectionsOK
    MarkStatus.REJECTED -> AllIcons.General.Error
    MarkStatus.STALE -> AllIcons.General.Warning
  }

  fun attributes(status: MarkStatus): TextAttributes =
    TextAttributes(null, background(status), null, null, Font.PLAIN).apply { errorStripeColor = accent(status) }
}
