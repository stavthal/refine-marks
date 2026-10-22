# CLAUDE.md: Refine Marks

IntelliJ plugin plus a Claude Code skill. You mark lines of AI-written code in the editor or a diff and add a note. The plugin hands the marks to a CLI agent. The agent fixes the code and resolves each mark through MCP tools or `marks.json`, and the band in the editor turns green.

Status and roadmap: `TASKS.md`. User docs: `README.md`.

## Rules

- **No Gradle, no Maven, no new dependencies.** `./build.sh` compiles with the Kotlin compiler bundled in IntelliJ, against the installed IDE's own jars. Use only what the IDE ships: platform APIs, Gson, kotlinx.
- **Target IntelliJ 2025.3 (build 253)** at `/Applications/IntelliJ IDEA.app`. `IDE_HOME` overrides the path. Check an API exists in that build (`javap` on the IDE jars) before using it.
- **Never test in the user's running IntelliJ.** Use `smoke/smoke.sh`: a second IDE with its own config and MCP port `64399`. Run `./build.sh install` only when asked; it needs an IDE restart.
- **Never commit or push unless asked.** Commit subject short, no attribution trailers.
- Keep examples and test data generic. No employer project names, ticket keys or paths.

## Commands

| Task | Command |
|---|---|
| Build the zip | `./build.sh` → `build/refine-marks-<version>.zip` |
| Build + self checks | `./build.sh test` |
| End to end in a sandbox IDE (~35 s) | `smoke/smoke.sh scenario`, then `smoke/smoke.sh down` |
| Call MCP tools in the sandbox | `smoke/smoke.sh call '[["refine_list_marks", {"status": "ALL"}]]'` |
| Look at the UI | `smoke/smoke.sh shot .smoke/shot.png`, then read the PNG |
| Install into the real IDE | `./build.sh install` (only when asked) |
| Install the skill | `./build.sh skill` → `~/.claude/skills/refine` |

The version lives in `src/main/resources/META-INF/plugin.xml` (`<version>`).

## Layout

```
src/main/kotlin/net/sthlabs/refinemarks/
  core/                 pure logic, no IntelliJ imports (Gson only): model, marks.json, prompt, slug, line math
  MarkStore.kt          marks of one project; writes marks.json, polls it every 1 s for the AI's changes
  MarkHighlighter.kt    bands + gutter icons; tracks lines through edits and reloads
  actions/Actions.kt    Mark, Send, Copy prompt, Clear done, Open marks.json
  ui/                   tool window, status bar, gutter renderer, colours, note dialog, shared mark ops
  send/                 settings page, CliSender, TerminalBridge (+ impl, terminal plugin only)
  mcp/                  refine_* tools on IntelliJ's MCP server (mcpServer plugin only)
src/main/resources/META-INF/
  plugin.xml            actions, shortcuts, extensions
  refine-marks-terminal.xml, refine-marks-mcp.xml   optional dependency configs
src/test/kotlin/.../core/SelfCheck.kt   plain main() checks for core/, run by ./build.sh test
smoke/                  sandbox smoke test: smoke.sh, MCP client, test harness plugin (never shipped)
claude/skills/refine/SKILL.md           the /refine skill
```

## Contracts (break one and the skill or saved marks break)

- **marks.json schema v1**: `version, project, branch, marks[]`; a mark is `id, file, startLine, endLine, code, note, status, reply, createdAt, updatedAt`. Status: `OPEN SENT DONE REJECTED STALE`.
- **Lines are 1 based and inclusive** in the model, the file and MCP. IntelliJ documents count from 0. Convert only at the edges: `MarkStore.add`, `MarkHighlighter`, `MarkOps.navigate`.
- **The AI owns only `status`, `reply`, `updatedAt`.** `mergeExternal` takes exactly those from disk; every other field is the plugin's.
- **Folder slug** in `MarksPaths.slug` equals the skill's `sed 's#[^A-Za-z0-9._]#-#g'` and `marks_file` in `smoke/smoke.sh`. Change all three or none.
- **MCP tool names and parameters** (`refine_list_marks`, `refine_resolve_mark`, `refine_reject_mark`) are used by `SKILL.md`. Rename both together.
- **Plugin id** `net.sthlabs.refinemarks` and settings component `RefineMarksSettings` in `refine-marks.xml`: renaming loses installs and settings.
- **Optional plugins**: only `send/TerminalBridgeImpl.kt` may touch terminal classes, only `mcp/` may touch `com.intellij.mcpserver`. They load through the optional configs; anything else referencing them crashes when those plugins are off.

## Threading

- `MarkStore`: all state under `lock`. Listeners run on the EDT through `invokeLater`. The disk poll runs on a pooled thread.
- `MarkHighlighter`: EDT only (store listeners, document listener, `Alarm` on the Swing thread).
- MCP tools run in coroutines off the EDT: document reads go inside `readAction`, VFS refresh before it.
- Every `AnAction` overrides `getActionUpdateThread`.

## Learned the hard way (all verified)

- IntelliJ reloads a file changed on disk only on IDE focus or an explicit refresh. The plugin refreshes a file when one of its marks gets an answer, and `refine_list_marks` refreshes before reading `currentCode`.
- A reload is one replacement from the first to the last changed character. A range marker then loses its start (or end) when the AI edits above and inside a mark. `cutEdges` catches it in `beforeDocumentChange`, then `repairCut` and `relocate` find the code again. Covered by `SelfCheck` and the smoke scenario.
- Diff viewers share the document's markup model, so bands show there for free. The left side (old revision) has no real file, so the Mark action hides there.
- `$default` keymap shortcuts turn ctrl into cmd on macOS. `plugin.xml` repeats each shortcut for `Mac OS X 10.5+`.
- Gson through its tree API only. Reflection into Kotlin data classes would make defaults null.
- MCP annotation descriptions must be compile-time constants: join strings with `+`, no `trimIndent()`.
- Kotlin sees `TerminalWidget.getText()` only as `getText()`, not `.text`.
- The terminal send writes to the tab's pty, then Enter 150 ms later, so the CLI does not read text plus Enter as one paste.
- The sandbox log shows SEVERE errors from the Kubernetes plugin (no licence there). They are not ours; the scenario checks for stack frames in `net.sthlabs.refinemarks` only.

## Definition of done

1. `./build.sh test` green. New logic in `core/` gets a check in `SelfCheck.kt`; keep `core/` free of IntelliJ imports.
2. `smoke/smoke.sh scenario` green for changes to the store, highlighter, MCP tools or sending. For UI changes, take a `shot` and look at it. Then `smoke/smoke.sh down`.
3. `TASKS.md` and `README.md` match the behaviour and commands. `SKILL.md` matches the contracts.
4. Show the diff. Commit only when asked.
