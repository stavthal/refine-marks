# Refine Marks: IntelliJ plugin roadmap

Status 2026-10-22: **v0.1.0 built and smoke tested, ready for you to test.** How to install and use: `README.md`.

## Goal

You review code the AI wrote, inside IntelliJ (editor or diff view).
You select lines that need more work and add a short note.
The plugin keeps these marks and hands them to your CLI tool (Claude Code first).
The AI fixes each mark and reports back. The plugin shows which marks are done.

## How it works

Example: a review of `PaymentService.java` on branch `feature/payment-status`.

```
You (IntelliJ)                 Refine Marks plugin            Claude Code (CLI)
--------------                 -------------------            -----------------
select PaymentService.java
lines 120..131, press ⌃⌥⇧M,
note: "split the SUSPECT
branch into its own method"
            ------------------> mark m1, OPEN
                                yellow band + gutter icon
press ⌃⌥⇧S (Send Marks to CLI)
            ------------------> types "/refine" -------------> list OPEN marks
                                into the "claude"              read lines 120..131
                                terminal tab                   edit PaymentService.java
                                mark m1 DONE   <-------------- resolve m1, reply:
                                band turns green               "moved to markSuspect()"
                                reply on hover and in panel
```

```mermaid
sequenceDiagram
  participant You as You in IntelliJ
  participant P as Refine Marks plugin
  participant S as Mark store (MCP tools or marks.json)
  participant C as Claude Code
  You->>P: mark PaymentService.java 120..131, note "split the suspect branch"
  P->>S: m1 OPEN
  You->>P: Send Marks to CLI
  P->>C: "/refine" typed into the claude terminal tab
  C->>S: refine_list_marks
  C->>C: edit PaymentService.java
  C->>S: refine_resolve_mark(m1, "moved to markSuspect()")
  S->>P: change seen, file reloaded
  P->>You: band green, reply in panel
```

## Verified facts

- IntelliJ IDEA `2025.3.2` (build `253.30387.90`), bundled runtime JBR `21.0.9`.
- IntelliJ bundles a Kotlin `2.2.20` compiler (`plugins/Kotlin/kotlinc`). `build.sh` uses it: no Gradle.
- IntelliJ's MCP server plugin (`com.intellij.mcpServer`) has the extension point `mcpServer.mcpToolset`. Our tools join its server.
- IntelliJ reloads a file changed on disk only on IDE focus, and as one replacement from the first to the last changed character. The plugin handles both (see T3.4).

## Decisions (all answered: recommendations accepted)

| # | Question | Answer |
|---|---|---|
| D1 | Name and home | `Refine Marks`, `~/IdeaProjects/refine-marks`, own git repo (no commits yet), id `net.sthlabs.refinemarks`. Skill installed to `~/.claude/skills/refine`. |
| D2 | Where marks are saved | `~/.refine-marks/<project path with / as ->/marks.json`, outside every repo. |
| D3 | Language | Kotlin. |
| D4 | First hand off | File + skill + copy as prompt, then MCP tools. Both built. |
| D5 | How "Send" pushes | IntelliJ terminal tab (spike T5.1), clipboard fallback, custom shell command for cmux or tmux. |
| D6 | "Review mode" | IntelliJ editor and diff viewer. |
| D7 | Lowest IntelliJ version | `253` (2025.3). No upper bound set. |
| D8 | Gradle | Not used (your call). `build.sh` compiles with IntelliJ's own Kotlin compiler. |

## Phases and tasks

Each task has a **Verify** line. Evidence comes from the sandbox smoke test: a second IntelliJ with its own config, a sample git project, and a test helper plugin driven over MCP. Your running IntelliJ was not touched. The core of it is now in the repo: `smoke/smoke.sh scenario`.

### Phase 0: Setup

- [x] **T0.1** Decisions answered (table above).
- [x] **T0.2** Project without Gradle: `build.sh` compiles against the installed IDE's jars and packs `build/refine-marks-0.1.0.zip`.
  Verified: build green; sandbox log `Loaded custom plugins: Refine Marks (0.1.0)`.
- [x] **T0.3** `git init`, `.gitignore`, README. No commit.

### Phase 1: Mark lines

- [x] **T1.1** `RefineMark` model and `MarkStore` project service. Verified: self checks (json round trip, ids, merge).
- [x] **T1.2** "Mark for AI Refinement": editor and diff right click menu, `⌃⌥⇧M`, Tools > Refine Marks. Note dialog wraps; Enter saves, Shift+Enter adds a line.
  Verified: marked lines 4..6 in the editor through the dialog, saved as m3.
