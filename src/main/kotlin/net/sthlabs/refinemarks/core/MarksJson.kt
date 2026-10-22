package net.sthlabs.refinemarks.core

import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/** Reads and writes marks.json (schema v1). Uses Gson's tree API so Kotlin defaults stay intact. */
object MarksJson {
  private val gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().serializeNulls().create()

  fun write(file: MarksFile): String {
    val root = JsonObject()
    root.addProperty("version", file.version)
    root.addProperty("project", file.project)
    root.addProperty("branch", file.branch)
    root.add("marks", writeMarks(file.marks))
    return gson.toJson(root) + "\n"
  }

  fun writeMarks(marks: List<RefineMark>, extra: (RefineMark, JsonObject) -> Unit = { _, _ -> }): JsonArray {
    val array = JsonArray()
    marks.forEach { mark ->
      val o = JsonObject()
      o.addProperty("id", mark.id)
      o.addProperty("file", mark.file)
      o.addProperty("startLine", mark.startLine)
      o.addProperty("endLine", mark.endLine)
      o.addProperty("code", mark.code)
      o.addProperty("note", mark.note)
      o.addProperty("status", mark.status.name)
      o.addProperty("reply", mark.reply)
      o.addProperty("createdAt", mark.createdAt)
      o.addProperty("updatedAt", mark.updatedAt)
      extra(mark, o)
      array.add(o)
    }
    return array
  }

  fun toJson(element: JsonElement): String = gson.toJson(element)

  fun read(text: String): MarksFile {
    val root = JsonParser.parseString(text).asJsonObject
    val marks = root.getAsJsonArray("marks")?.map { readMark(it.asJsonObject) } ?: emptyList()
    return MarksFile(
      version = root.int("version") ?: 1,
      project = root.string("project") ?: "",
      branch = root.string("branch"),
      marks = marks,
    )
  }

  private fun readMark(o: JsonObject): RefineMark {
    val createdAt = o.string("createdAt") ?: ""
    return RefineMark(
      id = o.string("id") ?: "",
      file = o.string("file") ?: "",
      startLine = o.int("startLine") ?: 1,
      endLine = o.int("endLine") ?: o.int("startLine") ?: 1,
      code = o.string("code") ?: "",
      note = o.string("note") ?: "",
      status = MarkStatus.parse(o.string("status")),
      reply = o.string("reply"),
      createdAt = createdAt,
      updatedAt = o.string("updatedAt") ?: createdAt,
    )
  }

  private fun JsonObject.string(key: String): String? = get(key)?.takeUnless { it.isJsonNull }?.asString
  private fun JsonObject.int(key: String): Int? = get(key)?.takeUnless { it.isJsonNull }?.asInt
}
