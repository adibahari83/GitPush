package com.example.data.repository

import android.content.Context
import android.util.Base64
import com.example.data.files.PathSanitizer
import com.example.data.files.StagedFileItem
import com.example.data.local.GitPushDao
import com.example.data.local.RegisteredRepoEntity
import com.example.data.local.UploadHistoryEntity
import com.example.data.remote.CreateBlobRequest
import com.example.data.remote.CreateCommitRequest
import com.example.data.remote.CreateRepoRequest
import com.example.data.remote.CreateTreeRequest
import com.example.data.remote.GitHubApiService
import com.example.data.remote.GitHubContentItemDto
import com.example.data.remote.GitHubErrorDto
import com.example.data.remote.GitHubNetworkModule
import com.example.data.remote.GitHubRepoDto
import com.example.data.remote.PutContentRequest
import com.example.data.remote.TreeEntryRequest
import com.example.data.remote.UpdateRefRequest
import com.example.data.security.GitHubUserProfile
import com.example.data.security.SecureTokenStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import retrofit2.Response
import java.io.ByteArrayOutputStream
import java.net.URLEncoder

sealed interface UploadPhaseUpdate {
  data class Preparing(val message: String) : UploadPhaseUpdate
  data class UploadingFile(
    val completed: Int,
    val total: Int,
    val currentFilePath: String,
  ) : UploadPhaseUpdate
  data class Finalizing(val message: String) : UploadPhaseUpdate
}

data class UploadResultSummary(
  val commitSha: String,
  val commitUrl: String,
  val fileCount: Int,
  val totalBytes: Long,
  val branch: String,
  val repoFullName: String,
)

