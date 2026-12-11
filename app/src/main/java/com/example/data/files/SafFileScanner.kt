package com.example.data.files

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipInputStream

data class StagedFileItem(
  val id: String = UUID.randomUUID().toString(),
  val uri: Uri,
  val displayName: String,
  val relativePath: String,
  val sizeBytes: Long,
  val mimeType: String?,
  val fromFolder: Boolean,
  val sourceFolderName: String? = null,
  val isIncluded: Boolean = true,
  val inlineContent: String? = null,
) {
  fun effectiveRelativePath(includeSourceFolderName: Boolean): String {
    if (!fromFolder) return relativePath
    return PathSanitizer.resolveFolderRelativePath(
      relativePath = relativePath,
      sourceFolderName = sourceFolderName,
      includeSourceFolderName = includeSourceFolderName,
    )
  }
}

data class ExtractedZipEntryRecord(
  val file: File,
  val displayName: String,
  val rawRelativePath: String,
  val sizeBytes: Long,
)

object SafFileScanner {
  private const val ZIP_STAGING_DIR_NAME = "zip_staging"
  private const val MAX_ZIP_ENTRIES = 2500
  private const val MAX_SINGLE_EXTRACTED_FILE_BYTES = 45L * 1024L * 1024L
  private const val MAX_TOTAL_EXTRACTED_BYTES = 250L * 1024L * 1024L

  suspend fun scanMultipleFiles(
    context: Context,
    uris: List<Uri>,
    skipHiddenFiles: Boolean,
  ): List<StagedFileItem> = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    val items = mutableListOf<StagedFileItem>()

