package net.sthlabs.refinemarks

import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.util.concurrency.AppExecutorUtil
import net.sthlabs.refinemarks.core.MarkStatus
import net.sthlabs.refinemarks.core.MarksFile
import net.sthlabs.refinemarks.core.MarksJson
import net.sthlabs.refinemarks.core.MarksPaths
import net.sthlabs.refinemarks.core.RefineMark
import net.sthlabs.refinemarks.core.mergeExternal
import net.sthlabs.refinemarks.core.nextMarkId
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/**
 * Holds the marks of one project and keeps them in sync with marks.json.
 * The AI may change status and reply in that file; a poll every second picks those changes up.
 */
@Service(Service.Level.PROJECT)
class MarkStore(private val project: Project) : Disposable {
  private val lock = Any()
  private var marks: List<RefineMark> = emptyList()
  private var lastSeen: Map<String, RefineMark> = emptyMap()
  private var lastStamp: String? = null
  private val listeners = CopyOnWriteArrayList<() -> Unit>()

  val projectPath: String = project.basePath ?: ""
  val marksPath: Path = MarksPaths.marksFile(projectPath)

  private val poller = AppExecutorUtil.getAppScheduledExecutorService()
    .scheduleWithFixedDelay({ pollDisk() }, 1, 1, TimeUnit.SECONDS)

  init {
    synchronized(lock) {
      readDisk()?.let {
        marks = it.marks
        lastSeen = it.marks.associateBy(RefineMark::id)
        lastStamp = stamp()
      }
    }
  }

  fun all(): List<RefineMark> = synchronized(lock) { marks }

  fun get(id: String): RefineMark? = all().firstOrNull { it.id == id }

  fun active(): List<RefineMark> = all().filter { it.status.isActive }

  /** Lines are 0 based here, as IntelliJ counts them. */
  fun add(file: VirtualFile, startLine: Int, endLine: Int, code: String, note: String): RefineMark {
    val now = now()
    val mark = synchronized(lock) {
      RefineMark(
        id = nextMarkId(marks),
        file = relativePath(file),
        startLine = startLine + 1,
        endLine = endLine + 1,
        code = code,
        note = note,
        createdAt = now,
      ).also { marks = marks + it }
    }
    changed()
    return mark
  }

  fun update(id: String, change: (RefineMark) -> RefineMark) {
    synchronized(lock) { marks = marks.map { if (it.id == id) change(it).copy(updatedAt = now()) else it } }
    changed()
  }

  fun setStatus(ids: Collection<String>, status: MarkStatus, reply: String? = null) {
    synchronized(lock) {
      marks = marks.map {
        if (it.id in ids) it.copy(status = status, reply = reply ?: it.reply, updatedAt = now()) else it
      }
    }
    changed()
  }

  /** Called when the code above a mark moved it. Lines are 1 based. */
  fun updateLines(id: String, startLine: Int, endLine: Int) {
    synchronized(lock) { marks = marks.map { if (it.id == id) it.copy(startLine = startLine, endLine = endLine) else it } }
    changed()
  }

  fun remove(ids: Collection<String>) {
    synchronized(lock) { marks = marks.filterNot { it.id in ids } }
    changed()
  }

  fun addListener(parent: Disposable, listener: () -> Unit) {
    listeners += listener
    Disposer.register(parent) { listeners -= listener }
  }

  fun relativePath(file: VirtualFile): String {
    val path = file.toNioPath()
    val base = Path.of(projectPath)
    return if (projectPath.isNotEmpty() && path.startsWith(base)) base.relativize(path).toString().replace('\\', '/') else path.toString()
  }

  fun findFile(mark: RefineMark): VirtualFile? =
    LocalFileSystem.getInstance().findFileByNioFile(Path.of(projectPath).resolve(mark.file))

  /** The code at the mark's lines right now. Call inside a read action. */
  fun currentCode(mark: RefineMark): String? {
    val document = findFile(mark)?.let { FileDocumentManager.getInstance().getDocument(it) } ?: return null
    if (document.textLength == 0) return ""
    val last = document.lineCount - 1
    val start = (mark.startLine - 1).coerceIn(0, last)
    val end = (mark.endLine - 1).coerceIn(start, last)
    return document.getText(TextRange(document.getLineStartOffset(start), document.getLineEndOffset(end)))
  }

  fun saveNow() = synchronized(lock) { write() }

  private fun changed() {
    synchronized(lock) { write() }
    fireOnEdt()
  }

  private fun fireOnEdt() {
    ApplicationManager.getApplication().invokeLater({ listeners.forEach { it() } }, project.disposed)
  }

  private fun write() {
    // Take in what the AI wrote since we last looked, so a save never overwrites it.
    readDisk()?.let { marks = mergeExternal(marks, lastSeen, it.marks) }
    try {
      Files.createDirectories(marksPath.parent)
      val tmp = marksPath.resolveSibling("marks.json.tmp")
      Files.writeString(tmp, MarksJson.write(MarksFile(project = projectPath, branch = currentBranch(), marks = marks)))
      Files.move(tmp, marksPath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
      lastSeen = marks.associateBy(RefineMark::id)
      lastStamp = stamp()
    } catch (e: Exception) {
      LOG.warn("Could not write $marksPath", e)
    }
  }

  private fun pollDisk() {
    if (project.isDisposed) return
    val changed = synchronized(lock) {
      val stamp = stamp()
      if (stamp == lastStamp) return@synchronized false
      // A half written file fails to parse; lastStamp stays, so the next poll tries again.
      val disk = readDisk() ?: return@synchronized false
      lastStamp = stamp
      val merged = mergeExternal(marks, lastSeen, disk.marks)
      lastSeen = disk.marks.associateBy(RefineMark::id)
      if (merged == marks) false else {
        marks = merged
        true
      }
    }
    if (changed) fireOnEdt()
  }

  private fun readDisk(): MarksFile? = try {
    if (Files.exists(marksPath)) MarksJson.read(Files.readString(marksPath)) else null
  } catch (e: Exception) {
    null
  }

  private fun stamp(): String = try {
    "${Files.getLastModifiedTime(marksPath).toMillis()}:${Files.size(marksPath)}"
  } catch (e: Exception) {
    "missing"
  }

  private fun currentBranch(): String? = try {
    var git = Path.of(projectPath, ".git")
    if (Files.isRegularFile(git)) git = Path.of(projectPath).resolve(Files.readString(git).trim().removePrefix("gitdir:").trim())
    val head = Files.readString(git.resolve("HEAD")).trim()
    if (head.startsWith("ref: refs/heads/")) head.removePrefix("ref: refs/heads/") else head.take(10)
  } catch (e: Exception) {
    null
  }

  override fun dispose() {
    poller.cancel(false)
  }

  companion object {
    private val LOG = logger<MarkStore>()

    fun get(project: Project): MarkStore = project.service()

    fun now(): String = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString()
  }
}
