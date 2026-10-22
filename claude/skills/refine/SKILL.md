---
name: refine
description: Work through the review marks placed in IntelliJ with the Refine Marks plugin. Each mark is a line range plus a note saying what the AI should change. Use for "/refine", "refine marks", "work my marks", "do the review marks", or when IntelliJ typed /refine into this session. Fixes each open mark, then resolves it so the band in IntelliJ turns green with a reply.
---

# Refine marks

The user reviewed code in IntelliJ and marked lines that need more work. Each mark has a note. Work every open mark, one at a time, and report back on each.

## 1. Load the marks

Use the first source that works:

1. **MCP tools** (IntelliJ's MCP server is connected): call the tool whose name ends in `refine_list_marks` with `status: "OPEN"`. It returns `marksFile`, and per mark `currentCode` (the lines now) next to `code` (the lines when marked).
2. **The marks file**:
   ```bash
   root=$(git rev-parse --show-toplevel 2>/dev/null || pwd)
   f="$HOME/.refine-marks/$(printf '%s' "$root" | sed 's#[^A-Za-z0-9._]#-#g')/marks.json"
   [ -f "$f" ] || f=$(grep -l "\"project\": \"$root\"" "$HOME"/.refine-marks/*/marks.json 2>/dev/null | head -1)
   echo "$f"
   ```
   Read it. Work the marks with `status` `OPEN` or `SENT`.

No open marks: say so in one line and stop.

## 2. Work each mark, in file order

For each mark:

1. **Find the code.** Read the file around `startLine` to `endLine` (1 based). Lines may have moved: if the code there does not match, search the file for `code`. Still not found: resolve it as `STALE` (step 4) with the reason, change nothing.
2. **Understand the note.** If it is ambiguous, ask the user before editing. Do not guess.
3. **Change the code.** Do what the note asks, inside the marked code. If the note needs changes elsewhere (a caller, a test), make them and name them in the reply. Follow the repo's CLAUDE.md as usual (scope, tests, conventions).
4. **Resolve the mark**, right after its change:
   - MCP: `refine_resolve_mark(id, reply)`. Disagree with the note: `refine_reject_mark(id, reason)`, change no code. Code gone: `refine_reject_mark(id, reason, status: "STALE")`.
   - File: edit only that mark's `status` (`DONE`, `REJECTED` or `STALE`), `reply` and `updatedAt` (UTC, like `2026-10-22T15:04:00Z`). Use the Edit tool on the exact lines; never rewrite the whole file, IntelliJ writes it too.
   - `reply` is one line a reviewer can read next to the code: what changed, or why not.

## 3. Check

Run the smallest check that covers the touched code (compile, or the one relevant test class). Report a failure as it is.

## 4. Report

| Mark | File:lines | Status | Reply |
|---|---|---|---|

Then show `git diff` of the touched files.

## Rules

- Never delete marks. Never change `note`, `code`, `file` or the line fields.
- One mark at a time; resolve each before starting the next, so IntelliJ shows progress live.
- Never commit or push.