    for (uri in uris) {
      runCatching {
        resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
      }
      val (name, size) = queryDisplayNameAndSize(context, uri)
      if (skipHiddenFiles && PathSanitizer.isHiddenOrSystemNoise(name)) continue
      val safePath = runCatching { PathSanitizer.sanitizeRepoRelativePath(name) }.getOrNull() ?: continue
      if (safePath.isBlank()) continue

      items += StagedFileItem(
        uri = uri,
        displayName = name,
        relativePath = safePath,
        sizeBytes = size,
        mimeType = resolver.getType(uri),
        fromFolder = false,
      )
    }
    items
  }

  suspend fun scanDocumentTree(
    context: Context,
    treeUri: Uri,
    skipHiddenFiles: Boolean,
  ): List<StagedFileItem> = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    runCatching {
      resolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    val rootDocumentId = DocumentsContract.getTreeDocumentId(treeUri)
    val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocumentId)
    val rawRootName = queryDisplayNameAndSize(context, rootDocUri).first
      .substringAfterLast(':')
      .substringAfterLast('/')
      .ifBlank { "folder" }
    val safeSourceFolderName = runCatching {
      PathSanitizer.sanitizeRepoRelativePath(rawRootName)
    }.getOrNull()?.takeIf { it.isNotBlank() }

    val collected = mutableListOf<StagedFileItem>()
    // Start with empty prefix ("") so files & subfolders inside the selected folder
    // map directly to repository root / destination folder (matching computer upload).
    val stack = ArrayDeque<Pair<String, String>>()
    stack.addLast(rootDocumentId to "")

    val projection = arrayOf(
      DocumentsContract.Document.COLUMN_DOCUMENT_ID,
      DocumentsContract.Document.COLUMN_DISPLAY_NAME,
      DocumentsContract.Document.COLUMN_MIME_TYPE,
      DocumentsContract.Document.COLUMN_SIZE,
    )

    while (stack.isNotEmpty()) {
      val (currentDocId, currentRelativePrefix) = stack.removeLast()
      val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, currentDocId)

      resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
        val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
        val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
        val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)

        while (cursor.moveToNext()) {
          val childId = if (idCol >= 0) cursor.getString(idCol) else continue
          val childName = if (nameCol >= 0) cursor.getString(nameCol) ?: "file" else "file"
          val childMime = if (mimeCol >= 0) cursor.getString(mimeCol) else null
          val childSize = if (sizeCol >= 0 && !cursor.isNull(sizeCol)) cursor.getLong(sizeCol) else 0L

          if (skipHiddenFiles && PathSanitizer.isHiddenOrSystemNoise(childName)) {
            continue
          }

          val rawJoined = if (currentRelativePrefix.isEmpty()) childName else "$currentRelativePrefix/$childName"
          val childRelPath = runCatching {
            PathSanitizer.sanitizeRepoRelativePath(rawJoined)
          }.getOrNull() ?: continue

          if (childMime == DocumentsContract.Document.MIME_TYPE_DIR) {
            stack.addLast(childId to childRelPath)
          } else {
            val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
            val resolvedSize = if (childSize > 0L) childSize else queryDisplayNameAndSize(context, fileUri).second
            collected += StagedFileItem(
              uri = fileUri,
              displayName = childName,
              relativePath = childRelPath,
              sizeBytes = resolvedSize,
              mimeType = childMime,
              fromFolder = true,
              sourceFolderName = safeSourceFolderName,
            )
          }
        }
      }
    }

    collected.sortedBy { it.relativePath.lowercase() }
  }

  suspend fun extractZipArchive(
    context: Context,
    zipUri: Uri,
    skipHiddenFiles: Boolean,
  ): List<StagedFileItem> = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    val (zipFileName, _) = queryDisplayNameAndSize(context, zipUri)
    val stagingRoot = File(context.cacheDir, "$ZIP_STAGING_DIR_NAME/${UUID.randomUUID()}")
    if (!stagingRoot.exists() && !stagingRoot.mkdirs()) {
      throw IllegalStateException("Gagal membuat folder sementara untuk mengekstrak ZIP.")
    }

    try {
      val input = resolver.openInputStream(zipUri)
        ?: throw IllegalStateException("Tidak dapat membuka file ZIP '$zipFileName'.")

      val records = input.use { stream ->
        extractZipFromStream(
          inputStream = stream,
          destinationDir = stagingRoot,
          skipHiddenFiles = skipHiddenFiles,
        )
      }

      if (records.isEmpty()) {
        stagingRoot.deleteRecursively()
        throw IllegalArgumentException(
          "Arsip '$zipFileName' kosong, bukan file ZIP yang valid, atau semua isinya tersembunyi."
        )
      }

      val commonTopFolder = PathSanitizer.detectSingleTopFolder(records.map { it.rawRelativePath })

      records.map { rec ->
        val normalizedRelPath = if (commonTopFolder != null) {
          rec.rawRelativePath.removePrefix("$commonTopFolder/")
        } else {
          rec.rawRelativePath
        }
        StagedFileItem(
          uri = Uri.fromFile(rec.file),
          displayName = rec.displayName,
          relativePath = normalizedRelPath,
          sizeBytes = rec.sizeBytes,
          mimeType = null,
          fromFolder = commonTopFolder != null || normalizedRelPath.contains('/'),
          sourceFolderName = commonTopFolder,
        )
      }.sortedBy { it.relativePath.lowercase() }
    } catch (t: Throwable) {
      stagingRoot.deleteRecursively()
      throw t
    }
  }

  fun extractZipFromStream(
    inputStream: InputStream,
    destinationDir: File,
    skipHiddenFiles: Boolean,
  ): List<ExtractedZipEntryRecord> {
    if (!destinationDir.exists()) {
      destinationDir.mkdirs()
    }
    val canonicalDestRoot = destinationDir.canonicalPath
    val records = mutableListOf<ExtractedZipEntryRecord>()
    val seenPaths = HashSet<String>()
    var totalBytes = 0L
    val buffer = ByteArray(16 * 1024)

    ZipInputStream(BufferedInputStream(inputStream)).use { zis ->
      while (true) {
        val entry = zis.nextEntry ?: break
        if (entry.isDirectory) {
          zis.closeEntry()
          continue
        }

        val cleanPath = runCatching {
          PathSanitizer.sanitizeRepoRelativePath(entry.name)
        }.getOrElse {
          zis.closeEntry()
          throw IllegalArgumentException("Arsip ZIP mengandung jalur file tidak aman: '${entry.name}'.")
        }

        if (cleanPath.isBlank()) {
          zis.closeEntry()
          continue
        }

        if (skipHiddenFiles && PathSanitizer.hasHiddenOrNoiseSegment(cleanPath)) {
          zis.closeEntry()
          continue
        }

        if (!seenPaths.add(cleanPath)) {
          zis.closeEntry()
          continue
        }

        if (records.size >= MAX_ZIP_ENTRIES) {
          zis.closeEntry()
          throw IllegalArgumentException(
            "Arsip ZIP melebihi batas maksimum $MAX_ZIP_ENTRIES file per unggahan."
          )
        }

        val outFile = File(destinationDir, cleanPath)
        val canonicalOut = outFile.canonicalPath
        if (!canonicalOut.startsWith(canonicalDestRoot + File.separator)) {
          zis.closeEntry()
          throw IllegalArgumentException("Jalur file ZIP di luar direktori tujuan ditolak.")
        }
        outFile.parentFile?.mkdirs()

        var entryBytes = 0L
        FileOutputStream(outFile).use { fos ->
          while (true) {
            val read = zis.read(buffer)
            if (read == -1) break
            entryBytes += read
            totalBytes += read
            if (entryBytes > MAX_SINGLE_EXTRACTED_FILE_BYTES) {
              throw IllegalArgumentException(
                "File '$cleanPath' di dalam ZIP melebihi batas 45 MB per file."
              )
            }
            if (totalBytes > MAX_TOTAL_EXTRACTED_BYTES) {
              throw IllegalArgumentException(
                "Total ukuran file hasil ekstrak ZIP melebihi batas 250 MB."
              )
            }
            fos.write(buffer, 0, read)
          }
        }
        zis.closeEntry()

        records += ExtractedZipEntryRecord(
          file = outFile,
          displayName = cleanPath.substringAfterLast('/'),
          rawRelativePath = cleanPath,
          sizeBytes = entryBytes,
        )
      }
    }

    return records
  }

  fun cleanupStagedCacheFiles(context: Context, items: List<StagedFileItem>) {
    items.forEach { cleanupCacheUriIfOwned(context, it.uri.toString()) }
  }

  fun cleanupCacheUriIfOwned(context: Context, uriString: String) {
    if (!uriString.startsWith("file://")) return
    runCatching {
      val path = Uri.parse(uriString).path ?: return
      val file = File(path)
      val stagingRoot = File(context.cacheDir, ZIP_STAGING_DIR_NAME).canonicalPath
      if (file.canonicalPath.startsWith(stagingRoot + File.separator)) {
        val parent = file.parentFile
        file.delete()
        if (parent != null && parent.canonicalPath != stagingRoot && parent.listFiles()?.isEmpty() == true) {
          parent.delete()
        }
      }
    }
  }

  private fun queryDisplayNameAndSize(context: Context, uri: Uri): Pair<String, Long> {
    var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "file"
    var size = 0L
    context.contentResolver.query(
      uri,
      arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
      null,
      null,
      null,
    )?.use { cursor ->
      if (cursor.moveToFirst()) {
        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
        if (nameIdx >= 0) {
          cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { displayName = it }
        }
        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
          size = cursor.getLong(sizeIdx)
        }
      }
    }
    return displayName to size
  }
}