class GitPushRepository(
  private val context: Context,
  private val dao: GitPushDao,
  private val tokenStorage: SecureTokenStorage,
  private val api: GitHubApiService = GitHubNetworkModule.apiService,
) {
  companion object {
    const val MAX_SINGLE_FILE_BYTES = 45L * 1024L * 1024L // 45 MB safe mobile limit
  }

  val registeredReposFlow: Flow<List<RegisteredRepoEntity>> = dao.observeRegisteredRepos()
  val uploadHistoryFlow: Flow<List<UploadHistoryEntity>> = dao.observeUploadHistory()
  val userProfileFlow: Flow<GitHubUserProfile?> = tokenStorage.userProfileFlow
  val hasTokenFlow: Flow<Boolean> = tokenStorage.hasTokenFlow
  val selectedRepoIdFlow: Flow<Long?> = tokenStorage.selectedRepoIdFlow
  val skipHiddenFilesFlow: Flow<Boolean> = tokenStorage.skipHiddenFilesFlow

  suspend fun selectRepo(repoId: Long?) {
    tokenStorage.setSelectedRepoId(repoId)
  }

  suspend fun setSkipHiddenFiles(skip: Boolean) {
    tokenStorage.setSkipHiddenFiles(skip)
  }

  suspend fun verifyAndSaveToken(rawToken: String): Result<GitHubUserProfile> = withContext(Dispatchers.IO) {
    val token = rawToken.trim()
    if (token.length < 10) {
      return@withContext Result.failure(IllegalArgumentException("Token GitHub tidak valid atau terlalu pendek."))
    }

    runCatching {
      val response = api.getAuthenticatedUser("Bearer $token")
      if (!response.isSuccessful || response.body() == null) {
        throw IllegalStateException(extractApiError(response, "Gagal memverifikasi token GitHub.", hasAuth = true))
      }

      val scopesHeader = response.headers()["X-OAuth-Scopes"]
      if (token.startsWith("ghp_") && scopesHeader != null) {
        val scopes = scopesHeader.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        if ("repo" !in scopes && "public_repo" !in scopes) {
          throw IllegalStateException(
            "Token Classic Anda tidak memiliki izin 'repo' (izin saat ini: ${scopesHeader.ifBlank { "kosong" }}). Buat token baru lalu centang kotak 'repo'."
          )
        }
      }

      val dto = response.body()!!
      val profile = GitHubUserProfile(
        login = dto.login,
        displayName = dto.name?.takeIf { it.isNotBlank() } ?: dto.login,
        avatarUrl = dto.avatarUrl,
        publicRepos = dto.publicRepos,
        privateRepos = dto.totalPrivateRepos ?: 0,
      )
      tokenStorage.saveTokenAndProfile(token, profile)
      profile
    }
  }

  suspend fun disconnectToken() {
    tokenStorage.clearToken()
  }

  suspend fun fetchAccountRepositories(): Result<List<GitHubRepoDto>> = withContext(Dispatchers.IO) {
    val token = tokenStorage.getDecryptedToken()
      ?: return@withContext Result.failure(IllegalStateException("Hubungkan Token GitHub terlebih dahulu."))

    runCatching {
      val response = api.getUserRepositories("Bearer $token")
      if (!response.isSuccessful || response.body() == null) {
        throw IllegalStateException(extractApiError(response, "Gagal memuat daftar repository dari GitHub."))
      }
      response.body()!!
    }
  }

  suspend fun registerManualRepository(
    rawInput: String,
    branchOverride: String,
    defaultTargetPath: String,
    verifyWithGitHub: Boolean,
  ): Result<RegisteredRepoEntity> = withContext(Dispatchers.IO) {
    val parsed = PathSanitizer.parseRepoIdentifier(rawInput)
      ?: return@withContext Result.failure(
        IllegalArgumentException("Format repository tidak valid. Gunakan owner/repo atau URL GitHub.")
      )

    val cleanTarget = runCatching {
      PathSanitizer.sanitizeRepoRelativePath(defaultTargetPath)
    }.getOrElse { err ->
      return@withContext Result.failure(err)
    }

    runCatching {
      val token = tokenStorage.getDecryptedToken()
      val authHeader = token?.let { "Bearer $it" }

      var resolvedOwner = parsed.owner
      var resolvedName = parsed.name
      var resolvedBranch = branchOverride.trim().ifBlank { "main" }
      var isPrivate = false
      var description = ""

      if (verifyWithGitHub) {
        if (authHeader == null) {
          throw IllegalStateException(
            "Hubungkan Token GitHub terlebih dahulu untuk memverifikasi repository, atau matikan opsi 'Verifikasi lewat GitHub API'."
          )
        }
        val response = api.getRepository(authHeader, parsed.owner, parsed.name)
        if (!response.isSuccessful || response.body() == null) {
          throw IllegalStateException(
            extractApiError(
              response,
              "Repository ${parsed.owner}/${parsed.name} tidak ditemukan atau tidak dapat diakses token Anda.",
              hasAuth = true,
            )
          )
        }
        val remote = response.body()!!
        resolvedOwner = remote.owner.login
        resolvedName = remote.name
        if (branchOverride.isBlank()) {
          resolvedBranch = remote.defaultBranch.ifBlank { "main" }
        }
        isPrivate = remote.private
        description = remote.description.orEmpty()
      }

      val existing = dao.getRepoByOwnerAndName(resolvedOwner, resolvedName)
      val entity = if (existing != null) {
        existing.copy(
          defaultBranch = resolvedBranch,
          defaultTargetPath = cleanTarget,
          isPrivate = isPrivate,
          description = description.ifBlank { existing.description },
        )
      } else {
        RegisteredRepoEntity(
          owner = resolvedOwner,
          name = resolvedName,
          defaultBranch = resolvedBranch,
          defaultTargetPath = cleanTarget,
          isPrivate = isPrivate,
          description = description,
        )
      }

      val savedId = if (existing != null) {
        dao.updateRepo(entity)
        existing.id
      } else {
        dao.insertRepo(entity)
      }
      tokenStorage.setSelectedRepoId(savedId)
      dao.getRepoById(savedId) ?: entity.copy(id = savedId)
    }
  }

  suspend fun createGitHubRepository(
    repoName: String,
    description: String,
    isPrivate: Boolean,
    defaultTargetPath: String,
  ): Result<RegisteredRepoEntity> = withContext(Dispatchers.IO) {
    val cleanName = repoName.trim()
    if (!PathSanitizer.isValidOwnerAndRepo("user", cleanName)) {
      return@withContext Result.failure(
        IllegalArgumentException("Nama repository hanya boleh berisi huruf, angka, titik, strip (-), atau garis bawah (_).")
      )
    }
    val cleanTarget = runCatching {
      PathSanitizer.sanitizeRepoRelativePath(defaultTargetPath)
    }.getOrElse { return@withContext Result.failure(it) }

    val token = tokenStorage.getDecryptedToken()
      ?: return@withContext Result.failure(
        IllegalStateException("Hubungkan Token GitHub terlebih dahulu untuk membuat repository baru.")
      )

    runCatching {
      val response = api.createRepository(
        authHeader = "Bearer $token",
        request = CreateRepoRequest(
          name = cleanName,
          description = description.trim(),
          private = isPrivate,
          autoInit = true,
        ),
      )
      if (!response.isSuccessful || response.body() == null) {
        val hint = if (response.code() == 403 || response.code() == 404) {
          "Pastikan token memiliki izin 'repo' (Classic) atau 'Administration: Read & write' (Fine-grained)."
        } else {
          "Gagal membuat repository baru di GitHub."
        }
        throw IllegalStateException(extractApiError(response, hint))
      }
      val remote = response.body()!!
      val entity = RegisteredRepoEntity(
        owner = remote.owner.login,
        name = remote.name,
        defaultBranch = remote.defaultBranch.ifBlank { "main" },
        defaultTargetPath = cleanTarget,
        isPrivate = remote.private,
        description = remote.description.orEmpty(),
      )
      val savedId = dao.insertRepo(entity)
      tokenStorage.setSelectedRepoId(savedId)
      dao.getRepoById(savedId) ?: entity.copy(id = savedId)
    }
  }

  suspend fun importRemoteRepositories(repos: List<GitHubRepoDto>): Int = withContext(Dispatchers.IO) {
    var count = 0
    var lastInsertedId: Long? = null
    for (remote in repos) {
      val existing = dao.getRepoByOwnerAndName(remote.owner.login, remote.name)
      if (existing != null) {
        dao.updateRepo(
          existing.copy(
            defaultBranch = remote.defaultBranch.ifBlank { existing.defaultBranch },
            isPrivate = remote.private,
            description = remote.description.orEmpty(),
          )
        )
        lastInsertedId = existing.id
      } else {
        lastInsertedId = dao.insertRepo(
          RegisteredRepoEntity(
            owner = remote.owner.login,
            name = remote.name,
            defaultBranch = remote.defaultBranch.ifBlank { "main" },
            defaultTargetPath = "",
            isPrivate = remote.private,
            description = remote.description.orEmpty(),
          )
        )
      }
      count++
    }
    if (lastInsertedId != null) {
      tokenStorage.setSelectedRepoId(lastInsertedId)
    }
    count
  }

  suspend fun updateRegisteredRepo(repo: RegisteredRepoEntity): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
      val cleanTarget = PathSanitizer.sanitizeRepoRelativePath(repo.defaultTargetPath)
      val cleanBranch = repo.defaultBranch.trim().ifBlank { "main" }
      dao.updateRepo(repo.copy(defaultBranch = cleanBranch, defaultTargetPath = cleanTarget))
    }
  }

  suspend fun deleteRegisteredRepo(repoId: Long) = withContext(Dispatchers.IO) {
    dao.deleteRepoById(repoId)
  }

  suspend fun clearUploadHistory() = withContext(Dispatchers.IO) {
    dao.clearHistory()
  }

  suspend fun fetchBranches(owner: String, name: String): Result<List<String>> = withContext(Dispatchers.IO) {
    val token = tokenStorage.getDecryptedToken()
      ?: return@withContext Result.success(emptyList())

    runCatching {
      val response = api.getBranches("Bearer $token", owner, name)
      if (!response.isSuccessful) {
        if (response.code() == 404 || response.code() == 409) {
          return@runCatching emptyList()
        }
        throw IllegalStateException(extractApiError(response, "Gagal memuat branch.", hasAuth = true))
      }
      response.body().orEmpty().map { it.name }
    }
  }

  suspend fun fetchRepoContents(
    owner: String,
    name: String,
    path: String,
    branch: String?,
  ): Result<List<GitHubContentItemDto>> = withContext(Dispatchers.IO) {
    val token = tokenStorage.getDecryptedToken()
      ?: return@withContext Result.failure(
        IllegalStateException("Hubungkan Token GitHub terlebih dahulu untuk melihat isi repository.")
      )

    runCatching {
      val cleanPath = PathSanitizer.sanitizeRepoRelativePath(path)
      val encodedPath = if (cleanPath.isEmpty()) "" else encodePathSegments(cleanPath)
      val response = api.getRepoContents(
        authHeader = "Bearer $token",
        owner = owner,
        repo = name,
        path = encodedPath,
        ref = branch?.takeIf { it.isNotBlank() },
      )
      if (!response.isSuccessful) {
        if (response.code() == 404) {
          return@runCatching emptyList()
        }
        throw IllegalStateException(extractApiError(response, "Gagal membaca isi folder repository.", hasAuth = true))
      }
      response.body().orEmpty().sortedWith(
        compareBy<GitHubContentItemDto> { it.type != "dir" }.thenBy { it.name.lowercase() }
      )
    }
  }

  suspend fun uploadStagedFiles(
    repo: RegisteredRepoEntity,
    branch: String,
    targetFolderPrefix: String,
    commitMessage: String,
    stagedFiles: List<StagedFileItem>,
    onProgress: (UploadPhaseUpdate) -> Unit,
  ): Result<UploadResultSummary> = withContext(Dispatchers.IO) {
    val activeFiles = stagedFiles.filter { it.isIncluded }
    if (activeFiles.isEmpty()) {
      return@withContext Result.failure(IllegalArgumentException("Pilih minimal satu file untuk diunggah."))
    }

    val token = tokenStorage.getDecryptedToken()
      ?: return@withContext Result.failure(
        IllegalStateException("Token GitHub belum terhubung. Tambahkan token terlebih dahulu.")
      )

    val authHeader = "Bearer $token"
    val cleanBranch = branch.trim().ifBlank { repo.defaultBranch.ifBlank { "main" } }
    val cleanPrefix = runCatching { PathSanitizer.sanitizeRepoRelativePath(targetFolderPrefix) }
      .getOrElse { return@withContext Result.failure(it) }
    val finalMessage = commitMessage.trim().ifBlank {
      if (activeFiles.size == 1) {
        "Upload ${activeFiles.first().displayName} via GitPush"
      } else {
        "Upload ${activeFiles.size} files via GitPush"
      }
    }

    val totalBytes = activeFiles.sumOf { it.sizeBytes }

    return@withContext try {
      onProgress(UploadPhaseUpdate.Preparing("Memeriksa branch '$cleanBranch' di ${repo.fullName}..."))

      // Validate file sizes & target paths upfront
      val resolvedPaths = activeFiles.map { item ->
        if (item.sizeBytes > MAX_SINGLE_FILE_BYTES) {
          throw IllegalArgumentException(
            "File '${item.displayName}' melebihi batas 45 MB untuk unggahan API."
          )
        }
        val targetPath = PathSanitizer.buildTargetRepoPath(cleanPrefix, item.relativePath)
        item to targetPath
      }

      val encodedBranch = encodePathSegments(cleanBranch)
      val refResponse = api.getBranchRef(authHeader, repo.owner, repo.name, encodedBranch)

      var baseCommitSha: String? = null
      var baseTreeSha: String? = null
      var filesToCommit = resolvedPaths
      var bootstrapCommitSha: String? = null
      var bootstrapCommitUrl: String? = null

      if (refResponse.isSuccessful && refResponse.body() != null) {
        baseCommitSha = refResponse.body()!!.obj.sha
        val commitResp = api.getCommit(authHeader, repo.owner, repo.name, baseCommitSha)
        if (!commitResp.isSuccessful || commitResp.body() == null) {
          throw IllegalStateException(extractApiError(commitResp, "Gagal membaca commit branch '$cleanBranch'."))
        }
        baseTreeSha = commitResp.body()!!.tree.sha
      } else if (refResponse.code() == 404 || refResponse.code() == 409) {
        // Empty repository or new branch: bootstrap first file via Contents API
        val (firstItem, firstPath) = resolvedPaths.first()
        onProgress(UploadPhaseUpdate.UploadingFile(1, resolvedPaths.size, firstPath))
        val firstBase64 = readUriAsBase64(firstItem)
        val putResp = api.putFileContent(
          authHeader = authHeader,
          owner = repo.owner,
          repo = repo.name,
          path = encodePathSegments(firstPath),
          request = PutContentRequest(
            message = finalMessage,
            content = firstBase64,
            branch = cleanBranch,
          ),
        )
        if (!putResp.isSuccessful || putResp.body() == null) {
          throw IllegalStateException(
            extractApiError(
              putResp,
              "Gagal mengunggah '${firstPath}' ke branch '$cleanBranch'."
            )
          )
        }
        bootstrapCommitSha = putResp.body()!!.commit.sha
        bootstrapCommitUrl = putResp.body()!!.commit.htmlUrl

        if (resolvedPaths.size == 1) {
          val url = bootstrapCommitUrl ?: "${repo.htmlUrl}/commit/$bootstrapCommitSha"
          recordSuccess(repo, cleanBranch, cleanPrefix, finalMessage, bootstrapCommitSha, url, 1, totalBytes)
          return@withContext Result.success(
            UploadResultSummary(
              commitSha = bootstrapCommitSha,
              commitUrl = url,
              fileCount = 1,
              totalBytes = totalBytes,
              branch = cleanBranch,
              repoFullName = repo.fullName,
            )
          )
        }

        // Now branch exists! Fetch commit & tree to commit remaining files atomically
        val newRefResp = api.getBranchRef(authHeader, repo.owner, repo.name, encodedBranch)
        if (!newRefResp.isSuccessful || newRefResp.body() == null) {
          throw IllegalStateException("Branch '$cleanBranch' berhasil dibuat tetapi gagal membaca ref terbaru.")
        }
        baseCommitSha = newRefResp.body()!!.obj.sha
        val commitResp = api.getCommit(authHeader, repo.owner, repo.name, baseCommitSha)
        baseTreeSha = commitResp.body()?.tree?.sha
          ?: throw IllegalStateException("Gagal membaca root tree commit.")
        filesToCommit = resolvedPaths.drop(1)
      } else {
        throw IllegalStateException(extractApiError(refResponse, "Gagal mengakses branch '$cleanBranch'."))
      }

      // Create blobs for each file in the atomic commit
      val treeEntries = mutableListOf<TreeEntryRequest>()
      val offsetCompleted = if (bootstrapCommitSha != null) 1 else 0
      val totalFiles = resolvedPaths.size

      filesToCommit.forEachIndexed { index, (item, targetPath) ->
        currentCoroutineContext().ensureActive()
        onProgress(
          UploadPhaseUpdate.UploadingFile(
            completed = offsetCompleted + index + 1,
            total = totalFiles,
            currentFilePath = targetPath,
          )
        )
        if (filesToCommit.size > 3 && index > 0) {
          kotlinx.coroutines.delay(80L)
        }
        val base64Content = readUriAsBase64(item)
        var blobResp = api.createBlob(
          authHeader = authHeader,
          owner = repo.owner,
          repo = repo.name,
          request = CreateBlobRequest(content = base64Content, encoding = "base64"),
        )
        if (blobResp.code() == 403 && blobResp.headers()["Retry-After"] != null) {
          val retrySec = blobResp.headers()["Retry-After"]?.toLongOrNull()?.coerceIn(1L, 5L) ?: 2L
          kotlinx.coroutines.delay(retrySec * 1000L)
          blobResp = api.createBlob(
            authHeader = authHeader,
            owner = repo.owner,
            repo = repo.name,
            request = CreateBlobRequest(content = base64Content, encoding = "base64"),
          )
        }
        if (!blobResp.isSuccessful || blobResp.body() == null) {
          throw IllegalStateException(extractApiError(blobResp, "Gagal mengunggah blob untuk '$targetPath'.", hasAuth = true))
        }
        treeEntries += TreeEntryRequest(
          path = targetPath,
          mode = "100644",
          type = "blob",
          sha = blobResp.body()!!.sha,
        )
      }

      onProgress(UploadPhaseUpdate.Finalizing("Menyusun tree & membuat commit..."))
      val treeResp = api.createTree(
        authHeader = authHeader,
        owner = repo.owner,
        repo = repo.name,
        request = CreateTreeRequest(baseTree = baseTreeSha, tree = treeEntries),
      )
      if (!treeResp.isSuccessful || treeResp.body() == null) {
        throw IllegalStateException(extractApiError(treeResp, "Gagal membuat Git tree di repository."))
      }

      val commitResp = api.createCommit(
        authHeader = authHeader,
        owner = repo.owner,
        repo = repo.name,
        request = CreateCommitRequest(
          message = finalMessage,
          tree = treeResp.body()!!.sha,
          parents = listOf(baseCommitSha!!),
        ),
      )
      if (!commitResp.isSuccessful || commitResp.body() == null) {
        throw IllegalStateException(extractApiError(commitResp, "Gagal membuat commit baru."))
      }
      val newCommitSha = commitResp.body()!!.sha
      val commitUrl = commitResp.body()!!.htmlUrl ?: "${repo.htmlUrl}/commit/$newCommitSha"

      onProgress(UploadPhaseUpdate.Finalizing("Memperbarui branch '$cleanBranch'..."))
      val updateResp = api.updateRef(
        authHeader = authHeader,
        owner = repo.owner,
        repo = repo.name,
        branch = encodedBranch,
        request = UpdateRefRequest(sha = newCommitSha, force = false),
      )
      if (!updateResp.isSuccessful) {
        throw IllegalStateException(extractApiError(updateResp, "Gagal memperbarui pointer branch '$cleanBranch'."))
      }

      recordSuccess(
        repo = repo,
        branch = cleanBranch,
        targetFolder = cleanPrefix,
        commitMessage = finalMessage,
        commitSha = newCommitSha,
        commitUrl = commitUrl,
        fileCount = totalFiles,
        totalBytes = totalBytes,
      )

      Result.success(
        UploadResultSummary(
          commitSha = newCommitSha,
          commitUrl = commitUrl,
          fileCount = totalFiles,
          totalBytes = totalBytes,
          branch = cleanBranch,
          repoFullName = repo.fullName,
        )
      )
    } catch (e: Exception) {
      val msg = e.message ?: "Terjadi kesalahan saat mengunggah ke GitHub."
      dao.insertHistory(
        UploadHistoryEntity(
          repoId = repo.id,
          repoFullName = repo.fullName,
          branch = cleanBranch,
          targetFolder = cleanPrefix,
          commitMessage = finalMessage,
          fileCount = activeFiles.size,
          totalBytes = totalBytes,
          status = "FAILED",
          errorMessage = msg,
        )
      )
      Result.failure(e)
    }
  }

  private suspend fun recordSuccess(
    repo: RegisteredRepoEntity,
    branch: String,
    targetFolder: String,
    commitMessage: String,
    commitSha: String,
    commitUrl: String,
    fileCount: Int,
    totalBytes: Long,
  ) {
    val now = System.currentTimeMillis()
    dao.updateLastUploadedAt(repo.id, now)
    dao.insertHistory(
      UploadHistoryEntity(
        repoId = repo.id,
        repoFullName = repo.fullName,
        branch = branch,
        targetFolder = targetFolder,
        commitMessage = commitMessage,
        commitSha = commitSha,
        commitUrl = commitUrl,
        fileCount = fileCount,
        totalBytes = totalBytes,
        status = "SUCCESS",
        timestamp = now,
      )
    )
  }

  private fun readUriAsBase64(item: StagedFileItem): String {
    item.inlineContent?.let { text ->
      val rawBytes = text.toByteArray(Charsets.UTF_8)
      return Base64.encodeToString(rawBytes, Base64.NO_WRAP)
    }

    val resolver = context.contentResolver
    val bytes = resolver.openInputStream(item.uri)?.use { input ->
      val buffer = ByteArray(16 * 1024)
      val output = ByteArrayOutputStream()
      var totalRead = 0L
      while (true) {
        val read = input.read(buffer)
        if (read == -1) break
        totalRead += read
        if (totalRead > MAX_SINGLE_FILE_BYTES) {
          throw IllegalArgumentException(
            "File '${item.displayName}' melebihi batas ukuran 45 MB."
          )
        }
        output.write(buffer, 0, read)
      }
      output.toByteArray()
    } ?: throw IllegalStateException("Tidak dapat membaca file '${item.displayName}'.")

    return Base64.encodeToString(bytes, Base64.NO_WRAP)
  }

  private fun encodePathSegments(path: String): String {
    return path.split("/")
      .filter { it.isNotEmpty() }
      .joinToString("/") { segment ->
        URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
      }
  }

  private fun <T> extractApiError(
    response: Response<T>,
    fallback: String,
    hasAuth: Boolean = true,
  ): String {
    val code = response.code()
    val errorBody = runCatching { response.errorBody()?.string() }.getOrNull()
    val parsedMessage = if (!errorBody.isNullOrBlank()) {
      runCatching {
        GitHubNetworkModule.moshi.adapter(GitHubErrorDto::class.java).fromJson(errorBody)?.message
      }.getOrNull()
    } else null

    val detail = parsedMessage ?: fallback
    val rateRemaining = response.headers()["X-RateLimit-Remaining"]
    val lowerDetail = detail.lowercase()

    return when (code) {
      401 -> "Token GitHub tidak valid atau kedaluwarsa (401). Silakan perbarui token Anda."
      403 -> when {
        rateRemaining == "0" || lowerDetail.contains("rate limit") -> {
          if (!hasAuth) {
            "Batas permintaan GitHub tanpa token tercapai (403). Hubungkan Token GitHub Anda agar kuota naik menjadi 5.000/jam."
          } else if (lowerDetail.contains("secondary")) {
            "Terlalu banyak permintaan ke GitHub dalam waktu singkat (403). Tunggu beberapa detik lalu coba lagi."
          } else {
            "Batas kuota API GitHub habis (403). Coba lagi beberapa menit lagi."
          }
        }
        lowerDetail.contains("personal access token") || lowerDetail.contains("not accessible") -> {
          "Izin token tidak mencukupi (403): $detail. Gunakan Classic Token (centang 'repo') atau aktifkan izin 'Contents: Read & write' pada Fine-grained Token."
        }
        else -> {
          "Akses ditolak GitHub (403): $detail. Pastikan akun & token Anda memiliki izin tulis ke repository ini."
        }
      }
      404 -> "Resource atau repository tidak ditemukan (404): $detail"
      422 -> "Permintaan ditolak GitHub (422): $detail"
      else -> "$detail ($code)"
    }
  }
}
