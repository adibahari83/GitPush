package com.example.data.remote

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class GitHubUserDto(
  val login: String,
  val name: String? = null,
  @Json(name = "avatar_url") val avatarUrl: String? = null,
  @Json(name = "html_url") val htmlUrl: String? = null,
  @Json(name = "public_repos") val publicRepos: Int = 0,
  @Json(name = "total_private_repos") val totalPrivateRepos: Int? = null,
)

@JsonClass(generateAdapter = true)
data class GitHubOwnerDto(
  val login: String,
  @Json(name = "avatar_url") val avatarUrl: String? = null,
)

@JsonClass(generateAdapter = true)
data class GitHubRepoDto(
  val id: Long,
  val name: String,
  @Json(name = "full_name") val fullName: String,
  val private: Boolean = false,
  val description: String? = null,
  @Json(name = "default_branch") val defaultBranch: String = "main",
  @Json(name = "html_url") val htmlUrl: String,
  val owner: GitHubOwnerDto,
)

@JsonClass(generateAdapter = true)
data class GitHubBranchDto(
  val name: String,
)

@JsonClass(generateAdapter = true)
data class GitHubRefObjectDto(
  val sha: String,
  val type: String? = null,
)

@JsonClass(generateAdapter = true)
data class GitHubRefDto(
  val ref: String,
  @Json(name = "object") val obj: GitHubRefObjectDto,
)

@JsonClass(generateAdapter = true)
data class GitHubTreeRefDto(
  val sha: String,
)

@JsonClass(generateAdapter = true)
data class GitHubCommitDetailDto(
  val sha: String,
  val tree: GitHubTreeRefDto,
  @Json(name = "html_url") val htmlUrl: String? = null,
)

@JsonClass(generateAdapter = true)
data class CreateBlobRequest(
  val content: String,
  val encoding: String = "base64",
)

@JsonClass(generateAdapter = true)
data class CreateBlobResponse(
  val sha: String,
)

@JsonClass(generateAdapter = true)
data class TreeEntryRequest(
  val path: String,
  val mode: String = "100644",
  val type: String = "blob",
  val sha: String,
)

@JsonClass(generateAdapter = true)
data class CreateTreeRequest(
  @Json(name = "base_tree") val baseTree: String?,
  val tree: List<TreeEntryRequest>,
)

@JsonClass(generateAdapter = true)
data class CreateTreeResponse(
  val sha: String,
)

@JsonClass(generateAdapter = true)
data class CreateCommitRequest(
  val message: String,
  val tree: String,
  val parents: List<String>,
)

@JsonClass(generateAdapter = true)
data class CreateCommitResponse(
  val sha: String,
  @Json(name = "html_url") val htmlUrl: String? = null,
)

@JsonClass(generateAdapter = true)
data class UpdateRefRequest(
  val sha: String,
  val force: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class PutContentRequest(
  val message: String,
  val content: String,
  val branch: String? = null,
)

@JsonClass(generateAdapter = true)
data class PutContentCommitDto(
  val sha: String,
  @Json(name = "html_url") val htmlUrl: String? = null,
)

@JsonClass(generateAdapter = true)
data class PutContentResponse(
  val commit: PutContentCommitDto,
)

@JsonClass(generateAdapter = true)
data class GitHubErrorDto(
  val message: String? = null,
)

@JsonClass(generateAdapter = true)
data class GitHubContentItemDto(
  val name: String,
  val path: String,
  val sha: String,
  val size: Long = 0L,
  val type: String, // "file", "dir", "symlink", "submodule"
  @Json(name = "html_url") val htmlUrl: String? = null,
)

@JsonClass(generateAdapter = true)
data class CreateRepoRequest(
  val name: String,
  val description: String = "",
  val private: Boolean = false,
  @Json(name = "auto_init") val autoInit: Boolean = true,
)
