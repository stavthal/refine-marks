package net.sthlabs.refinemarks.core

import java.nio.file.Path

/**
 * Marks live outside every repo, one folder per project:
 * /Users/me/IdeaProjects/shop-api -> ~/.refine-marks/-Users-me-IdeaProjects-shop-api/marks.json
 * The /refine skill computes the same folder name with: sed 's#[^A-Za-z0-9._]#-#g'
 */
object MarksPaths {
  fun slug(projectPath: String): String = projectPath.trimEnd('/').replace(Regex("[^A-Za-z0-9._]"), "-")

  fun root(home: String = System.getProperty("user.home")): Path = Path.of(home, ".refine-marks")

  fun folder(projectPath: String, home: String = System.getProperty("user.home")): Path =
    root(home).resolve(slug(projectPath))

  fun marksFile(projectPath: String, home: String = System.getProperty("user.home")): Path =
    folder(projectPath, home).resolve("marks.json")

  fun promptFile(projectPath: String, home: String = System.getProperty("user.home")): Path =
    folder(projectPath, home).resolve("prompt.md")
}
