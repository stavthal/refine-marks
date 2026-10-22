package net.sthlabs.refinemarks.core

/** Plain checks for the logic that needs no IDE. Run with: ./build.sh test */

private var failures = 0

private fun check(name: String, ok: Boolean, detail: () -> String = { "" }) {
  if (ok) println("ok    $name") else {
    failures++
    println("FAIL  $name ${detail()}")
  }
}

private fun mark(id: String, status: MarkStatus = MarkStatus.OPEN, reply: String? = null, start: Int = 120, end: Int = 131) = RefineMark(
  id = id,
  file = "src/main/java/com/example/payments/PaymentService.java",
  startLine = start,
  endLine = end,
  code = "if (suspect) {\n  markSuspect(payment);\n}",
  note = "split the suspect branch into its own method",
  status = status,
  reply = reply,
  createdAt = "2026-10-22T14:40:00Z",
)

fun main() {
  // JSON round trip keeps every field, nulls included.
  val file = MarksFile(project = "/Users/me/IdeaProjects/shop-api", branch = "feature/payment-status",
    marks = listOf(mark("m1"), mark("m2", MarkStatus.DONE, "moved to markSuspect()", 200, 200)))
  val text = MarksJson.write(file)
  check("json round trip", MarksJson.read(text) == file) { text }
  check("json has 1 based lines", text.contains("\"startLine\": 120"))
  check("json reads unknown status as OPEN", MarksJson.read(text.replace("\"DONE\"", "\"WHATEVER\"")).marks[1].status == MarkStatus.OPEN)

  // Ids.
  check("first id is m1", nextMarkId(emptyList()) == "m1")
  check("next id after m1, m7 is m8", nextMarkId(listOf(mark("m1"), mark("m7"))) == "m8")

  // Selection to lines (0 based).
  check("caret only marks its line", selectedLines(9, 9, 4, hasSelection = false) == 9..9)
  check("selection 10..14 mid line", selectedLines(9, 13, 5, hasSelection = true) == 9..13)
  check("selection ending at column 0 drops that line", selectedLines(9, 14, 0, hasSelection = true) == 9..13)
  check("one line selected to its end", selectedLines(9, 9, 0, hasSelection = true) == 9..9)

  // Merge: the AI's status and reply win, our lines and deletions stay.
  val seen = listOf(mark("m1"), mark("m2")).associateBy { it.id }
  val ours = listOf(mark("m1", start = 125, end = 136), mark("m2"))
  val disk = listOf(mark("m1", MarkStatus.DONE, "extracted markSuspect()"), mark("m2"), mark("m3"))
  val merged = mergeExternal(ours, seen, disk)
  check("merge takes AI status", merged[0].status == MarkStatus.DONE && merged[0].reply == "extracted markSuspect()")
  check("merge keeps our moved lines", merged[0].startLine == 125 && merged[0].endLine == 136)
  check("merge ignores marks only on disk", merged.size == 2)
  val localDone = mergeExternal(listOf(mark("m1", MarkStatus.DONE)), seen, listOf(mark("m1")))
  check("merge keeps our change when disk did not change", localDone[0].status == MarkStatus.DONE)
  check("merge keeps deleted marks deleted", mergeExternal(listOf(mark("m2")), seen, disk).map { it.id } == listOf("m2"))

  // Relocate after a reload.
  val doc = "a\nb\nif (suspect) {\n  markSuspect(payment);\n}\nc\nif (suspect) {\n  markSuspect(payment);\n}\n"
  check("relocate finds the nearest copy", relocate(doc, mark("m1").code, 7, 9) == 6..8) { relocate(doc, mark("m1").code, 7, 9).toString() }
  check("relocate finds the first copy", relocate(doc, mark("m1").code, 0, 2) == 2..4)
  check("relocate keeps old lines when code is gone", relocate("x\ny\nz", "gone()", 1, 2) == 1..2)
  val rewritten = "// header\na\nb\nif (suspect) {\n  LOG.warn(payment);\n}\nc\n"
  check("relocate anchors on the first line when the AI changed the middle", relocate(rewritten, mark("m1").code, 2, 4) == 3..5) {
    relocate(rewritten, mark("m1").code, 2, 4).toString()
  }
  val firstGone = "// header\na\nb\nif (isSuspect(p)) {\n  markSuspect(payment);\n}\nc\n"
  check("relocate falls back to the last meaningful line", relocate(firstGone, mark("m1").code, 2, 4) == 3..5) {
    relocate(firstGone, mark("m1").code, 2, 4).toString()
  }
  check("relocate clamps to the document", relocate("x\ny", "gone()", 5, 9) == 1..1)

  // Cut edges, the way IntelliJ moves a range on a replacement.
  check("cut: replacement over the start", cutEdges(100, 200, 0, 150) == Cut(start = true, end = false))
  check("cut: replacement starting at the start", cutEdges(100, 200, 100, 30) == Cut(start = true, end = false))
  check("cut: replacement over the end", cutEdges(100, 200, 150, 100) == Cut(start = false, end = true))
  check("cut: inside the range is no cut", cutEdges(100, 200, 120, 10) == Cut(start = false, end = false))
  check("cut: covering the range is no cut (range dies)", cutEdges(100, 200, 0, 300) == Cut(start = false, end = false))
  check("cut: pure insert is no cut", cutEdges(100, 200, 100, 0) == Cut(start = false, end = false))
  // Reload after the AI added a header line and rewrote the middle of m1: IntelliJ left 4..6, the code is at 3..6.
  val reloaded = "// header\na\nb\n    if (suspect) {\n      LOG.warn(p);\n      return \"SUSPECT\";\n    }\nc\n"
  val m1Code = "    if (suspect) {\n      System.out.println(p);\n      return \"SUSPECT\";\n    }"
  check("repair puts a cut start back", repairCut(reloaded, m1Code, 4..6, 3, Cut(start = true, end = false)) == 3..6) {
    repairCut(reloaded, m1Code, 4..6, 3, Cut(start = true, end = false)).toString()
  }
  check("repair puts a cut end back", repairCut(reloaded, m1Code, 3..4, 3, Cut(start = false, end = true)) == 3..6) {
    repairCut(reloaded, m1Code, 3..4, 3, Cut(start = false, end = true)).toString()
  }

  // Paths: the skill uses sed 's#[^A-Za-z0-9._]#-#g' and must land on the same folder.
  check("slug", MarksPaths.slug("/Users/me/IdeaProjects/shop-api") == "-Users-me-IdeaProjects-shop-api")
  check("marks file", MarksPaths.marksFile("/p/x", home = "/h").toString() == "/h/.refine-marks/-p-x/marks.json")

  // Prompt.
  val prompt = PromptBuilder.build(listOf(mark("m1"), mark("m2", start = 200, end = 200)), "/h/.refine-marks/-p-x/marks.json")
  check("prompt heads each mark with file:lines", prompt.contains("### m1: src/main/java/") && prompt.contains("PaymentService.java:120-131"))
  check("prompt single line has no range", prompt.contains("PaymentService.java:200\n"))
  check("prompt fences java", prompt.contains("```java\nif (suspect) {"))
  check("prompt names the marks file", prompt.contains("/h/.refine-marks/-p-x/marks.json"))

  println(if (failures == 0) "\nAll checks passed." else "\n$failures check(s) failed.")
  if (failures > 0) kotlin.system.exitProcess(1)
}
