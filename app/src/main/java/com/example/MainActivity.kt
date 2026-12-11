package com.example

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.FolderCopy
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.local.RegisteredRepoEntity
import com.example.ui.AppTab
import com.example.ui.GitPushViewModel
import com.example.ui.components.CreateTextFileSheet
import com.example.ui.components.HowToUseDialog
import com.example.ui.components.ImportGitHubReposSheet
import com.example.ui.components.RegisterOrEditRepoSheet
import com.example.ui.components.RepoContentsBrowserSheet
import com.example.ui.components.RepoPickerSheet
import com.example.ui.components.TokenSetupSheet
import com.example.ui.components.UploadProgressDialog
import com.example.ui.screens.HistoryAndAccountScreen
import com.example.ui.screens.RepositoriesScreen
import com.example.ui.screens.UploadScreen
import com.example.ui.theme.GitPushTheme

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      GitPushTheme {
        GitPushApp()
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GitPushApp(viewModel: GitPushViewModel = viewModel()) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val snackbarHostState = remember { SnackbarHostState() }

  var showTokenSheet by remember { mutableStateOf(false) }
  var showRepoPickerSheet by remember { mutableStateOf(false) }
  var showRepoFormSheet by remember { mutableStateOf(false) }
  var editingRepo by remember { mutableStateOf<RegisteredRepoEntity?>(null) }
  var showImportReposSheet by remember { mutableStateOf(false) }
  var showCreateInlineFileSheet by remember { mutableStateOf(false) }
  var showRepoBrowserSheet by remember { mutableStateOf(false) }
  var showHelpDialog by remember { mutableStateOf(false) }

  val pickFilesLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenMultipleDocuments(),
    onResult = { uris -> viewModel.onFilesPicked(uris) },
  )

  val fallbackGetContentLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.StartActivityForResult(),
    onResult = { result ->
      if (result.resultCode == Activity.RESULT_OK) {
        val data = result.data
        val uris = mutableListOf<Uri>()
        data?.clipData?.let { clip ->
          for (i in 0 until clip.itemCount) {
            clip.getItemAt(i)?.uri?.let { uris.add(it) }
          }
        }
        if (uris.isEmpty()) {
          data?.data?.let { uris.add(it) }
        }
        viewModel.onFilesPicked(uris)
      }
    },
  )

  val pickFolderLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocumentTree(),
    onResult = { treeUri -> viewModel.onFolderPicked(treeUri) },
  )

  val pickZipLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument(),
    onResult = { zipUri -> viewModel.onZipPicked(zipUri) },
  )

  fun launchFilePicker() {
    runCatching {
      pickFilesLauncher.launch(arrayOf("*/*"))
    }.onFailure {
      runCatching {
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
          type = "*/*"
          addCategory(Intent.CATEGORY_OPENABLE)
          putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        fallbackGetContentLauncher.launch(Intent.createChooser(intent, "Pilih File"))
      }.onFailure {
        viewModel.showSnackbar("Pemilih file sistem tidak tersedia. Gunakan tombol Buat File Teks / Kode.")
      }
    }
  }

  fun launchZipPicker() {
    runCatching {
      pickZipLauncher.launch(
        arrayOf(
          "application/zip",
          "application/x-zip-compressed",
          "application/x-zip",
          "application/octet-stream",
          "*/*",
        )
      )
    }.onFailure {
      viewModel.showSnackbar("Pemilih arsip ZIP tidak tersedia di perangkat ini.")
    }
  }

  val context = LocalContext.current

  val notificationPermissionLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.RequestPermission(),
    onResult = { viewModel.startUpload() },
  )

  fun launchUploadWithNotificationCheck() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val granted = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.POST_NOTIFICATIONS,
      ) == PackageManager.PERMISSION_GRANTED
      if (!granted) {
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        return
      }
    }
    viewModel.startUpload()
  }

  fun launchFolderPicker() {
    runCatching {
      pickFolderLauncher.launch(null)
    }.onFailure {
      viewModel.showSnackbar("Pemilih folder sistem tidak tersedia di perangkat ini. Gunakan Pilih File, Ekstrak ZIP, atau Buat File Teks.")
    }
  }

  LaunchedEffect(uiState.snackbarMessage) {
    val msg = uiState.snackbarMessage
    if (!msg.isNullOrBlank()) {
      snackbarHostState.showSnackbar(msg)
      viewModel.consumeSnackbar()
    }
  }

  BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
    val useNavigationRail = maxWidth >= 600.dp

    Scaffold(
      modifier = Modifier.fillMaxSize(),
      contentWindowInsets = WindowInsets.safeDrawing,
      snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
      topBar = {
        TopAppBar(
          title = {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Text(
                text = "GitPush",
                style = MaterialTheme.typography.headlineMedium,
              )
            }
          },
          actions = {
            IconButton(
              onClick = { showHelpDialog = true },
              modifier = Modifier.testTag("help_guide_button"),
            ) {
              Icon(
                imageVector = Icons.Default.HelpOutline,
                contentDescription = "Panduan penggunaan",
              )
            }
            Surface(
              shape = RoundedCornerShape(20.dp),
              color = if (uiState.hasToken) {
                MaterialTheme.colorScheme.primaryContainer
              } else {
                MaterialTheme.colorScheme.surfaceVariant
              },
              modifier = Modifier
                .padding(end = 12.dp)
                .clickable { showTokenSheet = true }
                .testTag("top_bar_token_pill"),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                Surface(
                  shape = CircleShape,
                  color = if (uiState.hasToken) {
                    MaterialTheme.colorScheme.primary
                  } else {
                    MaterialTheme.colorScheme.outline
                  },
                  modifier = Modifier.size(8.dp),
                ) {}
                Text(
                  text = uiState.userProfile?.login?.let { "@$it" } ?: "Hubungkan",
                  style = MaterialTheme.typography.labelMedium,
                  color = if (uiState.hasToken) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                  } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                  },
                )
              }
            }
          },
          colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
          ),
        )
      },
      bottomBar = {
        if (!useNavigationRail) {
          NavigationBar {
            NavigationBarItem(
              selected = uiState.currentTab == AppTab.UPLOAD,
              onClick = { viewModel.switchTab(AppTab.UPLOAD) },
              icon = {
                BadgedBox(
                  badge = {
                    if (uiState.includedFileCount > 0) {
                      Badge { Text("${uiState.includedFileCount}") }
                    }
                  },
                ) {
                  Icon(
                    imageVector = if (uiState.currentTab == AppTab.UPLOAD) {
                      Icons.Filled.CloudUpload
                    } else {
                      Icons.Outlined.CloudUpload
                    },
                    contentDescription = "Unggah",
                  )
                }
              },
              label = { Text("Unggah") },
              modifier = Modifier.testTag("nav_upload_tab"),
            )
            NavigationBarItem(
              selected = uiState.currentTab == AppTab.REPOS,
              onClick = { viewModel.switchTab(AppTab.REPOS) },
              icon = {
                Icon(
                  imageVector = if (uiState.currentTab == AppTab.REPOS) {
                    Icons.Filled.FolderCopy
                  } else {
                    Icons.Outlined.FolderCopy
                  },
                  contentDescription = "Repository",
                )
              },
              label = { Text("Repository") },
              modifier = Modifier.testTag("nav_repos_tab"),
            )
            NavigationBarItem(
              selected = uiState.currentTab == AppTab.HISTORY,
              onClick = { viewModel.switchTab(AppTab.HISTORY) },
              icon = {
                Icon(
                  imageVector = if (uiState.currentTab == AppTab.HISTORY) {
                    Icons.Filled.History
                  } else {
                    Icons.Outlined.History
                  },
                  contentDescription = "Riwayat",
                )
              },
              label = { Text("Riwayat") },
              modifier = Modifier.testTag("nav_history_tab"),
            )
          }
        }
      },
    ) { innerPadding ->
      Row(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding),
      ) {
        if (useNavigationRail) {
          NavigationRail(modifier = Modifier.fillMaxHeight()) {
            NavigationRailItem(
              selected = uiState.currentTab == AppTab.UPLOAD,
              onClick = { viewModel.switchTab(AppTab.UPLOAD) },
              icon = {
                BadgedBox(
                  badge = {
                    if (uiState.includedFileCount > 0) {
                      Badge { Text("${uiState.includedFileCount}") }
                    }
                  },
                ) {
                  Icon(
                    imageVector = if (uiState.currentTab == AppTab.UPLOAD) {
                      Icons.Filled.CloudUpload
                    } else {
                      Icons.Outlined.CloudUpload
                    },
                    contentDescription = "Unggah",
                  )
                }
              },
              label = { Text("Unggah") },
            )
            NavigationRailItem(
              selected = uiState.currentTab == AppTab.REPOS,
              onClick = { viewModel.switchTab(AppTab.REPOS) },
              icon = {
                Icon(
                  imageVector = if (uiState.currentTab == AppTab.REPOS) {
                    Icons.Filled.FolderCopy
                  } else {
                    Icons.Outlined.FolderCopy
                  },
                  contentDescription = "Repository",
                )
              },
              label = { Text("Repository") },
            )
            NavigationRailItem(
              selected = uiState.currentTab == AppTab.HISTORY,
              onClick = { viewModel.switchTab(AppTab.HISTORY) },
              icon = {
                Icon(
                  imageVector = if (uiState.currentTab == AppTab.HISTORY) {
                    Icons.Filled.History
                  } else {
                    Icons.Outlined.History
                  },
                  contentDescription = "Riwayat",
                )
              },
              label = { Text("Riwayat") },
            )
          }
        }

        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
          when (uiState.currentTab) {
            AppTab.UPLOAD -> UploadScreen(
              uiState = uiState,
              onOpenTokenSheet = { showTokenSheet = true },
              onOpenRepoPicker = { showRepoPickerSheet = true },
              onOpenAddRepo = {
                editingRepo = null
                viewModel.clearRepoFormError()
                showRepoFormSheet = true
              },
              onSelectBranch = viewModel::updateSelectedBranch,
              onRefreshBranches = viewModel::refreshBranchesForRepo,
              onPickFiles = ::launchFilePicker,
              onPickFolder = ::launchFolderPicker,
              onPickZip = ::launchZipPicker,
              onCreateInlineFile = { showCreateInlineFileSheet = true },
              onTargetFolderChange = viewModel::updateTargetFolderPrefix,
              onCommitMessageChange = viewModel::updateCommitMessage,
              onToggleSkipHidden = viewModel::toggleSkipHiddenFiles,
              onToggleIncludeSourceFolderName = viewModel::toggleIncludeSourceFolderName,
              onToggleFileIncluded = viewModel::toggleFileIncluded,
              onRemoveStagedFile = viewModel::removeStagedFile,
              onClearStagedFiles = viewModel::clearStagedFiles,
              onShowMessage = viewModel::showSnackbar,
              onStartUpload = ::launchUploadWithNotificationCheck,
            )

            AppTab.REPOS -> RepositoriesScreen(
              uiState = uiState,
              onNavigateBackToUpload = { viewModel.switchTab(AppTab.UPLOAD) },
              onSelectForUpload = { repo -> viewModel.selectRepo(repo, switchToUpload = true) },
              onBrowseRepo = { repo ->
                viewModel.loadRepoContents(repo, "")
                showRepoBrowserSheet = true
              },
              onOpenAddRepo = {
                editingRepo = null
                viewModel.clearRepoFormError()
                showRepoFormSheet = true
              },
              onOpenImportRepos = {
                if (!uiState.hasToken) {
                  showTokenSheet = true
                } else {
                  viewModel.loadRemoteAccountRepos()
                  showImportReposSheet = true
                }
              },
              onEditRepo = { repo ->
                editingRepo = repo
                viewModel.clearRepoFormError()
                showRepoFormSheet = true
              },
              onDeleteRepo = viewModel::deleteRegisteredRepo,
            )

            AppTab.HISTORY -> HistoryAndAccountScreen(
              uiState = uiState,
              onNavigateBackToUpload = { viewModel.switchTab(AppTab.UPLOAD) },
              onOpenTokenSheet = { showTokenSheet = true },
              onDisconnectToken = viewModel::disconnectToken,
              onClearHistory = viewModel::clearHistory,
            )
          }
        }
      }
    }
  }

  if (showTokenSheet) {
    TokenSetupSheet(
      isVerifying = uiState.isVerifyingToken,
      errorMessage = uiState.tokenError,
      onDismiss = {
        viewModel.clearTokenError()
        showTokenSheet = false
      },
      onClearError = viewModel::clearTokenError,
      onVerifyAndSave = { token ->
        viewModel.verifyAndSaveToken(token) {
          showTokenSheet = false
        }
      },
    )
  }

  if (showRepoPickerSheet) {
    RepoPickerSheet(
      repos = uiState.registeredRepos,
      selectedRepoId = uiState.selectedRepo?.id,
      onSelectRepo = { repo -> viewModel.selectRepo(repo) },
      onAddNewRepo = {
        editingRepo = null
        viewModel.clearRepoFormError()
        showRepoFormSheet = true
      },
      onDismiss = { showRepoPickerSheet = false },
    )
  }

  if (showRepoFormSheet) {
    RegisterOrEditRepoSheet(
      editingRepo = editingRepo,
      hasToken = uiState.hasToken,
      isSaving = uiState.isSavingRepo,
      errorMessage = uiState.repoFormError,
      onDismiss = {
        viewModel.clearRepoFormError()
        showRepoFormSheet = false
      },
      onClearError = viewModel::clearRepoFormError,
      onRegisterNew = { input, branch, targetPath, verifyRemote ->
        viewModel.registerManualRepo(input, branch, targetPath, verifyRemote) {
          showRepoFormSheet = false
        }
      },
      onCreateNewRepo = { repoName, description, isPrivate, targetPath ->
        viewModel.createNewGitHubRepo(repoName, description, isPrivate, targetPath) {
          showRepoFormSheet = false
        }
      },
      onUpdateExisting = { repo, branch, targetPath ->
        viewModel.updateRegisteredRepo(repo, branch, targetPath) {
          showRepoFormSheet = false
        }
      },
    )
  }

  if (showImportReposSheet) {
    ImportGitHubReposSheet(
      remoteState = uiState.remoteReposState,
      alreadyRegisteredFullNames = uiState.registeredRepos.map { it.fullName.lowercase() }.toSet(),
      onRetry = viewModel::loadRemoteAccountRepos,
      onImport = { selected ->
        viewModel.importSelectedRemoteRepos(selected) {
          showImportReposSheet = false
        }
      },
      onDismiss = { showImportReposSheet = false },
    )
  }

  if (showCreateInlineFileSheet) {
    CreateTextFileSheet(
      onAddFile = { name, content -> viewModel.addInlineTextFile(name, content) },
      onDismiss = { showCreateInlineFileSheet = false },
    )
  }

  if (showRepoBrowserSheet) {
    RepoContentsBrowserSheet(
      state = uiState.repoContentsState,
      onNavigateFolder = { repo, path -> viewModel.loadRepoContents(repo, path) },
      onUploadToFolder = { repo, folderPath -> viewModel.selectRepoWithFolder(repo, folderPath) },
      onDismiss = { showRepoBrowserSheet = false },
    )
  }

  if (showHelpDialog) {
    HowToUseDialog(onDismiss = { showHelpDialog = false })
  }

  UploadProgressDialog(
    state = uiState.uploadProgress,
    onCancelUpload = viewModel::cancelUpload,
    onDismiss = viewModel::dismissUploadProgress,
  )
}
