# Refine Marks

IntelliJ plugin for reviewing code an AI wrote. Mark the lines that need more work, add a note, and hand the marks to your CLI agent (Claude Code first). The AI fixes each mark and resolves it; the band in the editor turns green with its reply.

```
select lines + note ──> m1 OPEN (yellow band)
Send Marks to CLI ──> "/refine" typed into the Claude tab
Claude fixes the code, resolves m1 ──> m1 DONE (green band, reply on hover)
```

## Install

Needs IntelliJ IDEA 2025.3 (build 253). No Gradle: `build.sh` compiles with the Kotlin compiler bundled in IntelliJ, against the installed IDE's jars.

```bash
./build.sh test      # build + self checks
./build.sh install   # copy into IntelliJ's plugins folder, then restart IntelliJ
./build.sh skill     # copy the /refine skill into ~/.claude/skills/refine
```

Or install `build/refine-marks-0.1.0.zip` with Settings > Plugins > ⚙ > Install Plugin from Disk.

## Use

| What | How |
|---|---|
| Mark lines | Select lines (or put the caret on one) in an editor or the right side of a diff. Right click > **Mark for AI Refinement**, or `⌃⌥⇧M`. Write the note. |
| See marks | Yellow band + gutter icon. Hover for note and AI reply. Click the icon to edit the note, right click for Done, Reopen, Delete. |
| All marks | **Refine Marks** tool window (bottom). Double click jumps to the code. Status bar shows "Refine: 2 open". |
| Hand off | **Send Marks to CLI** (`⌃⌥⇧S`, or the ▶ in the tool window). |
| Any other CLI | **Copy Marks as Prompt**: a full prompt with file:lines, code and note per mark. |

Colours: yellow open, blue sent, green done, red rejected, grey stale.
Editing the note of a finished mark reopens it.

## How the AI gets the marks

1. **MCP (best)**: the plugin adds `refine_list_marks`, `refine_resolve_mark`, `refine_reject_mark` to IntelliJ's own MCP server. Turn it on in Settings > Tools > MCP Server, then connect Claude Code with the page's client auto configuration, or by hand: `claude mcp add --transport sse jetbrains http://127.0.0.1:64342/sse` (64342 is the default port). Resolving a mark updates the editor at once.
2. **File**: every change is written to `~/.refine-marks/<project path with / as ->/marks.json`. The AI may change `status`, `reply`, `updatedAt` there; the plugin picks it up within a second. Nothing is written inside your repo.

The `/refine` skill (`claude/skills/refine/SKILL.md`) uses MCP when connected and the file otherwise.

## Send settings

Settings > Tools > Refine Marks:

- **Auto** (default): types `/refine` into the IntelliJ terminal tab whose name contains `claude`, else copies the full prompt.
- **IntelliJ terminal tab only**.
- **Custom shell command**, for a CLI running outside IntelliJ. Placeholders `{message}`, `{promptFile}`, `{project}`:
  - cmux: `cmux send --surface surface:2 {message} && cmux send-key --surface surface:2 enter`
  - tmux: `tmux send-keys -t claude {message} Enter`
- **Clipboard only**.

## Layout

```
src/main/kotlin/net/sthlabs/refinemarks/
  core/      model, marks.json, prompt, line math (no IDE code, covered by src/test SelfCheck)
  MarkStore.kt        marks of a project, file sync
  MarkHighlighter.kt  bands, gutter icons, line tracking
  actions/   Mark, Send, Copy, Clear Done, Open marks.json
  ui/        tool window, status bar, gutter, colours
  send/      settings, CLI sender, terminal bridge
  mcp/       refine_* MCP tools
claude/skills/refine/SKILL.md   the /refine skill
smoke/      end to end test in a throwaway sandbox IDE: smoke/smoke.sh scenario
```

Working on the plugin with Claude Code: see `CLAUDE.md`.
