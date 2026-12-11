package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ClearAll
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.files.PathSanitizer
import com.example.data.files.StagedFileItem
import com.example.data.local.RegisteredRepoEntity
import com.example.ui.GitPushUiState
import com.example.ui.UploadProgressState
import com.example.ui.components.RepoVisibilityBadge
import com.example.ui.theme.MonoCodeStyle

@Composable
fun UploadScreen(
  uiState: GitPushUiState,
  onOpenTokenSheet: () -> Unit,
  onOpenRepoPicker: () -> Unit,
  onOpenAddRepo: () -> Unit,
  onSelectBranch: (String) -> Unit,
  onRefreshBranches: (RegisteredRepoEntity) -> Unit,
  onPickFiles: () -> Unit,
  onPickFolder: () -> Unit,
  onPickZip: () -> Unit,
  onCreateInlineFile: () -> Unit,
  onTargetFolderChange: (String) -> Unit,
  onCommitMessageChange: (String) -> Unit,
  onToggleSkipHidden: (Boolean) -> Unit,
  onToggleIncludeSourceFolderName: (Boolean) -> Unit,
  onToggleFileIncluded: (String) -> Unit,
  onRemoveStagedFile: (String) -> Unit,
  onClearStagedFiles: () -> Unit,
  onShowMessage: (String) -> Unit,
  onStartUpload: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Box(
    modifier = modifier.fillMaxSize(),
    contentAlignment = Alignment.TopCenter,
  ) {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .widthIn(max = 680.dp),
    ) {
      LazyColumn(
        modifier = Modifier
          .weight(1f)
          .fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
      // 1. 3-Step Quick Status Strip so user always knows what's ready
      item {
        WorkflowStepStrip(
          hasToken = uiState.hasToken,
          hasRepo = uiState.selectedRepo != null,
          hasFiles = uiState.includedFileCount > 0,
          onTapToken = onOpenTokenSheet,
          onTapRepo = {
            if (uiState.registeredRepos.isNotEmpty()) onOpenRepoPicker() else onOpenAddRepo()
          },
          onTapPickFiles = onPickFiles,
        )
      }

      // 2. Token Warning Banner if disconnected
      if (!uiState.hasToken) {
        item {
          Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.secondaryContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)),
            modifier = Modifier
              .fillMaxWidth()
              .clickable(onClick = onOpenTokenSheet)
              .testTag("connect_token_banner"),
          ) {
            Row(
              modifier = Modifier.padding(14.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(40.dp),
              ) {
                Box(contentAlignment = Alignment.Center) {
                  Icon(
                    imageVector = Icons.Default.Key,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondary,
                    modifier = Modifier.size(20.dp),
                  )
                }
              }
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = "Hubungkan Token GitHub",
                  style = MaterialTheme.typography.titleSmall,
                  color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Text(
                  text = "Langkah 1: masukkan token agar bisa mengunggah file.",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                )
              }
              FilledTonalButton(
                onClick = onOpenTokenSheet,
                modifier = Modifier.testTag("banner_connect_token_button"),
              ) {
                Text("Atur")
              }
            }
          }
        }
      }

      // 3. Active Target Repository Card
      item {
        ActiveRepositoryCard(
          selectedRepo = uiState.selectedRepo,
          selectedBranch = uiState.selectedBranch,
          availableBranches = uiState.availableBranches,
          isLoadingBranches = uiState.isLoadingBranches,
          hasAnyRepos = uiState.registeredRepos.isNotEmpty(),
          onOpenRepoPicker = onOpenRepoPicker,
          onOpenAddRepo = onOpenAddRepo,
          onSelectBranch = onSelectBranch,
          onRefreshBranches = onRefreshBranches,
        )
      }

      // 4. Scanning indicator
      if (uiState.isScanningFiles) {
        item {
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(
              modifier = Modifier.padding(14.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Text(
                text = "Memindai / mengekstrak file & folder...",
                style = MaterialTheme.typography.titleSmall,
              )
              LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
          }
        }
      }

      // 5. Empty Staging Area OR Staged Files Workspace
      if (uiState.stagedFiles.isEmpty()) {
        item {
          EmptyStagingHeroCard(
            skipHiddenFiles = uiState.skipHiddenFiles,
            includeSourceFolderName = uiState.includeSourceFolderName,
            onToggleSkipHidden = onToggleSkipHidden,
            onToggleIncludeSourceFolderName = onToggleIncludeSourceFolderName,
            onPickFiles = onPickFiles,
            onPickFolder = onPickFolder,
            onPickZip = onPickZip,
            onCreateInlineFile = onCreateInlineFile,
          )
        }
      } else {
        item {
          CommitConfigurationCard(
            repoFullName = uiState.selectedRepo?.fullName,
            targetFolderPrefix = uiState.targetFolderPrefix,
            commitMessage = uiState.commitMessage,
            includedFileCount = uiState.includedFileCount,
            includedTotalBytes = uiState.includedTotalBytes,
            hasPickedFolders = uiState.hasPickedFolders,
            includeSourceFolderName = uiState.includeSourceFolderName,
            onTargetFolderChange = onTargetFolderChange,
            onCommitMessageChange = onCommitMessageChange,
            onToggleIncludeSourceFolderName = onToggleIncludeSourceFolderName,
            onPickMoreFiles = onPickFiles,
            onPickMoreFolder = onPickFolder,
            onPickMoreZip = onPickZip,
            onCreateInlineFile = onCreateInlineFile,
            onClearAll = onClearStagedFiles,
          )
        }

        item {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "Daftar File Siap Unggah (${uiState.includedFileCount}/${uiState.stagedFiles.size})",
              style = MaterialTheme.typography.titleSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
              text = PathSanitizer.formatByteSize(uiState.includedTotalBytes),
              style = MonoCodeStyle,
              color = MaterialTheme.colorScheme.primary,
            )
          }
        }

        items(uiState.stagedFiles, key = { it.id }) { item ->
          StagedFileRow(
            item = item,
            targetFolderPrefix = uiState.targetFolderPrefix,
            includeSourceFolderName = uiState.includeSourceFolderName,
            onToggleInclude = { onToggleFileIncluded(item.id) },
            onRemove = { onRemoveStagedFile(item.id) },
          )
        }
      }
      }

      if (uiState.stagedFiles.isNotEmpty()) {
        val isUploading = uiState.uploadProgress is UploadProgressState.Running

        Surface(
          color = MaterialTheme.colorScheme.surface,
          tonalElevation = 3.dp,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Button(
              onClick = {
                when {
                  !uiState.hasToken -> {
                    onShowMessage("Hubungkan Token GitHub terlebih dahulu.")
                    onOpenTokenSheet()
                  }
                  uiState.selectedRepo == null -> {
                    onShowMessage("Pilih atau daftarkan repository tujuan dahulu.")
                    if (uiState.registeredRepos.isNotEmpty()) onOpenRepoPicker() else onOpenAddRepo()
                  }
                  uiState.includedFileCount == 0 -> {
                    onShowMessage("Centang minimal 1 file untuk diunggah.")
                  }
                  else -> onStartUpload()
                }
              },
              enabled = !isUploading,
              shape = RoundedCornerShape(14.dp),
              colors = ButtonDefaults.buttonColors(
                containerColor = if (uiState.hasToken && uiState.selectedRepo != null && uiState.includedFileCount > 0) {
                  MaterialTheme.colorScheme.primary
                } else {
                  MaterialTheme.colorScheme.secondary
                },
                contentColor = MaterialTheme.colorScheme.onPrimary,
              ),
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .height(54.dp)
                .testTag("push_to_github_button"),
            ) {
              Icon(
                imageVector = Icons.Default.CloudUpload,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
              )
              Spacer(modifier = Modifier.width(10.dp))
              Text(
                text = when {
                  isUploading -> "Sedang Mengunggah..."
                  !uiState.hasToken -> "Hubungkan Token untuk Mengunggah"
                  uiState.selectedRepo == null -> "Pilih Repository Tujuan Dahulu"
                  uiState.includedFileCount == 0 -> "Centang Minimal 1 File"
                  else -> "Unggah ke GitHub (${uiState.includedFileCount} file • ${PathSanitizer.formatByteSize(uiState.includedTotalBytes)})"
                },
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun WorkflowStepStrip(
  hasToken: Boolean,
  hasRepo: Boolean,
  hasFiles: Boolean,
  onTapToken: () -> Unit,
  onTapRepo: () -> Unit,
  onTapPickFiles: () -> Unit,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    StepStatusChip(
      label = "1. Token",
      done = hasToken,
      onClick = onTapToken,
      modifier = Modifier.weight(1f),
    )
    StepStatusChip(
      label = "2. Repo",
      done = hasRepo,
      onClick = onTapRepo,
      modifier = Modifier.weight(1f),
    )
    StepStatusChip(
      label = "3. File",
      done = hasFiles,
      onClick = onTapPickFiles,
      modifier = Modifier.weight(1f),
    )
  }
}

@Composable
private fun StepStatusChip(
  label: String,
  done: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = RoundedCornerShape(12.dp),
    color = if (done) {
      MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
    } else {
      MaterialTheme.colorScheme.surface
    },
    border = BorderStroke(
      1.dp,
      if (done) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant,
    ),
    modifier = modifier
      .height(40.dp)
      .clip(RoundedCornerShape(12.dp))
      .clickable(onClick = onClick),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.Center,
    ) {
      Icon(
        imageVector = if (done) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
        contentDescription = null,
        tint = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(16.dp),
      )
      Spacer(modifier = Modifier.width(6.dp))
      Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = if (done) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
private fun ActiveRepositoryCard(
  selectedRepo: RegisteredRepoEntity?,
  selectedBranch: String,
  availableBranches: List<String>,
  isLoadingBranches: Boolean,
  hasAnyRepos: Boolean,
  onOpenRepoPicker: () -> Unit,
  onOpenAddRepo: () -> Unit,
  onSelectBranch: (String) -> Unit,
  onRefreshBranches: (RegisteredRepoEntity) -> Unit,
) {
  var branchMenuExpanded by remember { mutableStateOf(false) }

  Card(
    shape = RoundedCornerShape(20.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "REPOSITORY TUJUAN",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (selectedRepo != null) {
          RepoVisibilityBadge(isPrivate = selectedRepo.isPrivate)
        }
      }

      if (selectedRepo == null) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Icon(
            imageVector = Icons.Default.WarningAmber,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.secondary,
          )
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "Belum ada repository aktif",
              style = MaterialTheme.typography.titleMedium,
            )
            Text(
              text = "Daftarkan atau pilih repository GitHub untuk mulai mengunggah.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          if (hasAnyRepos) {
            OutlinedButton(
              onClick = onOpenRepoPicker,
              modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .testTag("choose_repo_empty_button"),
            ) {
              Text("Pilih Terdaftar")
            }
          }
          Button(
            onClick = onOpenAddRepo,
            modifier = Modifier
              .weight(1f)
              .height(48.dp)
              .testTag("register_repo_quick_button"),
          ) {
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Daftar Repo")
          }
        }
      } else {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onOpenRepoPicker)
            .padding(vertical = 4.dp)
            .testTag("active_repo_selector"),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = selectedRepo.fullName,
              style = MaterialTheme.typography.titleLarge,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            if (selectedRepo.description.isNotBlank()) {
              Text(
                text = selectedRepo.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
          FilledTonalButton(
            onClick = onOpenRepoPicker,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            modifier = Modifier.testTag("switch_repo_button"),
          ) {
            Icon(Icons.Default.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("Ganti")
          }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              imageVector = Icons.Default.AccountTree,
              contentDescription = "Branch",
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(18.dp),
            )
            Text(
              text = "Branch:",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Box {
              Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                  .clickable {
                    if (availableBranches.isEmpty() && !isLoadingBranches) {
                      onRefreshBranches(selectedRepo)
                    }
                    branchMenuExpanded = true
                  }
                  .testTag("branch_dropdown_button"),
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                  Text(
                    text = selectedBranch,
                    style = MonoCodeStyle,
                    fontWeight = FontWeight.Medium,
                  )
                  if (isLoadingBranches) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                  } else {
                    Icon(
                      imageVector = Icons.Default.ArrowDropDown,
                      contentDescription = "Pilih branch",
                      modifier = Modifier.size(18.dp),
                    )
                  }
                }
              }

              DropdownMenu(
                expanded = branchMenuExpanded,
                onDismissRequest = { branchMenuExpanded = false },
              ) {
                val branches = remember(availableBranches, selectedBranch, selectedRepo) {
                  (listOf(selectedRepo.defaultBranch, selectedBranch) + availableBranches)
                    .filter { it.isNotBlank() }
                    .distinct()
                }
                branches.forEach { branchName ->
                  DropdownMenuItem(
                    text = { Text(branchName, style = MonoCodeStyle) },
                    onClick = {
                      onSelectBranch(branchName)
                      branchMenuExpanded = false
                    },
                  )
                }
              }
            }
          }

          TextButton(
            onClick = onOpenAddRepo,
            modifier = Modifier.testTag("add_another_repo_button"),
          ) {
            Text("+ Repo Lain")
          }
        }
      }
    }
  }
}

