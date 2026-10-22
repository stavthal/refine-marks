package net.sthlabs.refinemarks.core

import kotlin.math.abs

/**
 * Finds the marked code again after its range was lost (for example when IntelliJ reloads a file
 * the AI changed on disk). Lines are 0 based. In order:
 * 1. the whole marked code, the copy nearest the old start;
 * 2. its first, then its last meaningful line, keeping the mark's height (the AI often edits the middle);
 * 3. the old lines, cut to the document size.
 */
fun relocate(text: String, code: String, oldStart: Int, oldEnd: Int): IntRange {
  val lines = text.split('\n')
  val last = lines.size - 1
  val height = (oldEnd - oldStart).coerceAtLeast(0)
  val needle = code.trimEnd('\n')
  if (needle.isNotBlank()) {
    nearest(wholeMatches(text, needle), oldStart)?.let { return it..(it + needle.count { c -> c == '\n' }) }

    val codeLines = needle.split('\n')
    val anchors = listOf(codeLines.indexOfFirst(::meaningful), codeLines.indexOfLast(::meaningful)).filter { it >= 0 }.distinct()
    for (index in anchors) {
      val wanted = codeLines[index].trim()
      val found = nearest(lines.indices.filter { lines[it].trim() == wanted }, oldStart + index, maxDistance = 200)
      if (found != null) {
        val start = (found - index).coerceIn(0, last)
        return start..(start + height).coerceAtMost(last)
      }
    }
  }
  val start = oldStart.coerceIn(0, last)
  return start..oldEnd.coerceIn(start, last)
}

/** Which edges of a marked range a replacement cuts. */
data class Cut(val start: Boolean, val end: Boolean) {
  operator fun plus(other: Cut) = Cut(start || other.start, end || other.end)
}

/**
 * IntelliJ moves a range's start to the end of a replacement that overlaps it, and its end to the
 * start of one that overlaps it. IntelliJ reloads a file the AI changed on disk as one replacement
 * from the first to the last changed character, so an edit above a mark plus one inside it cuts the
 * mark's top. Offsets: the range [start, end) and the replaced [offset, offset + oldLength).
 */
fun cutEdges(start: Int, end: Int, offset: Int, oldLength: Int): Cut {
  if (oldLength == 0) return Cut(start = false, end = false)
  val changeEnd = offset + oldLength
  return Cut(
    start = offset <= start && start < changeEnd && changeEnd < end,
    end = start < offset && offset < end && end <= changeEnd,
  )
}

/** Puts the cut edge back where the code is. [now] is what IntelliJ left, [height] the mark's height before. */
fun repairCut(text: String, code: String, now: IntRange, height: Int, cut: Cut): IntRange {
  val found = relocate(text, code, now.first, now.first + height)
  val start = if (cut.start && found.first <= now.last) found.first else now.first
  val end = if (cut.end) maxOf(found.last, start) else maxOf(now.last, start)
  return start..end
}

/** A line worth anchoring on: not blank, not a lone brace. */
private fun meaningful(line: String): Boolean = line.trim().length >= 4

private fun wholeMatches(text: String, needle: String): List<Int> {
  val starts = mutableListOf<Int>()
  var from = text.indexOf(needle)
  while (from >= 0) {
    starts += text.substring(0, from).count { it == '\n' }
    from = text.indexOf(needle, from + 1)
  }
  return starts
}

private fun nearest(candidates: List<Int>, target: Int, maxDistance: Int = Int.MAX_VALUE): Int? =
  candidates.filter { abs(it - target) <= maxDistance }.minByOrNull { abs(it - target) }
