package com.example.data.repository

import android.content.Context
import android.net.Uri
import android.util.Base64
import com.example.data.files.PathSanitizer
import com.example.data.files.SafFileScanner
import com.example.data.files.StagedFileItem
import com.example.data.local.GitPushDao
import com.example.data.local.PendingUploadFileEntity
import com.example.data.local.PendingUploadJobEntity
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import retrofit2.Response
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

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

sealed interface UploadJobOutcome {
  data class Success(val summary: UploadResultSummary) : UploadJobOutcome
  data class TransientFailure(val reason: String) : UploadJobOutcome
  data class PermanentFailure(val reason: String) : UploadJobOutcome
}

private class TransientApiException(message: String) : IllegalStateException(message)

class GitPushRepository(
  private val context: Context,
  private val dao: GitPushDao,
  private val tokenStorage: SecureTokenStorage,
  private val api: GitHubApiService = GitHubNetworkModule.apiService,
) {
  companion object {
    const val MAX_SINGLE_FILE_BYTES = 45L * 1024L * 1024L // 45 MB safe mobile limit
    private const val TREE_CHUNK_SIZE = 150
    private const val MAX_CONCURRENT_BLOBS = 3
    private const val MAX_RETRY_ATTEMPTS = 4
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
      val response = executeWithRetry("memuat repository") {
        api.getUserRepositories("Bearer $token")
      }
      if (!response.isSuccessful || response.body() == null) {
        throw IllegalStateException(extractApiError(response, "Gagal memuat daftar repository dari GitHub.", hasAuth = true))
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
        val response = executeWithRetry("memeriksa repository") {
          api.getRepository(authHeader, parsed.owner, parsed.name)
        }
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
      val response = executeWithRetry("membuat repository") {
        api.createRepository(
          authHeader = "Bearer $token",
          request = CreateRepoRequest(
            name = cleanName,
            description = description.trim(),
            private = isPrivate,
            autoInit = true,
          ),
        )
      }
      if (!response.isSuccessful || response.body() == null) {
        val hint = if (response.code() == 403 || response.code() == 404) {
          "Pastikan token memiliki izin 'repo' (Classic) atau 'Administration: Read & write' (Fine-grained)."
        } else {
          "Gagal membuat repository baru di GitHub."
        }
        throw IllegalStateException(extractApiError(response, hint, hasAuth = true))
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
      val response = executeWithRetry("memuat branch") {
        api.getBranches("Bearer $token", owner, name)
      }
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
      val response = executeWithRetry("membaca folder") {
        api.getRepoContents(
          authHeader = "Bearer $token",
          owner = owner,
          repo = name,
          path = encodedPath,
          ref = branch?.takeIf { it.isNotBlank() },
        )
      }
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

  suspend fun createPendingUploadJob(
    repo: RegisteredRepoEntity,
    branch: String,
    targetFolderPrefix: String,
    commitMessage: String,
    stagedFiles: List<StagedFileItem>,
    includeSourceFolderName: Boolean = false,
  ): Result<String> = withContext(Dispatchers.IO) {
    val activeFiles = stagedFiles.filter { it.isIncluded }
    if (activeFiles.isEmpty()) {
      return@withContext Result.failure(IllegalArgumentException("Pilih minimal satu file untuk diunggah."))
    }

    if (tokenStorage.getDecryptedToken() == null) {
      return@withContext Result.failure(
        IllegalStateException("Token GitHub belum terhubung. Tambahkan token terlebih dahulu.")
      )
    }

    runCatching {
      val cleanBranch = branch.trim().ifBlank { repo.defaultBranch.ifBlank { "main" } }
      val cleanPrefix = PathSanitizer.sanitizeRepoRelativePath(targetFolderPrefix)
      val finalMessage = commitMessage.trim().ifBlank {
        if (activeFiles.size == 1) {
          "Upload ${activeFiles.first().displayName} via GitPush"
        } else {
          "Upload ${activeFiles.size} files via GitPush"
        }
      }

      val jobId = UUID.randomUUID().toString()
      val pendingFiles = activeFiles.map { item ->
        if (item.sizeBytes > MAX_SINGLE_FILE_BYTES) {
          throw IllegalArgumentException(
            "File '${item.displayName}' melebihi batas 45 MB untuk unggahan API."
          )
        }
        val effectivePath = item.effectiveRelativePath(includeSourceFolderName)
        val targetPath = PathSanitizer.buildTargetRepoPath(cleanPrefix, effectivePath)
        PendingUploadFileEntity(
          jobId = jobId,
          targetPath = targetPath,
          displayName = item.displayName,
          uriString = item.uri.toString(),
          inlineContent = item.inlineContent,
          sizeBytes = item.sizeBytes,
          uploadedBlobSha = null,
        )
      }

      val job = PendingUploadJobEntity(
        jobId = jobId,
        repoId = repo.id,
        repoFullName = repo.fullName,
        owner = repo.owner,
        repoName = repo.name,
        branch = cleanBranch,
        targetFolder = cleanPrefix,
        commitMessage = finalMessage,
        totalFiles = pendingFiles.size,
        totalBytes = pendingFiles.sumOf { it.sizeBytes },
      )

      dao.insertPendingJob(job)
      dao.insertPendingFiles(pendingFiles)
      jobId
    }
  }

  suspend fun cleanupPendingJob(jobId: String) = withContext(Dispatchers.IO) {
    val files = dao.getPendingFiles(jobId)
    files.forEach { file ->
      SafFileScanner.cleanupCacheUriIfOwned(context, file.uriString)
    }
    dao.deletePendingFilesForJob(jobId)
    dao.deletePendingJob(jobId)
  }

  suspend fun recordCancelledOrFailedJob(jobId: String, errorMessage: String) = withContext(Dispatchers.IO) {
    val job = dao.getPendingJob(jobId)
    if (job != null) {
      dao.insertHistory(
        UploadHistoryEntity(
          repoId = job.repoId,
          repoFullName = job.repoFullName,
          branch = job.branch,
          targetFolder = job.targetFolder,
          commitMessage = job.commitMessage,
          fileCount = job.totalFiles,
          totalBytes = job.totalBytes,
          status = "FAILED",
          errorMessage = errorMessage,
        )
      )
    }
    cleanupPendingJob(jobId)
  }

  suspend fun executePersistedUploadJob(
    jobId: String,
    onProgress: suspend (UploadPhaseUpdate) -> Unit,
  ): UploadJobOutcome = withContext(Dispatchers.IO) {
    val job = dao.getPendingJob(jobId)
      ?: return@withContext UploadJobOutcome.PermanentFailure("Data antrean unggah tidak ditemukan.")
    val pendingFiles = dao.getPendingFiles(jobId)
    if (pendingFiles.isEmpty()) {
      cleanupPendingJob(jobId)
      return@withContext UploadJobOutcome.PermanentFailure("Tidak ada file dalam antrean unggah.")
    }

    val token = tokenStorage.getDecryptedToken()
      ?: return@withContext UploadJobOutcome.PermanentFailure("Token GitHub belum terhubung.")

    val authHeader = "Bearer $token"
    val repoHtmlUrl = "https://github.com/${job.owner}/${job.repoName}"

    try {
      onProgress(UploadPhaseUpdate.Preparing("Memeriksa branch '${job.branch}' di ${job.repoFullName}..."))

      val encodedBranch = encodePathSegments(job.branch)
      val refResponse = executeWithRetry("memeriksa branch") {
        api.getBranchRef(authHeader, job.owner, job.repoName, encodedBranch)
      }

      var baseCommitSha: String?
      var baseTreeSha: String?
      var filesForBlobPhase = pendingFiles
      var bootstrapCommitSha: String? = null
      var bootstrapCommitUrl: String? = null

      if (refResponse.isSuccessful && refResponse.body() != null) {
        baseCommitSha = refResponse.body()!!.obj.sha
        val commitResp = executeWithRetry("membaca commit terakhir") {
          api.getCommit(authHeader, job.owner, job.repoName, baseCommitSha!!)
        }
        if (!commitResp.isSuccessful || commitResp.body() == null) {
          throw classifyFailure(commitResp, "Gagal membaca commit branch '${job.branch}'.")
        }
        baseTreeSha = commitResp.body()!!.tree.sha
      } else if (refResponse.code() == 404 || refResponse.code() == 409) {
        val firstFile = pendingFiles.first()
        onProgress(UploadPhaseUpdate.UploadingFile(1, pendingFiles.size, firstFile.targetPath))
        val firstBase64 = readPendingFileAsBase64(firstFile)
        val putResp = executeWithRetry("inisialisasi branch") {
          api.putFileContent(
            authHeader = authHeader,
            owner = job.owner,
            repo = job.repoName,
            path = encodePathSegments(firstFile.targetPath),
            request = PutContentRequest(
              message = job.commitMessage,
              content = firstBase64,
              branch = job.branch,
            ),
          )
        }
        if (!putResp.isSuccessful || putResp.body() == null) {
          throw classifyFailure(putResp, "Gagal mengunggah '${firstFile.targetPath}' ke branch '${job.branch}'.")
        }
        bootstrapCommitSha = putResp.body()!!.commit.sha
        bootstrapCommitUrl = putResp.body()!!.commit.htmlUrl

        if (pendingFiles.size == 1) {
          val url = bootstrapCommitUrl ?: "$repoHtmlUrl/commit/$bootstrapCommitSha"
          recordJobSuccess(job, bootstrapCommitSha, url)
          cleanupPendingJob(jobId)
          return@withContext UploadJobOutcome.Success(
            UploadResultSummary(
              commitSha = bootstrapCommitSha,
              commitUrl = url,
              fileCount = 1,
              totalBytes = job.totalBytes,
              branch = job.branch,
              repoFullName = job.repoFullName,
            )
          )
        }

        val newRefResp = executeWithRetry("membaca ref baru") {
          api.getBranchRef(authHeader, job.owner, job.repoName, encodedBranch)
        }
        if (!newRefResp.isSuccessful || newRefResp.body() == null) {
          throw TransientApiException("Branch '${job.branch}' baru dibuat, menunggu sinkronisasi GitHub.")
        }
        baseCommitSha = newRefResp.body()!!.obj.sha
        val commitResp = executeWithRetry("membaca tree baru") {
          api.getCommit(authHeader, job.owner, job.repoName, baseCommitSha!!)
        }
        if (!commitResp.isSuccessful || commitResp.body() == null) {
          throw classifyFailure(commitResp, "Gagal membaca root tree commit.")
        }
        baseTreeSha = commitResp.body()!!.tree.sha
        filesForBlobPhase = pendingFiles.drop(1)
      } else {
        throw classifyFailure(refResponse, "Gagal mengakses branch '${job.branch}'.")
      }

      // Parallel blob uploads with Room checkpoints (resume-safe!)
      val totalFiles = pendingFiles.size
      val initialDone = (if (bootstrapCommitSha != null) 1 else 0) +
        filesForBlobPhase.count { !it.uploadedBlobSha.isNullOrBlank() }
      val completedCounter = AtomicInteger(initialDone)
      val semaphore = Semaphore(MAX_CONCURRENT_BLOBS)

      val treeEntries = coroutineScope {
        filesForBlobPhase.map { pending ->
          async(Dispatchers.IO) {
            semaphore.withPermit {
              currentCoroutineContext().ensureActive()
              val existingSha = pending.uploadedBlobSha
              if (!existingSha.isNullOrBlank()) {
                return@withPermit TreeEntryRequest(
                  path = pending.targetPath,
                  mode = "100644",
                  type = "blob",
                  sha = existingSha,
                )
              }

              val base64Content = readPendingFileAsBase64(pending)
              val blobResp = executeWithRetry("unggah ${pending.displayName}") {
                api.createBlob(
                  authHeader = authHeader,
                  owner = job.owner,
                  repo = job.repoName,
                  request = CreateBlobRequest(content = base64Content, encoding = "base64"),
                )
              }
              if (!blobResp.isSuccessful || blobResp.body() == null) {
                throw classifyFailure(blobResp, "Gagal mengunggah blob untuk '${pending.targetPath}'.")
              }
              val blobSha = blobResp.body()!!.sha
              dao.markPendingFileBlobUploaded(pending.id, blobSha)

              val doneNow = completedCounter.incrementAndGet()
              onProgress(
                UploadPhaseUpdate.UploadingFile(
                  completed = doneNow.coerceAtMost(totalFiles),
                  total = totalFiles,
                  currentFilePath = pending.targetPath,
                )
              )

              TreeEntryRequest(
                path = pending.targetPath,
                mode = "100644",
                type = "blob",
                sha = blobSha,
              )
            }
          }
        }.awaitAll()
      }

      // Build tree in safe chunks & commit (with 422 fast-forward auto-rebase if branch moved)
      onProgress(UploadPhaseUpdate.Finalizing("Menyusun tree & membuat commit..."))
      val (newCommitSha, commitUrl) = commitTreeWithConflictRecovery(
        authHeader = authHeader,
        job = job,
        encodedBranch = encodedBranch,
        repoHtmlUrl = repoHtmlUrl,
        initialBaseCommitSha = baseCommitSha!!,
        initialBaseTreeSha = baseTreeSha!!,
        treeEntries = treeEntries,
        onProgress = onProgress,
      )

      recordJobSuccess(job, newCommitSha, commitUrl)
      cleanupPendingJob(jobId)

      UploadJobOutcome.Success(
        UploadResultSummary(
          commitSha = newCommitSha,
          commitUrl = commitUrl,
          fileCount = totalFiles,
          totalBytes = job.totalBytes,
          branch = job.branch,
          repoFullName = job.repoFullName,
        )
      )
    } catch (c: CancellationException) {
      throw c
    } catch (t: TransientApiException) {
      UploadJobOutcome.TransientFailure(t.message ?: "Koneksi atau server GitHub sibuk. Mencoba ulang otomatis...")
    } catch (io: IOException) {
      UploadJobOutcome.TransientFailure("Koneksi terputus (${io.localizedMessage ?: "jaringan tidak stabil"}). Melanjutkan otomatis saat terhubung...")
    } catch (e: Exception) {
      val msg = e.message ?: "Terjadi kesalahan saat mengunggah ke GitHub."
      recordCancelledOrFailedJob(jobId, msg)
      UploadJobOutcome.PermanentFailure(msg)
    }
  }

  private suspend fun commitTreeWithConflictRecovery(
    authHeader: String,
    job: PendingUploadJobEntity,
    encodedBranch: String,
    repoHtmlUrl: String,
    initialBaseCommitSha: String,
    initialBaseTreeSha: String,
    treeEntries: List<TreeEntryRequest>,
    onProgress: suspend (UploadPhaseUpdate) -> Unit,
  ): Pair<String, String> {
    var currentBaseCommitSha = initialBaseCommitSha
    var currentBaseTreeSha = initialBaseTreeSha

    repeat(2) { attempt ->
      val chunks = treeEntries.chunked(TREE_CHUNK_SIZE)
      var runningTreeSha = currentBaseTreeSha

      chunks.forEachIndexed { chunkIdx, chunkEntries ->
        if (chunks.size > 1) {
          onProgress(
            UploadPhaseUpdate.Finalizing("Menyusun tree bagian ${chunkIdx + 1}/${chunks.size}...")
          )
        }
        val treeResp = executeWithRetry("membuat Git tree") {
          api.createTree(
            authHeader = authHeader,
            owner = job.owner,
            repo = job.repoName,
            request = CreateTreeRequest(baseTree = runningTreeSha, tree = chunkEntries),
          )
        }
        if (!treeResp.isSuccessful || treeResp.body() == null) {
          throw classifyFailure(treeResp, "Gagal membuat Git tree di repository.")
        }
        runningTreeSha = treeResp.body()!!.sha
      }

      onProgress(UploadPhaseUpdate.Finalizing("Membuat commit ke '${job.branch}'..."))
      val commitResp = executeWithRetry("membuat commit") {
        api.createCommit(
          authHeader = authHeader,
          owner = job.owner,
          repo = job.repoName,
          request = CreateCommitRequest(
            message = job.commitMessage,
            tree = runningTreeSha,
            parents = listOf(currentBaseCommitSha),
          ),
        )
      }
      if (!commitResp.isSuccessful || commitResp.body() == null) {
        throw classifyFailure(commitResp, "Gagal membuat commit baru.")
      }

      val newCommitSha = commitResp.body()!!.sha
      val commitUrl = commitResp.body()!!.htmlUrl ?: "$repoHtmlUrl/commit/$newCommitSha"

      onProgress(UploadPhaseUpdate.Finalizing("Memperbarui branch '${job.branch}'..."))
      val updateResp = executeWithRetry("memperbarui branch") {
        api.updateRef(
          authHeader = authHeader,
          owner = job.owner,
          repo = job.repoName,
          branch = encodedBranch,
          request = UpdateRefRequest(sha = newCommitSha, force = false),
        )
      }

      if (updateResp.isSuccessful) {
        return newCommitSha to commitUrl
      }

      // Fast-forward conflict (branch updated externally during long upload): refresh head & re-apply!
      if (updateResp.code() == 422 && attempt == 0) {
        onProgress(UploadPhaseUpdate.Finalizing("Menyelaraskan commit terbaru di branch '${job.branch}'..."))
        val latestRef = executeWithRetry("membaca ref terbaru") {
          api.getBranchRef(authHeader, job.owner, job.repoName, encodedBranch)
        }
        val latestCommitSha = latestRef.body()?.obj?.sha
          ?: throw classifyFailure(updateResp, "Gagal memperbarui branch '${job.branch}'.")
        val latestCommit = executeWithRetry("membaca tree terbaru") {
          api.getCommit(authHeader, job.owner, job.repoName, latestCommitSha)
        }
        currentBaseCommitSha = latestCommitSha
        currentBaseTreeSha = latestCommit.body()?.tree?.sha
          ?: throw classifyFailure(updateResp, "Gagal membaca tree terbaru branch '${job.branch}'.")
      } else {
        throw classifyFailure(updateResp, "Gagal memperbarui pointer branch '${job.branch}'.")
      }
    }

    throw TransientApiException("Branch berubah bersamaan. Mencoba menyelaraskan ulang...")
  }

  private suspend fun <T> executeWithRetry(
    actionLabel: String,
    block: suspend () -> Response<T>,
  ): Response<T> {
    var lastException: Exception? = null
    for (attempt in 1..MAX_RETRY_ATTEMPTS) {
      currentCoroutineContext().ensureActive()
      try {
        val response = block()
        if (response.isSuccessful) return response

        val code = response.code()
        val retryAfterSec = response.headers()["Retry-After"]?.toLongOrNull()
        val isTransientHttp = code == 408 || code == 429 || code in 500..599 ||
          (code == 403 && (retryAfterSec != null || response.headers()["X-RateLimit-Remaining"] != "0" && peekErrorMessage(response)?.contains("secondary", ignoreCase = true) == true))

        if (!isTransientHttp || attempt == MAX_RETRY_ATTEMPTS) {
          return response
        }

        val backoffMs = if (retryAfterSec != null) {
          (retryAfterSec.coerceIn(1L, 10L)) * 1000L
        } else {
          (1000L * (1L shl (attempt - 1))).coerceAtMost(8000L)
        }
        delay(backoffMs)
      } catch (c: CancellationException) {
        throw c
      } catch (io: IOException) {
        lastException = io
        if (attempt == MAX_RETRY_ATTEMPTS) {
          throw io
        }
        val backoffMs = (1000L * (1L shl (attempt - 1))).coerceAtMost(8000L)
        delay(backoffMs)
      }
    }
    throw lastException ?: IOException("Gagal melakukan $actionLabel.")
  }

  private fun <T> classifyFailure(response: Response<T>, fallback: String): IllegalStateException {
    val code = response.code()
    val message = extractApiError(response, fallback, hasAuth = true)
    return if (code == 408 || code == 429 || code in 500..599) {
      TransientApiException(message)
    } else if (code == 403 && message.contains("waktu singkat", ignoreCase = true)) {
      TransientApiException(message)
    } else {
      IllegalStateException(message)
    }
  }

  private suspend fun recordJobSuccess(
    job: PendingUploadJobEntity,
    commitSha: String,
    commitUrl: String,
  ) {
    val now = System.currentTimeMillis()
    dao.updateLastUploadedAt(job.repoId, now)
    dao.insertHistory(
      UploadHistoryEntity(
        repoId = job.repoId,
        repoFullName = job.repoFullName,
        branch = job.branch,
        targetFolder = job.targetFolder,
        commitMessage = job.commitMessage,
        commitSha = commitSha,
        commitUrl = commitUrl,
        fileCount = job.totalFiles,
        totalBytes = job.totalBytes,
        status = "SUCCESS",
        timestamp = now,
      )
    )
  }

  private fun readPendingFileAsBase64(file: PendingUploadFileEntity): String {
    file.inlineContent?.let { text ->
      val rawBytes = text.toByteArray(Charsets.UTF_8)
      return Base64.encodeToString(rawBytes, Base64.NO_WRAP)
    }

    val uri = Uri.parse(file.uriString)
    val resolver = context.contentResolver
    val bytes = resolver.openInputStream(uri)?.use { input ->
      val buffer = ByteArray(16 * 1024)
      val output = ByteArrayOutputStream()
      var totalRead = 0L
      while (true) {
        val read = input.read(buffer)
        if (read == -1) break
        totalRead += read
        if (totalRead > MAX_SINGLE_FILE_BYTES) {
          throw IllegalArgumentException(
            "File '${file.displayName}' melebihi batas ukuran 45 MB."
          )
        }
        output.write(buffer, 0, read)
      }
      output.toByteArray()
    } ?: throw IllegalStateException("Tidak dapat membaca file '${file.displayName}'. Pastikan file masih tersedia.")

    return Base64.encodeToString(bytes, Base64.NO_WRAP)
  }

  private fun encodePathSegments(path: String): String {
    return path.split("/")
      .filter { it.isNotEmpty() }
      .joinToString("/") { segment ->
        URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
      }
  }

  private fun <T> peekErrorMessage(response: Response<T>): String? {
    val errorBody = runCatching {
      val source = response.errorBody()?.source() ?: return@runCatching null
      source.request(Long.MAX_VALUE)
      source.buffer.clone().readUtf8()
    }.getOrNull()
    return if (!errorBody.isNullOrBlank()) {
      runCatching {
        GitHubNetworkModule.moshi.adapter(GitHubErrorDto::class.java).fromJson(errorBody)?.message
      }.getOrNull()
    } else null
  }

  private fun <T> extractApiError(
    response: Response<T>,
    fallback: String,
    hasAuth: Boolean = true,
  ): String {
    val code = response.code()
    val parsedMessage = peekErrorMessage(response)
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
      in 500..599 -> "Server GitHub sedang gangguan sementara ($code). Aplikasi otomatis mencoba ulang."
      else -> "$detail ($code)"
    }
  }
}
