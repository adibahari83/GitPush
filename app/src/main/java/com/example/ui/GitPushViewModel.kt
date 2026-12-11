package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.data.files.PathSanitizer
import com.example.data.files.SafFileScanner
import com.example.data.files.StagedFileItem
import com.example.data.local.AppDatabase
import com.example.data.local.RegisteredRepoEntity
import com.example.data.local.UploadHistoryEntity
import com.example.data.remote.GitHubContentItemDto
import com.example.data.remote.GitHubRepoDto
import com.example.data.repository.GitPushRepository
import com.example.data.repository.UploadResultSummary
import com.example.data.security.GitHubUserProfile
import com.example.data.security.SecureTokenStorage
import com.example.data.worker.UploadWorker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.TimeUnit

enum class AppTab {
  UPLOAD,
  REPOS,
  HISTORY,
}

sealed interface UploadProgressState {
  data object Idle : UploadProgressState
  data class Running(
    val phaseLabel: String,
    val completedFiles: Int,
    val totalFiles: Int,
    val currentFilePath: String?,
  ) : UploadProgressState
  data class Success(val summary: UploadResultSummary) : UploadProgressState
  data class Error(val message: String) : UploadProgressState
}

sealed interface RemoteReposUiState {
  data object Idle : RemoteReposUiState
  data object Loading : RemoteReposUiState
  data class Loaded(val repos: List<GitHubRepoDto>) : RemoteReposUiState
  data class Error(val message: String) : RemoteReposUiState
}

sealed interface RepoContentsUiState {
  data object Idle : RepoContentsUiState
  data object Loading : RepoContentsUiState
  data class Loaded(
    val repo: RegisteredRepoEntity,
    val currentPath: String,
    val items: List<GitHubContentItemDto>,
  ) : RepoContentsUiState
  data class Error(val message: String) : RepoContentsUiState
}

data class GitPushUiState(
  val currentTab: AppTab = AppTab.UPLOAD,
  val userProfile: GitHubUserProfile? = null,
  val hasToken: Boolean = false,
  val registeredRepos: List<RegisteredRepoEntity> = emptyList(),
  val selectedRepo: RegisteredRepoEntity? = null,
  val availableBranches: List<String> = emptyList(),
  val isLoadingBranches: Boolean = false,
  val selectedBranch: String = "main",
  val targetFolderPrefix: String = "",
  val commitMessage: String = "",
  val stagedFiles: List<StagedFileItem> = emptyList(),
  val skipHiddenFiles: Boolean = true,
  val includeSourceFolderName: Boolean = false,
  val isScanningFiles: Boolean = false,
  val uploadProgress: UploadProgressState = UploadProgressState.Idle,
  val uploadHistory: List<UploadHistoryEntity> = emptyList(),
  val remoteReposState: RemoteReposUiState = RemoteReposUiState.Idle,
  val repoContentsState: RepoContentsUiState = RepoContentsUiState.Idle,
  val isVerifyingToken: Boolean = false,
  val tokenError: String? = null,
  val isSavingRepo: Boolean = false,
  val repoFormError: String? = null,
  val snackbarMessage: String? = null,
) {
  val includedFileCount: Int
    get() = stagedFiles.count { it.isIncluded }

  val includedTotalBytes: Long
    get() = stagedFiles.filter { it.isIncluded }.sumOf { it.sizeBytes }

  val hasPickedFolders: Boolean
    get() = stagedFiles.any { it.fromFolder && !it.sourceFolderName.isNullOrBlank() }
}

private data class WorkspaceDraftState(
  val currentTab: AppTab = AppTab.UPLOAD,
  val availableBranches: List<String> = emptyList(),
  val isLoadingBranches: Boolean = false,
  val selectedBranch: String = "main",
  val targetFolderPrefix: String = "",
  val commitMessage: String = "",
  val stagedFiles: List<StagedFileItem> = emptyList(),
  val includeSourceFolderName: Boolean = false,
  val isScanningFiles: Boolean = false,
  val isPreparingUpload: Boolean = false,
  val lastQueuedTotalFiles: Int = 0,
  val dismissedWorkIds: Set<UUID> = emptySet(),
  val remoteReposState: RemoteReposUiState = RemoteReposUiState.Idle,
  val repoContentsState: RepoContentsUiState = RepoContentsUiState.Idle,
  val isVerifyingToken: Boolean = false,
  val tokenError: String? = null,
  val isSavingRepo: Boolean = false,
  val repoFormError: String? = null,
  val snackbarMessage: String? = null,
)

