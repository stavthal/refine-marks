package net.sthlabs.refinemarks.mcp

import com.google.gson.JsonObject
import com.intellij.mcpserver.McpExpectedError
import com.intellij.mcpserver.McpToolset
import com.intellij.mcpserver.annotations.McpDescription
import com.intellij.mcpserver.annotations.McpTool
import com.intellij.mcpserver.project
import com.intellij.openapi.application.readAction
import com.intellij.openapi.vfs.VfsUtil
import kotlinx.coroutines.currentCoroutineContext
import net.sthlabs.refinemarks.MarkStore
import net.sthlabs.refinemarks.core.MarkStatus
import net.sthlabs.refinemarks.core.MarksJson

/**
 * Adds refine_* tools to IntelliJ's own MCP server (Settings > Tools > MCP Server).
 * Registered in refine-marks-mcp.xml, only when that plugin is on.
 */
@Suppress("FunctionName")
class RefineMarksToolset : McpToolset {
  @McpTool(name = "refine_list_marks")
  @McpDescription(
    description = "Lists the review marks the user placed in IntelliJ on code that needs refinement by you. " +
      "Each mark has: id, file (relative to the project root), startLine and endLine (1 based, current), " +
      "code (the lines when marked), currentCode (the lines now), note (what the user wants changed), status, reply. " +
      "Work each OPEN or SENT mark, then call refine_resolve_mark or refine_reject_mark.",
  )
  suspend fun refine_list_marks(
    @McpDescription(description = "OPEN (default: marks still to do, OPEN and SENT), DONE, REJECTED, STALE or ALL")
    status: String = "OPEN",
  ): String {
    val store = MarkStore.get(currentCoroutineContext().project)
    val wanted = status.trim().uppercase()
    val marks = store.all().filter {
      when (wanted) {
        "ALL" -> true
        "OPEN", "" -> it.status.isActive
        else -> it.status.name == wanted
      }
    }
    // The AI may have edited these files on disk since IntelliJ last looked.
    VfsUtil.markDirtyAndRefresh(false, false, false, *marks.mapNotNull(store::findFile).distinct().toTypedArray())
    val current = readAction { marks.associate { it.id to store.currentCode(it) } }
    val result = JsonObject()
    result.addProperty("project", store.projectPath)
    result.addProperty("marksFile", store.marksPath.toString())
    result.add("marks", MarksJson.writeMarks(marks) { mark, o -> o.addProperty("currentCode", current[mark.id]) })
    return MarksJson.toJson(result)
  }

  @McpTool(name = "refine_resolve_mark")
  @McpDescription(description = "Marks a review mark DONE after you changed the code. The reply shows next to the code in IntelliJ.")
  suspend fun refine_resolve_mark(
    @McpDescription(description = "Mark id, for example m1") id: String,
    @McpDescription(description = "One line: what you changed") reply: String,
  ): String = setStatus(id, MarkStatus.DONE, reply)

  @McpTool(name = "refine_reject_mark")
  @McpDescription(
    description = "Use when you disagree with a mark's note (REJECTED) or cannot find its code any more (STALE). Change no code for it.",
  )
  suspend fun refine_reject_mark(
    @McpDescription(description = "Mark id, for example m1") id: String,
    @McpDescription(description = "Why, in one or two lines") reason: String,
    @McpDescription(description = "REJECTED (default) or STALE") status: String = "REJECTED",
  ): String = setStatus(id, if (status.equals("STALE", ignoreCase = true)) MarkStatus.STALE else MarkStatus.REJECTED, reason)

  private suspend fun setStatus(id: String, status: MarkStatus, reply: String): String {
    val store = MarkStore.get(currentCoroutineContext().project)
    store.get(id) ?: throw McpExpectedError("No mark with id $id. Call refine_list_marks to see the ids.")
    store.setStatus(listOf(id), status, reply)
    return "$id is ${status.name}"
  }
}