- [x] **T1.3** Coloured band + gutter icon, note on hover, click to edit, right click for Done, Reopen, Delete. Band moves with edits.
  Verified: 2 lines inserted above, m1 7..10 became 9..12 and m2 15..16 became 17..18 in marks.json.
- [x] **T1.4** Works in the diff viewer. Verified: marked line 11 inside a HEAD vs local diff (m4); bands show on the diff's right side.
- [x] **T1.5** Marks survive a restart (loaded from marks.json). Verified across 10 sandbox restarts.

### Phase 2: Review panel

- [x] **T2.1** Tool window "Refine Marks": marks grouped by file, lines, note, status, AI reply; double click or Enter jumps to the code; toolbar Send, Copy, Edit, Done, Reopen, Delete, Clear Done, Open marks.json. Verified on screenshot.
- [x] **T2.2** Status bar "Refine: N open". Verified on screenshot.

### Phase 3: Hand off through a file and a skill

- [x] **T3.1** marks.json written on every change, temp file + atomic rename. Verified with every scenario step.
- [x] **T3.2** "Copy Marks as Prompt". Prompt text covered by self checks; not run in the sandbox (it would overwrite your clipboard).
- [x] **T3.3** Skill `/refine` (`claude/skills/refine/SKILL.md`): MCP first, marks.json fallback. **Not yet run with a live Claude session: your first test.**
- [x] **T3.4** Plugin picks up AI changes to marks.json within a second, then reloads the marked file from disk so the code and band update without focusing IntelliJ.
  Verified: AI disk edit (header line on top + rewrite inside m1) and m1 DONE in the file: m1 landed at 10..13, the right lines.
  Bug found and fixed on the way: the reload cut the top of the band (11..13). The plugin now detects the cut edge and finds the code again.

### Phase 4: MCP tools

- [x] **T4.1** Tools register in IntelliJ's MCP server. Verified: `tools/list` shows `refine_list_marks`, `refine_resolve_mark`, `refine_reject_mark`.
- [x] **T4.2** Verified: list returns `currentCode`; resolve m2 turns DONE live; reject with `STALE` works; unknown id returns a clear error.
- [x] **T4.3** Skill prefers MCP, falls back to the file. Written; not run live.

### Phase 5: Push into the CLI

- [x] **T5.1** Spike results:
  a. Claude Code channel: not built. Needs Claude started with a channels flag; parked for later.
  b. IntelliJ terminal tab: **works.** Writes to the tab's pty, Enter 150 ms later. Verified: a tab named "claude" running `cat` received `/refine`.
  c. Clipboard fallback: built (Auto mode when no tab matches).
  Plus custom shell command for a CLI outside IntelliJ (cmux, tmux). Verified: command got `/refine` and the prompt file path.
- [x] **T5.2** "Send Marks to CLI" (`⌃⌥⇧S`, ▶ in the panel). Sent marks turn SENT (blue). Verified.
- [x] **T5.3** Settings > Tools > Refine Marks: target, message, tab name, custom command. Verified with the command target.

### Phase 6: Polish and install

- [x] **T6.1** Icons, empty state text, notifications; no keymap clash found for `⌃⌥⇧M` and `⌃⌥⇧S`.
- [ ] **T6.2** Install in your real IntelliJ and run one loop on a real project. **Yours:** steps below.
- [x] **T6.3** README with install, use, MCP and send settings.

## Your test (T6.2)

1. Restart IntelliJ (the plugin is already in its plugins folder).
2. Settings > Tools > MCP Server: enable it. Connect Claude Code with the page's auto configuration, or `claude mcp add --transport sse jetbrains http://127.0.0.1:64342/sse`. Restart `claude`. (Optional: without MCP the skill uses marks.json.)
3. Open a changed file, select lines, `⌃⌥⇧M`, write a note.
4. Start `claude` in an IntelliJ terminal tab (its name must contain "claude"), then `⌃⌥⇧S`.
5. Watch the band turn green with the reply.

## Known limits

- `Copy Marks as Prompt` and `Send` mark the marks SENT even if you never paste.
- A file never opened in IntelliJ is not tracked live; its marks keep their stored lines until you open it.
- The terminal send was tested with `cat`, not with Claude Code's own input box. If Claude treats it as a paste, raise the 150 ms delay in `TerminalBridgeImpl.kt`.
- `since-build` is `253` with no upper bound: a newer IntelliJ may load it unchecked.

## Later ideas

- More CLIs: Codex, Gemini, agy (works today through the custom command).
- Claude Code channel push (T5.1 a).
- Show marks in your Claude `review-mode` pane.
- Turn marks into GitHub PR review comments through the `pr-review` skill.
- Mark sets per branch.
- Threads: answer the AI reply in place (today: edit the note, the mark reopens).
