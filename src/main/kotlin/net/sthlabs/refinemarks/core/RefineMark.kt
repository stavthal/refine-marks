package net.sthlabs.refinemarks.core

enum class MarkStatus {
  /** Waiting for the AI. */
  OPEN,
  /** Handed to the CLI, the AI has not answered yet. */
  SENT,
  /** The AI changed the code. */
  DONE,
  /** The AI disagrees with the note and says why in the reply. */
  REJECTED,
  /** The marked code moved away or was deleted. */
  STALE;

  val isActive: Boolean get() = this == OPEN || this == SENT

  companion object {
    fun parse(value: String?): MarkStatus = entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: OPEN
  }
}

/** One review mark. Lines are 1 based and inclusive, the way people and the AI read them. */
data class RefineMark(
  val id: String,
  val file: String,
  val startLine: Int,
  val endLine: Int,
  val code: String,
  val note: String,
  val status: MarkStatus = MarkStatus.OPEN,
  val reply: String? = null,
  val createdAt: String,
  val updatedAt: String = createdAt,
) {
  val lineLabel: String get() = if (startLine == endLine) "L$startLine" else "L$startLine-$endLine"
}

data class MarksFile(
  val version: Int = 1,
  val project: String,
  val branch: String?,
  val marks: List<RefineMark>,
)

/** Next free id: m1, m2, ... Never reuses the number of a mark that still exists. */
fun nextMarkId(existing: Collection<RefineMark>): String {
  val max = existing.mapNotNull { it.id.removePrefix("m").toIntOrNull() }.maxOrNull() ?: 0
  return "m${max + 1}"
}

/**
 * Lines (0 based) covered by a selection. A selection that ends at column 0 of a line
 * does not cover that line, so selecting whole lines with the mouse marks the right ones.
 */
fun selectedLines(startLine: Int, endLine: Int, endColumn: Int, hasSelection: Boolean): IntRange {
  if (!hasSelection) return startLine..startLine
  val last = if (endLine > startLine && endColumn == 0) endLine - 1 else endLine
  return startLine..last
}

/**
 * Takes status and reply changes that someone else (the AI) wrote into the marks file since we
 * last read or wrote it. Our own fields (lines, note) stay as they are.
 */
fun mergeExternal(current: List<RefineMark>, lastSeen: Map<String, RefineMark>, onDisk: List<RefineMark>): List<RefineMark> {
  val disk = onDisk.associateBy { it.id }
  return current.map { mark ->
    val external = disk[mark.id] ?: return@map mark
    val seen = lastSeen[mark.id]
    val changedOutside = seen == null || external.status != seen.status || external.reply != seen.reply
    if (changedOutside && (external.status != mark.status || external.reply != mark.reply)) {
      mark.copy(status = external.status, reply = external.reply, updatedAt = external.updatedAt)
    } else {
      mark
    }
  }
}
