package com.example.data.files

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

data class StagedFileItem(
  val id: String = UUID.randomUUID().toString(),
  val uri: Uri,
  val displayName: String,
  val relativePath: String,
  val sizeBytes: Long,
  val mimeType: String?,
  val fromFolder: Boolean,
  val isIncluded: Boolean = true,
  val inlineContent: String? = null,
)

object SafFileScanner {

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
    val rootFolderName = rawRootName

    if (skipHiddenFiles && PathSanitizer.isHiddenOrSystemNoise(rootFolderName)) {
      return@withContext emptyList()
    }

    val collected = mutableListOf<StagedFileItem>()
    val stack = ArrayDeque<Pair<String, String>>()
    stack.addLast(rootDocumentId to rootFolderName)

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

          val childRelPath = runCatching {
            PathSanitizer.sanitizeRepoRelativePath("$currentRelativePrefix/$childName")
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
            )
          }
        }
      }
    }

    collected.sortedBy { it.relativePath.lowercase() }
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