@Composable
private fun EmptyStagingHeroCard(
  skipHiddenFiles: Boolean,
  includeSourceFolderName: Boolean,
  onToggleSkipHidden: (Boolean) -> Unit,
  onToggleIncludeSourceFolderName: (Boolean) -> Unit,
  onPickFiles: () -> Unit,
  onPickFolder: () -> Unit,
  onPickZip: () -> Unit,
  onCreateInlineFile: () -> Unit,
) {
  Card(
    shape = RoundedCornerShape(22.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(
      modifier = Modifier.padding(18.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Image(
        painter = painterResource(id = R.drawable.img_upload_hero),
        contentDescription = "Ilustrasi unggah file dan folder ke GitHub",
        contentScale = ContentScale.Crop,
        modifier = Modifier
          .fillMaxWidth()
          .height(160.dp)
          .clip(RoundedCornerShape(16.dp)),
      )

      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Text(
          text = "Pilih File, Folder, atau Arsip ZIP",
          style = MaterialTheme.typography.titleLarge,
        )
        Text(
          text = "Seperti unggah dari komputer: folder atau file .zip akan otomatis diekstrak isinya agar siap diunggah langsung ke root atau folder tujuan repository.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        OutlinedButton(
          onClick = onPickFiles,
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier
            .weight(1f)
            .height(54.dp)
            .testTag("pick_files_button"),
        ) {
          Icon(Icons.Default.NoteAdd, contentDescription = null, modifier = Modifier.size(20.dp))
          Spacer(modifier = Modifier.width(8.dp))
          Text("Pilih File")
        }
        Button(
          onClick = onPickFolder,
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier
            .weight(1f)
            .height(54.dp)
            .testTag("pick_folder_button"),
        ) {
          Icon(Icons.Default.CreateNewFolder, contentDescription = null, modifier = Modifier.size(20.dp))
          Spacer(modifier = Modifier.width(8.dp))
          Text("Pilih Folder")
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        FilledTonalButton(
          onClick = onPickZip,
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier
            .weight(1f)
            .height(50.dp)
            .testTag("pick_zip_button"),
        ) {
          Icon(Icons.Default.FolderZip, contentDescription = null, modifier = Modifier.size(20.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text("Ekstrak ZIP", maxLines = 1)
        }
        FilledTonalButton(
          onClick = onCreateInlineFile,
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier
            .weight(1f)
            .height(50.dp)
            .testTag("create_inline_file_button"),
        ) {
          Icon(Icons.Default.EditNote, contentDescription = null, modifier = Modifier.size(20.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text("File Teks", maxLines = 1)
        }
      }

      Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.fillMaxWidth()) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "Lewati file tersembunyi",
                style = MaterialTheme.typography.titleSmall,
              )
              Text(
                text = "Abaikan .git, .DS_Store, Thumbs.db",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = skipHiddenFiles,
              onCheckedChange = onToggleSkipHidden,
              modifier = Modifier.testTag("skip_hidden_files_switch"),
            )
          }
          HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "Sertakan nama folder terpilih",
                style = MaterialTheme.typography.titleSmall,
              )
              Text(
                text = if (includeSourceFolderName) {
                  "Aktif: folder induk yang dipilih ikut dibuat di repo"
                } else {
                  "Nonaktif (mode komputer): hanya isi & subfolder di dalamnya"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = includeSourceFolderName,
              onCheckedChange = onToggleIncludeSourceFolderName,
              modifier = Modifier.testTag("include_source_folder_switch"),
            )
          }
        }
      }
    }
  }
}

