package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
  tableName = "registered_repos",
  indices = [Index(value = ["owner", "name"], unique = true)]
)
data class RegisteredRepoEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val owner: String,
  val name: String,
  val defaultBranch: String = "main",
  val defaultTargetPath: String = "",
  val isPrivate: Boolean = false,
  val description: String = "",
  val lastUploadedAt: Long? = null,
  val createdAt: Long = System.currentTimeMillis(),
) {
  val fullName: String
    get() = "$owner/$name"

  val htmlUrl: String
    get() = "https://github.com/$owner/$name"
}

@Entity(tableName = "upload_history")
data class UploadHistoryEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val repoId: Long,
  val repoFullName: String,
  val branch: String,
  val targetFolder: String,
  val commitMessage: String,
  val commitSha: String? = null,
  val commitUrl: String? = null,
  val fileCount: Int,
  val totalBytes: Long,
  val status: String, // "SUCCESS" or "FAILED"
  val errorMessage: String? = null,
  val timestamp: Long = System.currentTimeMillis(),
)
