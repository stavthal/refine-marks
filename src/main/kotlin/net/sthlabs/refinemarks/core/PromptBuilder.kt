package net.sthlabs.refinemarks.core

/** Builds the text that hands marks to a CLI agent. Works without the /refine skill. */
object PromptBuilder {
  fun build(marks: List<RefineMark>, marksFile: String): String = buildString {
    appendLine("Refine the code at these review marks. Each mark has a note from my review.")
    appendLine("For each mark: re-read the file, find the marked code (lines may have moved), and change only what the note asks.")
    appendLine("After each mark, update it in $marksFile: set \"status\" to \"DONE\" and write a one line \"reply\" saying what you changed.")
    appendLine("If you disagree with a note, change nothing, set \"status\" to \"REJECTED\" and give the reason in \"reply\".")
    appendLine("Only touch the \"status\", \"reply\" and \"updatedAt\" fields of that file.")
    marks.forEach { mark ->
      appendLine()
      appendLine("### ${mark.id}: ${mark.file}:${mark.startLine}${if (mark.endLine != mark.startLine) "-${mark.endLine}" else ""}")
      appendLine("Note: ${mark.note}")
      appendLine("```${languageOf(mark.file)}")
      appendLine(mark.code.trimEnd('\n'))
      appendLine("```")
    }
  }

  fun languageOf(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
    "java" -> "java"
    "kt", "kts" -> "kotlin"
    "ts", "tsx" -> "typescript"
    "js", "jsx", "mjs" -> "javascript"
    "py" -> "python"
    "sql" -> "sql"
    "xml" -> "xml"
    "yml", "yaml" -> "yaml"
    "json" -> "json"
    "sh", "zsh", "bash" -> "bash"
    "md" -> "markdown"
    "swift" -> "swift"
    "go" -> "go"
    "rs" -> "rust"
    else -> ""
  }
}