@Composable
private fun CommitConfigurationCard(
  repoFullName: String?,
  targetFolderPrefix: String,
  commitMessage: String,
  includedFileCount: Int,
  includedTotalBytes: Long,
  hasPickedFolders: Boolean,
  includeSourceFolderName: Boolean,
  onTargetFolderChange: (String) -> Unit,
  onCommitMessageChange: (String) -> Unit,
  onToggleIncludeSourceFolderName: (Boolean) -> Unit,
  onPickMoreFiles: () -> Unit,
  onPickMoreFolder: () -> Unit,
  onPickMoreZip: () -> Unit,
  onCreateInlineFile: () -> Unit,
  onClearAll: () -> Unit,
) {
  val normalizedPrefix = remember(targetFolderPrefix) {
    runCatching { PathSanitizer.sanitizeRepoRelativePath(targetFolderPrefix) }.getOrDefault("")
  }
  val destinationPreview = remember(repoFullName, normalizedPrefix) {
    val repoPart = repoFullName ?: "repository"
    if (normalizedPrefix.isEmpty()) "$repoPart/ (root repository)" else "$repoPart/$normalizedPrefix/"
  }

  Card(
    shape = RoundedCornerShape(20.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column {
          Text(
            text = "Pengaturan Commit",
            style = MaterialTheme.typography.titleMedium,
          )
          Text(
            text = "$includedFileCount file dipilih • ${PathSanitizer.formatByteSize(includedTotalBytes)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        TextButton(
          onClick = onClearAll,
          colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
          modifier = Modifier.testTag("clear_staged_files_button"),
        ) {
          Icon(Icons.Default.ClearAll, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.width(4.dp))
          Text("Kosongkan")
        }
      }

      Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          FilledTonalButton(
            onClick = onPickMoreFiles,
            contentPadding = PaddingValues(horizontal = 10.dp),
            modifier = Modifier
              .weight(1f)
              .height(46.dp)
              .testTag("add_more_files_button"),
          ) {
            Icon(Icons.Default.NoteAdd, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("+ File", maxLines = 1)
          }
          FilledTonalButton(
            onClick = onPickMoreFolder,
            contentPadding = PaddingValues(horizontal = 10.dp),
            modifier = Modifier
              .weight(1f)
              .height(46.dp)
              .testTag("add_more_folder_button"),
          ) {
            Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("+ Folder", maxLines = 1)
          }
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          FilledTonalButton(
            onClick = onPickMoreZip,
            contentPadding = PaddingValues(horizontal = 10.dp),
            modifier = Modifier
              .weight(1f)
              .height(46.dp)
              .testTag("add_more_zip_button"),
          ) {
            Icon(Icons.Default.FolderZip, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("+ Ekstrak ZIP", maxLines = 1)
          }
          FilledTonalButton(
            onClick = onCreateInlineFile,
            contentPadding = PaddingValues(horizontal = 10.dp),
            modifier = Modifier
              .weight(1f)
              .height(46.dp)
              .testTag("add_more_inline_file_button"),
          ) {
            Icon(Icons.Default.EditNote, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("+ File Teks", maxLines = 1)
          }
        }
      }

      OutlinedTextField(
        value = targetFolderPrefix,
        onValueChange = onTargetFolderChange,
        label = { Text("Buat / Pilih Folder di Repository (opsional)") },
        placeholder = { Text("contoh: docs/uploads (kosong = root repo)") },
        supportingText = {
          Text(
            text = "Tujuan: $destinationPreview",
            style = MonoCodeStyle,
          )
        },
        singleLine = true,
        modifier = Modifier
          .fillMaxWidth()
          .testTag("target_folder_prefix_input"),
      )

      if (hasPickedFolders) {
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = MaterialTheme.colorScheme.surfaceVariant,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "Sertakan nama folder terpilih",
                style = MaterialTheme.typography.titleSmall,
              )
              Text(
                text = if (includeSourceFolderName) {
                  "Nama folder sumber ikut masuk ke path repository"
                } else {
                  "Mode komputer: hanya isi & subfolder yang diunggah"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = includeSourceFolderName,
              onCheckedChange = onToggleIncludeSourceFolderName,
              modifier = Modifier.testTag("staged_include_source_folder_switch"),
            )
          }
        }
      }

      OutlinedTextField(
        value = commitMessage,
        onValueChange = onCommitMessageChange,
        label = { Text("Pesan Commit") },
        placeholder = { Text("Otomatis jika dikosongkan") },
        minLines = 1,
        maxLines = 3,
        modifier = Modifier
          .fillMaxWidth()
          .testTag("commit_message_input"),
      )
    }
  }
}

