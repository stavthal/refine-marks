package net.sthlabs.refinemarks.send

import com.intellij.openapi.components.BaseState
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.SimplePersistentStateComponent
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.service
import com.intellij.openapi.options.BoundConfigurable
import com.intellij.openapi.ui.DialogPanel
import com.intellij.ui.SimpleListCellRenderer
import com.intellij.ui.dsl.builder.AlignX
import com.intellij.ui.dsl.builder.bindItem
import com.intellij.ui.dsl.builder.bindText
import com.intellij.ui.dsl.builder.panel

enum class SendTarget(val label: String) {
  AUTO("IntelliJ terminal tab running the CLI, else clipboard"),
  TERMINAL("IntelliJ terminal tab only"),
  COMMAND("Custom shell command"),
  CLIPBOARD("Clipboard only (full prompt)"),
}

@Service(Service.Level.APP)
@State(name = "RefineMarksSettings", storages = [Storage("refine-marks.xml")])
class RefineSettings : SimplePersistentStateComponent<RefineSettings.Settings>(Settings()) {
  class Settings : BaseState() {
    var target by enum(SendTarget.AUTO)
    var message by string(DEFAULT_MESSAGE)
    var terminalTabHint by string(DEFAULT_TAB_HINT)
    var customCommand by string("")
  }

  companion object {
    const val DEFAULT_MESSAGE = "/refine"
    const val DEFAULT_TAB_HINT = "claude"

    fun get(): Settings = service<RefineSettings>().state
  }
}

class RefineSettingsConfigurable : BoundConfigurable("Refine Marks") {
  override fun createPanel(): DialogPanel {
    val settings = RefineSettings.get()
    return panel {
      row("Send marks to:") {
        comboBox(SendTarget.entries, SimpleListCellRenderer.create<SendTarget?>("") { it?.label ?: "" })
          .bindItem({ settings.target }, { settings.target = it ?: SendTarget.AUTO })
      }
      row("Message:") {
        textField()
          .bindText({ settings.message ?: RefineSettings.DEFAULT_MESSAGE }, { settings.message = it })
          .comment("Typed into the terminal tab, or passed to the custom command as {message}.")
      }
      row("Terminal tab name contains:") {
        textField().bindText({ settings.terminalTabHint ?: RefineSettings.DEFAULT_TAB_HINT }, { settings.terminalTabHint = it })
      }
      row("Custom command:") {
        textField()
          .align(AlignX.FILL)
          .bindText({ settings.customCommand ?: "" }, { settings.customCommand = it })
          .comment(
            "Runs with zsh in the project folder. Placeholders: {message}, {promptFile}, {project}.<br>" +
              "cmux: <code>cmux send --surface surface:2 {message} &amp;&amp; cmux send-key --surface surface:2 enter</code><br>" +
              "tmux: <code>tmux send-keys -t claude {message} Enter</code>",
          )
      }
    }
  }
}
