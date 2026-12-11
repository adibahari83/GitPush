package com.example.data.files

import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow

data class ParsedRepoIdentifier(
  val owner: String,
  val name: String,
)

object PathSanitizer {
  private val GITHUB_OWNER_REGEX = Regex("^[A-Za-z0-9](?:[A-Za-z0-9-]{0,38})$")
  private val GITHUB_REPO_REGEX = Regex("^[A-Za-z0-9._-]{1,100}$")
  private val GITHUB_URL_REGEX = Regex(
    "^(?:https?://)?(?:www\\.)?github\\.com/([^/\\s]+)/([^/\\s#?]+?)(?:\\.git)?/?$"
  )
  private val GITHUB_SSH_REGEX = Regex("^git@github\\.com:([^/\\s]+)/([^/\\s]+?)(?:\\.git)?$")

  fun parseRepoIdentifier(rawInput: String): ParsedRepoIdentifier? {
    val trimmed = rawInput.trim()
    if (trimmed.isEmpty()) return null

    val urlMatch = GITHUB_URL_REGEX.matchEntire(trimmed)
    val sshMatch = GITHUB_SSH_REGEX.matchEntire(trimmed)

    val (ownerRaw, nameRaw) = when {
      urlMatch != null -> urlMatch.groupValues[1] to urlMatch.groupValues[2]
      sshMatch != null -> sshMatch.groupValues[1] to sshMatch.groupValues[2]
      trimmed.contains("/") -> {
        val parts = trimmed.split("/").filter { it.isNotBlank() }
        if (parts.size != 2) return null
        parts[0] to parts[1].removeSuffix(".git")
      }
      else -> return null
    }

    val owner = ownerRaw.trim()
    val name = nameRaw.trim()
    if (!isValidOwnerAndRepo(owner, name)) return null
    return ParsedRepoIdentifier(owner = owner, name = name)
  }

  fun isValidOwnerAndRepo(owner: String, name: String): Boolean {
    if (!GITHUB_OWNER_REGEX.matches(owner)) return false
    if (!GITHUB_REPO_REGEX.matches(name)) return false
    if (name == "." || name == "..") return false
    return true
  }

  fun sanitizeRepoRelativePath(rawPath: String): String {
    val normalized = rawPath.replace('\\', '/').trim()
    if (normalized.contains('\u0000')) {
      throw IllegalArgumentException("Path mengandung karakter tidak valid.")
    }
    val segments = normalized
      .split('/')
      .map { it.trim() }
      .filter { it.isNotEmpty() && it != "." }

    if (segments.any { it == ".." }) {
      throw IllegalArgumentException("Path tidak boleh mengandung segmen traversal '..'.")
    }
    return segments.joinToString("/")
  }

  fun buildTargetRepoPath(targetFolderPrefix: String, fileRelativePath: String): String {
    val cleanPrefix = sanitizeRepoRelativePath(targetFolderPrefix)
    val cleanFile = sanitizeRepoRelativePath(fileRelativePath)
    if (cleanFile.isEmpty()) {
      throw IllegalArgumentException("Nama file tidak boleh kosong.")
    }
    return if (cleanPrefix.isEmpty()) cleanFile else "$cleanPrefix/$cleanFile"
  }

  fun resolveFolderRelativePath(
    relativePath: String,
    sourceFolderName: String?,
    includeSourceFolderName: Boolean,
  ): String {
    if (!includeSourceFolderName || sourceFolderName.isNullOrBlank()) {
      return sanitizeRepoRelativePath(relativePath)
    }
    return sanitizeRepoRelativePath("$sourceFolderName/$relativePath")
  }

  fun detectSingleTopFolder(paths: List<String>): String? {
    if (paths.isEmpty()) return null
    var commonTop: String? = null
    for (raw in paths) {
      val clean = runCatching { sanitizeRepoRelativePath(raw) }.getOrNull() ?: return null
      val slashIdx = clean.indexOf('/')
      if (slashIdx <= 0) return null
      val top = clean.substring(0, slashIdx)
      if (commonTop == null) {
        commonTop = top
      } else if (commonTop != top) {
        return null
      }
    }
    return commonTop
  }

  fun hasHiddenOrNoiseSegment(relativePath: String): Boolean {
    return relativePath
      .split('/')
      .filter { it.isNotEmpty() }
      .any { isHiddenOrSystemNoise(it) }
  }

  fun isHiddenOrSystemNoise(name: String): Boolean {
    val lower = name.lowercase(Locale.ROOT)
    return name.startsWith(".") ||
      lower == "thumbs.db" ||
      lower == "desktop.ini" ||
      lower == "__macosx"
  }

  fun formatByteSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val exp = (ln(bytes.toDouble()) / ln(1024.0)).toInt().coerceAtMost(4)
    val unit = "KMGT"[exp - 1]
    val value = bytes / 1024.0.pow(exp.toDouble())
    return String.format(Locale.US, "%.1f %sB", value, unit)
  }
}