@Composable
private fun StagedFileRow(
  item: StagedFileItem,
  targetFolderPrefix: String,
  includeSourceFolderName: Boolean,
  onToggleInclude: () -> Unit,
  onRemove: () -> Unit,
) {
  val previewPath = remember(targetFolderPrefix, item.relativePath, item.sourceFolderName, includeSourceFolderName) {
    runCatching {
      val effective = item.effectiveRelativePath(includeSourceFolderName)
      PathSanitizer.buildTargetRepoPath(targetFolderPrefix, effective)
    }.getOrElse { item.relativePath }
  }

  Surface(
    shape = RoundedCornerShape(14.dp),
    color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(
      1.dp,
      if (item.isIncluded) MaterialTheme.colorScheme.outlineVariant else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
    ),
    modifier = Modifier
      .fillMaxWidth()
      .clickable(onClick = onToggleInclude),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Checkbox(
        checked = item.isIncluded,
        onCheckedChange = { onToggleInclude() },
      )
      Icon(
        imageVector = if (item.fromFolder) Icons.Default.Description else Icons.AutoMirrored.Filled.InsertDriveFile,
        contentDescription = null,
        tint = if (item.isIncluded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(20.dp),
      )
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = previewPath,
          style = MonoCodeStyle,
          color = if (item.isIncluded) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = PathSanitizer.formatByteSize(item.sizeBytes),
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      IconButton(
        onClick = onRemove,
        modifier = Modifier.size(48.dp),
      ) {
        Icon(
          imageVector = Icons.Default.DeleteOutline,
          contentDescription = "Hapus file dari antrean",
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}