class GitPushViewModel(application: Application) : AndroidViewModel(application) {

  private val workManager: WorkManager by lazy {
    WorkManager.getInstance(application)
  }

  private val repository: GitPushRepository by lazy {
    val db = AppDatabase.getInstance(application)
    val tokenStorage = SecureTokenStorage(application)
    GitPushRepository(
      context = application.applicationContext,
      dao = db.gitPushDao(),
      tokenStorage = tokenStorage,
    )
  }

  private val draftState = MutableStateFlow(WorkspaceDraftState())
  private var lastAppliedRepoId: Long? = null
  private var latestObservedWorkInfo: WorkInfo? = null

  private val persistedFlow = combine(
    repository.userProfileFlow,
    repository.hasTokenFlow,
    repository.registeredReposFlow,
    repository.selectedRepoIdFlow,
    repository.skipHiddenFilesFlow,
  ) { profile, hasToken, repos, selectedId, skipHidden ->
    PersistedBundle(profile, hasToken, repos, selectedId, skipHidden)
  }

  val uiState: StateFlow<GitPushUiState> = combine(
    persistedFlow,
    repository.uploadHistoryFlow,
    workManager.getWorkInfosForUniqueWorkFlow(UploadWorker.UNIQUE_WORK_NAME),
    draftState,
  ) { persisted, history, workInfos, draft ->
    val activeRepo = persisted.repos.firstOrNull { it.id == persisted.selectedRepoId }
      ?: persisted.repos.firstOrNull()

    val branchToUse = if (activeRepo != null && activeRepo.id != lastAppliedRepoId) {
      lastAppliedRepoId = activeRepo.id
      activeRepo.defaultBranch.ifBlank { "main" }
    } else {
      draft.selectedBranch
    }

    val latestWork = workInfos.firstOrNull()
    latestObservedWorkInfo = latestWork
    val uploadProgress = resolveUploadProgress(latestWork, draft)

    GitPushUiState(
      currentTab = draft.currentTab,
      userProfile = persisted.profile,
      hasToken = persisted.hasToken,
      registeredRepos = persisted.repos,
      selectedRepo = activeRepo,
      availableBranches = draft.availableBranches,
      isLoadingBranches = draft.isLoadingBranches,
      selectedBranch = branchToUse,
      targetFolderPrefix = draft.targetFolderPrefix,
      commitMessage = draft.commitMessage,
      stagedFiles = draft.stagedFiles,
      skipHiddenFiles = persisted.skipHidden,
      includeSourceFolderName = draft.includeSourceFolderName,
      isScanningFiles = draft.isScanningFiles,
      uploadProgress = uploadProgress,
      uploadHistory = history,
      remoteReposState = draft.remoteReposState,
      repoContentsState = draft.repoContentsState,
      isVerifyingToken = draft.isVerifyingToken,
      tokenError = draft.tokenError,
      isSavingRepo = draft.isSavingRepo,
      repoFormError = draft.repoFormError,
      snackbarMessage = draft.snackbarMessage,
    )
  }.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5000),
    initialValue = GitPushUiState(),
  )

  private data class PersistedBundle(
    val profile: GitHubUserProfile?,
    val hasToken: Boolean,
    val repos: List<RegisteredRepoEntity>,
    val selectedRepoId: Long?,
    val skipHidden: Boolean,
  )

  private fun resolveUploadProgress(
    workInfo: WorkInfo?,
    draft: WorkspaceDraftState,
  ): UploadProgressState {
    if (draft.isPreparingUpload) {
      return UploadProgressState.Running(
        phaseLabel = "Menyimpan antrean unggahan anti-gagal...",
        completedFiles = 0,
        totalFiles = draft.lastQueuedTotalFiles,
        currentFilePath = null,
      )
    }

    if (workInfo == null) return UploadProgressState.Idle

    return when (workInfo.state) {
      WorkInfo.State.ENQUEUED,
      WorkInfo.State.BLOCKED -> {
        val label = if (workInfo.runAttemptCount > 0) {
          "Menunggu koneksi atau server GitHub pulih untuk lanjut otomatis (Percobaan ke-${workInfo.runAttemptCount + 1})..."
        } else {
          "Menunggu koneksi & menyiapkan unggahan latar belakang..."
        }
        val progress = workInfo.progress
        val total = progress.getInt(UploadWorker.KEY_TOTAL_FILES, draft.lastQueuedTotalFiles)
        val completed = progress.getInt(UploadWorker.KEY_COMPLETED_FILES, 0)
        UploadProgressState.Running(
          phaseLabel = label,
          completedFiles = completed,
          totalFiles = total,
          currentFilePath = progress.getString(UploadWorker.KEY_CURRENT_FILE),
        )
      }

      WorkInfo.State.RUNNING -> {
        val progress = workInfo.progress
        val phaseLabel = progress.getString(UploadWorker.KEY_PHASE_LABEL)
          ?: "Mengunggah ke GitHub di latar belakang..."
        val completed = progress.getInt(UploadWorker.KEY_COMPLETED_FILES, 0)
        val total = progress.getInt(UploadWorker.KEY_TOTAL_FILES, draft.lastQueuedTotalFiles)
        val currentFile = progress.getString(UploadWorker.KEY_CURRENT_FILE)
        UploadProgressState.Running(
          phaseLabel = phaseLabel,
          completedFiles = completed,
          totalFiles = total,
          currentFilePath = currentFile,
        )
      }

      WorkInfo.State.SUCCEEDED -> {
        if (workInfo.id in draft.dismissedWorkIds) {
          UploadProgressState.Idle
        } else {
          val out = workInfo.outputData
          UploadProgressState.Success(
            UploadResultSummary(
              commitSha = out.getString(UploadWorker.KEY_COMMIT_SHA).orEmpty(),
              commitUrl = out.getString(UploadWorker.KEY_COMMIT_URL).orEmpty(),
              fileCount = out.getInt(UploadWorker.KEY_FILE_COUNT, 0),
              totalBytes = out.getLong(UploadWorker.KEY_TOTAL_BYTES, 0L),
              branch = out.getString(UploadWorker.KEY_BRANCH).orEmpty(),
              repoFullName = out.getString(UploadWorker.KEY_REPO_FULL_NAME).orEmpty(),
            )
          )
        }
      }

      WorkInfo.State.FAILED -> {
        if (workInfo.id in draft.dismissedWorkIds) {
          UploadProgressState.Idle
        } else {
          val msg = workInfo.outputData.getString(UploadWorker.KEY_ERROR_MESSAGE)
            ?: "Gagal mengunggah ke GitHub."
          UploadProgressState.Error(msg)
        }
      }

      WorkInfo.State.CANCELLED -> UploadProgressState.Idle
    }
  }

  fun switchTab(tab: AppTab) {
    draftState.update { it.copy(currentTab = tab) }
  }

  fun selectRepo(repo: RegisteredRepoEntity, switchToUpload: Boolean = false) {
    viewModelScope.launch {
      repository.selectRepo(repo.id)
      lastAppliedRepoId = repo.id
      draftState.update {
        it.copy(
          currentTab = if (switchToUpload) AppTab.UPLOAD else it.currentTab,
          selectedBranch = repo.defaultBranch.ifBlank { "main" },
          targetFolderPrefix = repo.defaultTargetPath,
          availableBranches = emptyList(),
        )
      }
      refreshBranchesForRepo(repo)
    }
  }

  fun refreshBranchesForRepo(repo: RegisteredRepoEntity) {
    viewModelScope.launch {
      draftState.update { it.copy(isLoadingBranches = true) }
      val result = repository.fetchBranches(repo.owner, repo.name)
      draftState.update { state ->
        state.copy(
          isLoadingBranches = false,
          availableBranches = result.getOrDefault(emptyList()),
        )
      }
    }
  }

  fun updateSelectedBranch(branch: String) {
    draftState.update { it.copy(selectedBranch = branch) }
  }

  fun updateTargetFolderPrefix(prefix: String) {
    draftState.update { it.copy(targetFolderPrefix = prefix) }
  }

  fun updateCommitMessage(message: String) {
    draftState.update { it.copy(commitMessage = message) }
  }

  fun toggleSkipHiddenFiles(skip: Boolean) {
    viewModelScope.launch {
      repository.setSkipHiddenFiles(skip)
    }
  }

  fun toggleIncludeSourceFolderName(include: Boolean) {
    draftState.update { it.copy(includeSourceFolderName = include) }
  }

  fun selectRepoWithFolder(repo: RegisteredRepoEntity, folderPath: String) {
    viewModelScope.launch {
      repository.selectRepo(repo.id)
      lastAppliedRepoId = repo.id
      val cleanFolder = runCatching { PathSanitizer.sanitizeRepoRelativePath(folderPath) }.getOrDefault("")
      draftState.update {
        it.copy(
          currentTab = AppTab.UPLOAD,
          selectedBranch = repo.defaultBranch.ifBlank { "main" },
          targetFolderPrefix = cleanFolder,
          availableBranches = emptyList(),
          snackbarMessage = if (cleanFolder.isBlank()) {
            "Repository ${repo.fullName} siap untuk unggah."
          } else {
            "Tujuan unggah diatur ke /$cleanFolder di ${repo.fullName}."
          },
        )
      }
      refreshBranchesForRepo(repo)
    }
  }

  fun onFilesPicked(uris: List<Uri>) {
    if (uris.isEmpty()) return
    val skipHidden = uiState.value.skipHiddenFiles
    viewModelScope.launch {
      draftState.update { it.copy(isScanningFiles = true) }
      val result = runCatching {
        SafFileScanner.scanMultipleFiles(getApplication(), uris, skipHidden)
      }
      result.onSuccess { scanned ->
        draftState.update { state ->
          val includeRoot = state.includeSourceFolderName
          val existingPaths = state.stagedFiles
            .map { it.effectiveRelativePath(includeRoot) }
            .toHashSet()
          val uniqueNew = scanned.filterNot { it.effectiveRelativePath(includeRoot) in existingPaths }
          state.copy(
            isScanningFiles = false,
            stagedFiles = state.stagedFiles + uniqueNew,
            snackbarMessage = if (scanned.isEmpty()) {
              "Tidak ada file valid yang dipilih."
            } else {
              "${uniqueNew.size} file ditambahkan ke antrean."
            },
          )
        }
      }.onFailure { err ->
        draftState.update {
          it.copy(
            isScanningFiles = false,
            snackbarMessage = err.message ?: "Gagal membaca file yang dipilih.",
          )
        }
      }
    }
  }

  fun onFolderPicked(treeUri: Uri?) {
    if (treeUri == null) return
    val skipHidden = uiState.value.skipHiddenFiles
    viewModelScope.launch {
      draftState.update { it.copy(isScanningFiles = true) }
      val result = runCatching {
        SafFileScanner.scanDocumentTree(getApplication(), treeUri, skipHidden)
      }
      result.onSuccess { scanned ->
        draftState.update { state ->
          val includeRoot = state.includeSourceFolderName
          val existingPaths = state.stagedFiles
            .map { it.effectiveRelativePath(includeRoot) }
            .toHashSet()
          val uniqueNew = scanned.filterNot { it.effectiveRelativePath(includeRoot) in existingPaths }
          state.copy(
            isScanningFiles = false,
            stagedFiles = state.stagedFiles + uniqueNew,
            snackbarMessage = if (scanned.isEmpty()) {
              "Folder kosong atau semua file tersembunyi dilewati."
            } else {
              "${uniqueNew.size} file & subfolder siap diunggah."
            },
          )
        }
      }.onFailure { err ->
        draftState.update {
          it.copy(
            isScanningFiles = false,
            snackbarMessage = err.message ?: "Gagal membaca folder yang dipilih.",
          )
        }
      }
    }
  }

  fun onZipPicked(zipUri: Uri?) {
    if (zipUri == null) return
    val skipHidden = uiState.value.skipHiddenFiles
    viewModelScope.launch {
      draftState.update { it.copy(isScanningFiles = true) }
      val result = runCatching {
        SafFileScanner.extractZipArchive(getApplication(), zipUri, skipHidden)
      }
      result.onSuccess { extracted ->
        val skippedDuplicates = mutableListOf<StagedFileItem>()
        draftState.update { state ->
          val includeRoot = state.includeSourceFolderName
          val existingPaths = state.stagedFiles
            .map { it.effectiveRelativePath(includeRoot) }
            .toHashSet()
          val uniqueNew = mutableListOf<StagedFileItem>()
          for (item in extracted) {
            if (item.effectiveRelativePath(includeRoot) in existingPaths) {
              skippedDuplicates += item
            } else {
              uniqueNew += item
            }
          }
          state.copy(
            isScanningFiles = false,
            stagedFiles = state.stagedFiles + uniqueNew,
            snackbarMessage = if (uniqueNew.isEmpty()) {
              "Semua file dari ZIP sudah ada di antrean."
            } else {
              "ZIP berhasil diekstrak: ${uniqueNew.size} file siap diunggah."
            },
          )
        }
        if (skippedDuplicates.isNotEmpty()) {
          SafFileScanner.cleanupStagedCacheFiles(getApplication(), skippedDuplicates)
        }
      }.onFailure { err ->
        draftState.update {
          it.copy(
            isScanningFiles = false,
            snackbarMessage = err.message ?: "Gagal mengekstrak file ZIP yang dipilih.",
          )
        }
      }
    }
  }

  fun addInlineTextFile(rawFileName: String, content: String): String? {
    val cleanPath = runCatching {
      PathSanitizer.sanitizeRepoRelativePath(rawFileName)
    }.getOrElse { return it.message ?: "Nama file tidak valid." }

    if (cleanPath.isBlank()) {
      return "Masukkan nama file (contoh: README.md atau notes/catatan.txt)."
    }

    val existingPaths = draftState.value.stagedFiles.map { it.relativePath }.toHashSet()
    if (cleanPath in existingPaths) {
      return "File '$cleanPath' sudah ada di antrean unggah."
    }

    val byteSize = content.toByteArray(Charsets.UTF_8).size.toLong()
    val newItem = StagedFileItem(
      uri = Uri.EMPTY,
      displayName = cleanPath.substringAfterLast('/'),
      relativePath = cleanPath,
      sizeBytes = byteSize,
      mimeType = "text/plain",
      fromFolder = cleanPath.contains('/'),
      inlineContent = content,
    )
    draftState.update { state ->
      state.copy(
        stagedFiles = state.stagedFiles + newItem,
        snackbarMessage = "File '$cleanPath' ditambahkan ke antrean.",
      )
    }
    return null
  }

  fun toggleFileIncluded(fileId: String) {
    draftState.update { state ->
      state.copy(
        stagedFiles = state.stagedFiles.map { item ->
          if (item.id == fileId) item.copy(isIncluded = !item.isIncluded) else item
        }
      )
    }
  }

  fun removeStagedFile(fileId: String) {
    var removedItem: StagedFileItem? = null
    draftState.update { state ->
      removedItem = state.stagedFiles.firstOrNull { it.id == fileId }
      state.copy(stagedFiles = state.stagedFiles.filterNot { it.id == fileId })
    }
    removedItem?.let {
      SafFileScanner.cleanupStagedCacheFiles(getApplication(), listOf(it))
    }
  }

  fun clearStagedFiles() {
    val oldItems = draftState.value.stagedFiles
    draftState.update { it.copy(stagedFiles = emptyList(), commitMessage = "") }
    SafFileScanner.cleanupStagedCacheFiles(getApplication(), oldItems)
  }

  fun startUpload() {
    val state = uiState.value
    val repo = state.selectedRepo
    if (repo == null) {
      draftState.update { it.copy(snackbarMessage = "Pilih atau daftarkan repository GitHub terlebih dahulu.") }
      return
    }
    if (state.includedFileCount == 0) {
      draftState.update { it.copy(snackbarMessage = "Pilih minimal satu file atau folder untuk diunggah.") }
      return
    }
    if (!state.hasToken) {
      draftState.update { it.copy(snackbarMessage = "Hubungkan Token GitHub Anda terlebih dahulu.") }
      return
    }

    val queuedTotal = state.includedFileCount
    viewModelScope.launch {
      draftState.update {
        it.copy(
          isPreparingUpload = true,
          lastQueuedTotalFiles = queuedTotal,
        )
      }

      val jobResult = repository.createPendingUploadJob(
        repo = repo,
        branch = state.selectedBranch,
        targetFolderPrefix = state.targetFolderPrefix,
        commitMessage = state.commitMessage,
        stagedFiles = state.stagedFiles,
        includeSourceFolderName = state.includeSourceFolderName,
      )

      jobResult.onSuccess { jobId ->
        val constraints = Constraints.Builder()
          .setRequiredNetworkType(NetworkType.CONNECTED)
          .build()

        val request = OneTimeWorkRequestBuilder<UploadWorker>()
          .setInputData(workDataOf(UploadWorker.KEY_JOB_ID to jobId))
          .setConstraints(constraints)
          .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
          .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
          .build()

        workManager.enqueueUniqueWork(
          UploadWorker.UNIQUE_WORK_NAME,
          ExistingWorkPolicy.REPLACE,
          request,
        )

        draftState.update {
          it.copy(
            isPreparingUpload = false,
            stagedFiles = emptyList(),
            commitMessage = "",
            dismissedWorkIds = it.dismissedWorkIds - request.id,
          )
        }
      }.onFailure { err ->
        draftState.update {
          it.copy(
            isPreparingUpload = false,
            snackbarMessage = err.message ?: "Gagal menyiapkan antrean unggah.",
          )
        }
      }
    }
  }

  fun cancelUpload() {
    workManager.cancelUniqueWork(UploadWorker.UNIQUE_WORK_NAME)
    draftState.update {
      it.copy(
        isPreparingUpload = false,
        snackbarMessage = "Proses unggah dibatalkan.",
      )
    }
  }

  fun dismissUploadProgress() {
    val workId = latestObservedWorkInfo?.id
    draftState.update {
      it.copy(
        dismissedWorkIds = if (workId != null) it.dismissedWorkIds + workId else it.dismissedWorkIds
      )
    }
    workManager.pruneWork()
  }

  fun verifyAndSaveToken(token: String, onSuccess: () -> Unit) {
    viewModelScope.launch {
      draftState.update { it.copy(isVerifyingToken = true, tokenError = null) }
      val result = repository.verifyAndSaveToken(token)
      result.onSuccess { profile ->
        draftState.update {
          it.copy(
            isVerifyingToken = false,
            tokenError = null,
            snackbarMessage = "Terhubung sebagai @${profile.login}",
          )
        }
        onSuccess()
      }.onFailure { err ->
        draftState.update {
          it.copy(
            isVerifyingToken = false,
            tokenError = err.message ?: "Gagal memverifikasi token.",
          )
        }
      }
    }
  }

  fun clearTokenError() {
    draftState.update { it.copy(tokenError = null) }
  }

  fun disconnectToken() {
    viewModelScope.launch {
      repository.disconnectToken()
      draftState.update {
        it.copy(
          remoteReposState = RemoteReposUiState.Idle,
          snackbarMessage = "Token GitHub dihapus dari perangkat.",
        )
      }
    }
  }

  fun registerManualRepo(
    repoInput: String,
    branch: String,
    targetPath: String,
    verifyRemote: Boolean,
    onSuccess: () -> Unit,
  ) {
    viewModelScope.launch {
      draftState.update { it.copy(isSavingRepo = true, repoFormError = null) }
      val result = repository.registerManualRepository(
        rawInput = repoInput,
        branchOverride = branch,
        defaultTargetPath = targetPath,
        verifyWithGitHub = verifyRemote,
      )
      result.onSuccess { saved ->
        lastAppliedRepoId = saved.id
        draftState.update {
          it.copy(
            isSavingRepo = false,
            repoFormError = null,
            selectedBranch = saved.defaultBranch,
            targetFolderPrefix = saved.defaultTargetPath,
            snackbarMessage = "Repository ${saved.fullName} terdaftar.",
          )
        }
        onSuccess()
      }.onFailure { err ->
        draftState.update {
          it.copy(
            isSavingRepo = false,
            repoFormError = err.message ?: "Gagal mendaftarkan repository.",
          )
        }
      }
    }
  }

  fun createNewGitHubRepo(
    repoName: String,
    description: String,
    isPrivate: Boolean,
    targetPath: String,
    onSuccess: () -> Unit,
  ) {
    viewModelScope.launch {
      draftState.update { it.copy(isSavingRepo = true, repoFormError = null) }
      val result = repository.createGitHubRepository(
        repoName = repoName,
        description = description,
        isPrivate = isPrivate,
        defaultTargetPath = targetPath,
      )
      result.onSuccess { created ->
        lastAppliedRepoId = created.id
        draftState.update {
          it.copy(
            isSavingRepo = false,
            repoFormError = null,
            selectedBranch = created.defaultBranch,
            targetFolderPrefix = created.defaultTargetPath,
            snackbarMessage = "Repository baru ${created.fullName} berhasil dibuat di GitHub!",
          )
        }
        onSuccess()
      }.onFailure { err ->
        draftState.update {
          it.copy(
            isSavingRepo = false,
            repoFormError = err.message ?: "Gagal membuat repository baru di GitHub.",
          )
        }
      }
    }
  }

  fun updateRegisteredRepo(
    repo: RegisteredRepoEntity,
    newBranch: String,
    newTargetPath: String,
    onSuccess: () -> Unit,
  ) {
    viewModelScope.launch {
      draftState.update { it.copy(isSavingRepo = true, repoFormError = null) }
      val updated = repo.copy(
        defaultBranch = newBranch.trim().ifBlank { "main" },
        defaultTargetPath = newTargetPath.trim(),
      )
      val result = repository.updateRegisteredRepo(updated)
      result.onSuccess {
        draftState.update { state ->
          val isCurrent = uiState.value.selectedRepo?.id == updated.id
          state.copy(
            isSavingRepo = false,
            repoFormError = null,
            selectedBranch = if (isCurrent) updated.defaultBranch else state.selectedBranch,
            targetFolderPrefix = if (isCurrent) updated.defaultTargetPath else state.targetFolderPrefix,
            snackbarMessage = "Pengaturan ${updated.fullName} diperbarui.",
          )
        }
        onSuccess()
      }.onFailure { err ->
        draftState.update {
          it.copy(
            isSavingRepo = false,
            repoFormError = err.message ?: "Gagal memperbarui repository.",
          )
        }
      }
    }
  }

  fun clearRepoFormError() {
    draftState.update { it.copy(repoFormError = null) }
  }

  fun deleteRegisteredRepo(repo: RegisteredRepoEntity) {
    viewModelScope.launch {
      repository.deleteRegisteredRepo(repo.id)
      draftState.update { it.copy(snackbarMessage = "${repo.fullName} dihapus dari daftar.") }
    }
  }

  fun loadRemoteAccountRepos() {
    viewModelScope.launch {
      draftState.update { it.copy(remoteReposState = RemoteReposUiState.Loading) }
      val result = repository.fetchAccountRepositories()
      result.onSuccess { list ->
        draftState.update { it.copy(remoteReposState = RemoteReposUiState.Loaded(list)) }
      }.onFailure { err ->
        draftState.update {
          it.copy(
            remoteReposState = RemoteReposUiState.Error(
              err.message ?: "Gagal memuat repository dari akun GitHub."
            )
          )
        }
      }
    }
  }

  fun importSelectedRemoteRepos(repos: List<GitHubRepoDto>, onDone: () -> Unit) {
    if (repos.isEmpty()) return
    viewModelScope.launch {
      val count = repository.importRemoteRepositories(repos)
      draftState.update {
        it.copy(snackbarMessage = "$count repository berhasil didaftarkan.")
      }
      onDone()
    }
  }

  fun loadRepoContents(repo: RegisteredRepoEntity, path: String = "") {
    viewModelScope.launch {
      draftState.update { it.copy(repoContentsState = RepoContentsUiState.Loading) }
      val cleanPath = runCatching { PathSanitizer.sanitizeRepoRelativePath(path) }.getOrDefault("")
      val result = repository.fetchRepoContents(
        owner = repo.owner,
        name = repo.name,
        path = cleanPath,
        branch = repo.defaultBranch,
      )
      result.onSuccess { items ->
        draftState.update {
          it.copy(
            repoContentsState = RepoContentsUiState.Loaded(
              repo = repo,
              currentPath = cleanPath,
              items = items,
            )
          )
        }
      }.onFailure { err ->
        draftState.update {
          it.copy(
            repoContentsState = RepoContentsUiState.Error(
              err.message ?: "Gagal memuat isi repository."
            )
          )
        }
      }
    }
  }

  fun clearHistory() {
    viewModelScope.launch {
      repository.clearUploadHistory()
      draftState.update { it.copy(snackbarMessage = "Riwayat unggahan dibersihkan.") }
    }
  }

  fun showSnackbar(message: String) {
    draftState.update { it.copy(snackbarMessage = message) }
  }

  fun consumeSnackbar() {
    draftState.update { it.copy(snackbarMessage = null) }
  }
}
