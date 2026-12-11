package com.example.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.files.PathSanitizer
import com.example.data.local.RegisteredRepoEntity
import com.example.data.remote.GitHubRepoDto
import com.example.ui.RemoteReposUiState
import com.example.ui.RepoContentsUiState
import com.example.ui.UploadProgressState
import com.example.ui.theme.MonoCodeStyle

fun openSafeExternalUrl(context: Context, rawUrl: String) {
  val uri = runCatching { Uri.parse(rawUrl) }.getOrNull() ?: return
  if (uri.scheme.equals("https", ignoreCase = true) || uri.scheme.equals("http", ignoreCase = true)) {
    runCatching {
      context.startActivity(Intent(Intent.ACTION_VIEW, uri))
    }
  }
}

@Composable
fun RepoVisibilityBadge(isPrivate: Boolean, modifier: Modifier = Modifier) {
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(8.dp),
    color = if (isPrivate) {
      MaterialTheme.colorScheme.secondaryContainer
    } else {
      MaterialTheme.colorScheme.surfaceVariant
    },
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      Icon(
        imageVector = if (isPrivate) Icons.Default.Lock else Icons.Default.Public,
        contentDescription = if (isPrivate) "Private repository" else "Public repository",
        modifier = Modifier.size(12.dp),
        tint = if (isPrivate) {
          MaterialTheme.colorScheme.onSecondaryContainer
        } else {
          MaterialTheme.colorScheme.onSurfaceVariant
        },
      )
      Text(
        text = if (isPrivate) "Privat" else "Publik",
        style = MaterialTheme.typography.labelSmall,
        color = if (isPrivate) {
          MaterialTheme.colorScheme.onSecondaryContainer
        } else {
          MaterialTheme.colorScheme.onSurfaceVariant
        },
      )
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TokenSetupSheet(
  isVerifying: Boolean,
  errorMessage: String?,
  onDismiss: () -> Unit,
  onClearError: () -> Unit,
  onVerifyAndSave: (String) -> Unit,
) {
  val context = LocalContext.current
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  var tokenText by remember { mutableStateOf("") }
  var showToken by remember { mutableStateOf(false) }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .navigationBarsPadding()
        .padding(horizontal = 24.dp)
        .padding(bottom = 24.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = MaterialTheme.colorScheme.primaryContainer,
          modifier = Modifier.size(44.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = Icons.Default.Key,
              contentDescription = "Token GitHub",
              tint = MaterialTheme.colorScheme.onPrimaryContainer,
            )
          }
        }
        Column {
          Text(
            text = "Hubungkan Token GitHub",
            style = MaterialTheme.typography.titleLarge,
          )
          Text(
            text = "Disimpan terenkripsi di perangkat Anda",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(14.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Text(
            text = "Izin Token yang Diperlukan (Disarankan Classic Token):",
            style = MaterialTheme.typography.labelLarge,
          )
          Text(
            text = "• Classic Token (ghp_...): centang kotak 'repo' agar bisa buat repo & unggah ke semua repo.\n• Fine-grained Token (github_pat_...): pilih repository & aktifkan Contents (Read & write) + Administration (Read & write).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          TextButton(
            onClick = {
              openSafeExternalUrl(
                context,
                "https://github.com/settings/tokens/new?scopes=repo&description=GitPush%20Android",
              )
            },
            modifier = Modifier.testTag("open_github_token_page_button"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Filled.OpenInNew,
              contentDescription = null,
              modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text("Buat Token di GitHub")
          }
        }
      }

      OutlinedTextField(
        value = tokenText,
        onValueChange = {
          tokenText = it
          if (errorMessage != null) onClearError()
        },
        label = { Text("Personal Access Token (ghp_... / github_pat_...)") },
        singleLine = true,
        visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
          IconButton(onClick = { showToken = !showToken }) {
            Icon(
              imageVector = if (showToken) Icons.Default.VisibilityOff else Icons.Default.Visibility,
              contentDescription = if (showToken) "Sembunyikan token" else "Tampilkan token",
            )
          }
        },
        isError = errorMessage != null,
        modifier = Modifier
          .fillMaxWidth()
          .testTag("github_token_input"),
      )

      if (errorMessage != null) {
        Text(
          text = errorMessage,
          color = MaterialTheme.colorScheme.error,
          style = MaterialTheme.typography.bodySmall,
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        OutlinedButton(
          onClick = onDismiss,
          modifier = Modifier
            .weight(1f)
            .height(48.dp)
            .testTag("cancel_token_button"),
        ) {
          Text("Batal")
        }
        Button(
          onClick = { onVerifyAndSave(tokenText) },
          enabled = !isVerifying && tokenText.isNotBlank(),
          modifier = Modifier
            .weight(1f)
            .height(48.dp)
            .testTag("save_token_button"),
        ) {
          if (isVerifying) {
            CircularProgressIndicator(
              modifier = Modifier.size(18.dp),
              strokeWidth = 2.dp,
              color = MaterialTheme.colorScheme.onPrimary,
            )
          } else {
            Text("Verifikasi & Simpan")
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RegisterOrEditRepoSheet(
  editingRepo: RegisteredRepoEntity?,
  hasToken: Boolean,
  isSaving: Boolean,
  errorMessage: String?,
  onDismiss: () -> Unit,
  onClearError: () -> Unit,
  onRegisterNew: (repoInput: String, branch: String, targetPath: String, verifyRemote: Boolean) -> Unit,
  onCreateNewRepo: (repoName: String, description: String, isPrivate: Boolean, targetPath: String) -> Unit,
  onUpdateExisting: (repo: RegisteredRepoEntity, branch: String, targetPath: String) -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  var isCreateMode by remember(editingRepo, hasToken) { mutableStateOf(editingRepo == null && hasToken) }
  var repoInput by remember(editingRepo) { mutableStateOf(editingRepo?.fullName.orEmpty()) }
  var newRepoName by remember(editingRepo) { mutableStateOf("") }
  var newRepoDescription by remember(editingRepo) { mutableStateOf("") }
  var newRepoPrivate by remember(editingRepo) { mutableStateOf(false) }
  var branchInput by remember(editingRepo) { mutableStateOf(editingRepo?.defaultBranch ?: "main") }
  var targetPathInput by remember(editingRepo) { mutableStateOf(editingRepo?.defaultTargetPath.orEmpty()) }
  var verifyWithApi by remember(hasToken) { mutableStateOf(hasToken) }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .navigationBarsPadding()
        .padding(horizontal = 24.dp)
        .padding(bottom = 24.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      Text(
        text = when {
          editingRepo != null -> "Edit Repository"
          isCreateMode -> "Buat Repository Baru di GitHub"
          else -> "Daftarkan Repository GitHub"
        },
        style = MaterialTheme.typography.titleLarge,
      )

      if (editingRepo == null) {
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
          SegmentedButton(
            selected = isCreateMode,
            onClick = {
              isCreateMode = true
              onClearError()
            },
            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
            modifier = Modifier.testTag("mode_create_new_repo_tab"),
          ) {
            Text("Buat Baru")
          }
          SegmentedButton(
            selected = !isCreateMode,
            onClick = {
              isCreateMode = false
              onClearError()
            },
            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
            modifier = Modifier.testTag("mode_register_existing_repo_tab"),
          ) {
            Text("Sudah Ada")
          }
        }
      }

      if (editingRepo == null && isCreateMode) {
        OutlinedTextField(
          value = newRepoName,
          onValueChange = {
            newRepoName = it
            if (errorMessage != null) onClearError()
          },
          label = { Text("Nama Repository Baru") },
          placeholder = { Text("contoh: proyek-android-saya") },
          singleLine = true,
          isError = errorMessage != null,
          modifier = Modifier
            .fillMaxWidth()
            .testTag("new_repo_name_input"),
        )

        OutlinedTextField(
          value = newRepoDescription,
          onValueChange = { newRepoDescription = it },
          label = { Text("Deskripsi (opsional)") },
          placeholder = { Text("Deskripsi singkat repository") },
          singleLine = true,
          modifier = Modifier
            .fillMaxWidth()
            .testTag("new_repo_desc_input"),
        )

        OutlinedTextField(
          value = targetPathInput,
          onValueChange = { targetPathInput = it },
          label = { Text("Folder Tujuan Default (opsional)") },
          placeholder = { Text("contoh: uploads (kosong = root)") },
          singleLine = true,
          modifier = Modifier
            .fillMaxWidth()
            .testTag("new_repo_target_path_input"),
        )

        Surface(
          shape = RoundedCornerShape(12.dp),
          color = MaterialTheme.colorScheme.surfaceVariant,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "Repository Privat",
                style = MaterialTheme.typography.titleSmall,
              )
              Text(
                text = if (newRepoPrivate) "Hanya Anda yang dapat melihat" else "Publik untuk semua orang",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = newRepoPrivate,
              onCheckedChange = { newRepoPrivate = it },
              modifier = Modifier.testTag("new_repo_private_switch"),
            )
          }
        }
      } else {
        OutlinedTextField(
          value = repoInput,
          onValueChange = {
            repoInput = it
            if (errorMessage != null) onClearError()
          },
          enabled = editingRepo == null,
          label = { Text("Repository (owner/repo atau URL GitHub)") },
          placeholder = { Text("contoh: username/proyek-ku") },
          singleLine = true,
          isError = errorMessage != null,
          modifier = Modifier
            .fillMaxWidth()
            .testTag("repo_identifier_input"),
        )

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          OutlinedTextField(
            value = branchInput,
            onValueChange = { branchInput = it },
            label = { Text("Branch Default") },
            placeholder = { Text("main") },
            singleLine = true,
            modifier = Modifier
              .weight(1f)
              .testTag("repo_branch_input"),
          )
          OutlinedTextField(
            value = targetPathInput,
            onValueChange = { targetPathInput = it },
            label = { Text("Folder Tujuan") },
            placeholder = { Text("opsional: assets") },
            singleLine = true,
            modifier = Modifier
              .weight(1f)
              .testTag("repo_target_path_input"),
          )
        }

        if (editingRepo == null) {
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = "Verifikasi lewat GitHub API",
                  style = MaterialTheme.typography.titleSmall,
                )
                Text(
                  text = "Deteksi otomatis branch default & status privat",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Switch(
                checked = verifyWithApi,
                onCheckedChange = { verifyWithApi = it },
                modifier = Modifier.testTag("verify_repo_switch"),
              )
            }
          }
        }
      }

      if (errorMessage != null) {
        Text(
          text = errorMessage,
          color = MaterialTheme.colorScheme.error,
          style = MaterialTheme.typography.bodySmall,
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        OutlinedButton(
          onClick = onDismiss,
          modifier = Modifier
            .weight(1f)
            .height(48.dp)
            .testTag("cancel_repo_form_button"),
        ) {
          Text("Batal")
        }
        val submitEnabled = if (editingRepo == null && isCreateMode) {
          !isSaving && newRepoName.isNotBlank()
        } else {
          !isSaving && repoInput.isNotBlank()
        }
        Button(
          onClick = {
            when {
              editingRepo != null -> onUpdateExisting(editingRepo, branchInput, targetPathInput)
              isCreateMode -> onCreateNewRepo(newRepoName, newRepoDescription, newRepoPrivate, targetPathInput)
              else -> onRegisterNew(repoInput, branchInput, targetPathInput, verifyWithApi)
            }
          },
          enabled = submitEnabled,
          modifier = Modifier
            .weight(1f)
            .height(48.dp)
            .testTag("submit_repo_form_button"),
        ) {
          if (isSaving) {
            CircularProgressIndicator(
              modifier = Modifier.size(18.dp),
              strokeWidth = 2.dp,
              color = MaterialTheme.colorScheme.onPrimary,
            )
          } else {
            Text(
              when {
                editingRepo != null -> "Simpan"
                isCreateMode -> "Buat di GitHub"
                else -> "Daftarkan"
              }
            )
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportGitHubReposSheet(
  remoteState: RemoteReposUiState,
  alreadyRegisteredFullNames: Set<String>,
  onRetry: () -> Unit,
  onImport: (List<GitHubRepoDto>) -> Unit,
  onDismiss: () -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  var searchQuery by remember { mutableStateOf("") }
  val selectedIds = remember { mutableStateListOf<Long>() }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .navigationBarsPadding()
        .padding(horizontal = 20.dp)
        .padding(bottom = 20.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text(
        text = "Impor Repository dari Akun GitHub",
        style = MaterialTheme.typography.titleLarge,
      )

      when (remoteState) {
        RemoteReposUiState.Idle, RemoteReposUiState.Loading -> {
          Box(
            modifier = Modifier
              .fillMaxWidth()
              .height(220.dp),
            contentAlignment = Alignment.Center,
          ) {
            Column(
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              CircularProgressIndicator()
              Text(
                text = "Memuat daftar repository Anda...",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }

        is RemoteReposUiState.Error -> {
          Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.errorContainer,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(
              modifier = Modifier.padding(16.dp),
              verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Text(
                text = remoteState.message,
                color = MaterialTheme.colorScheme.onErrorContainer,
                style = MaterialTheme.typography.bodyMedium,
              )
              FilledTonalButton(onClick = onRetry) {
                Text("Coba Lagi")
              }
            }
          }
        }

        is RemoteReposUiState.Loaded -> {
          OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Cari nama repository...") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier
              .fillMaxWidth()
              .testTag("import_repo_search_input"),
          )

          val filtered = remember(remoteState.repos, searchQuery) {
            val q = searchQuery.trim().lowercase()
            if (q.isEmpty()) remoteState.repos
            else remoteState.repos.filter {
              it.fullName.lowercase().contains(q) ||
                it.description.orEmpty().lowercase().contains(q)
            }
          }

          LazyColumn(
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(max = 320.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            items(filtered, key = { it.id }) { repo ->
              val isRegistered = alreadyRegisteredFullNames.contains(repo.fullName.lowercase())
              val isChecked = selectedIds.contains(repo.id)
              Surface(
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(
                  1.dp,
                  if (isChecked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                ),
                color = if (isChecked) {
                  MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                } else {
                  MaterialTheme.colorScheme.surface
                },
                modifier = Modifier
                  .fillMaxWidth()
                  .clickable(enabled = !isRegistered) {
                    if (isChecked) selectedIds.remove(repo.id) else selectedIds.add(repo.id)
                  },
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                  Checkbox(
                    checked = isRegistered || isChecked,
                    enabled = !isRegistered,
                    onCheckedChange = { checked ->
                      if (checked) selectedIds.add(repo.id) else selectedIds.remove(repo.id)
                    },
                  )
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = repo.fullName,
                      style = MaterialTheme.typography.titleSmall,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                      text = if (isRegistered) "Sudah terdaftar • branch ${repo.defaultBranch}" else "branch ${repo.defaultBranch}",
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                  RepoVisibilityBadge(isPrivate = repo.private)
                }
              }
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            OutlinedButton(
              onClick = onDismiss,
              modifier = Modifier
                .weight(1f)
                .height(48.dp),
            ) {
              Text("Tutup")
            }
            Button(
              onClick = {
                val chosen = remoteState.repos.filter { selectedIds.contains(it.id) }
                onImport(chosen)
              },
              enabled = selectedIds.isNotEmpty(),
              modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .testTag("confirm_import_repos_button"),
            ) {
              Text("Impor (${selectedIds.size})")
            }
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RepoPickerSheet(
  repos: List<RegisteredRepoEntity>,
  selectedRepoId: Long?,
  onSelectRepo: (RegisteredRepoEntity) -> Unit,
  onAddNewRepo: () -> Unit,
  onDismiss: () -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .navigationBarsPadding()
        .padding(horizontal = 20.dp)
        .padding(bottom = 24.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "Pilih Repository Tujuan",
          style = MaterialTheme.typography.titleLarge,
        )
        TextButton(onClick = {
          onDismiss()
          onAddNewRepo()
        }) {
          Text("+ Daftar Baru")
        }
      }

      if (repos.isEmpty()) {
        Text(
          text = "Belum ada repository terdaftar.",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      } else {
        LazyColumn(
          modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 340.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          items(repos, key = { it.id }) { repo ->
            val isSelected = repo.id == selectedRepoId
            Surface(
              shape = RoundedCornerShape(14.dp),
              border = BorderStroke(
                width = if (isSelected) 1.5.dp else 1.dp,
                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
              ),
              color = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
              } else {
                MaterialTheme.colorScheme.surface
              },
              modifier = Modifier
                .fillMaxWidth()
                .clickable {
                  onSelectRepo(repo)
                  onDismiss()
                },
            ) {
              Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
              ) {
                Icon(
                  imageVector = Icons.Default.AccountTree,
                  contentDescription = null,
                  tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = repo.fullName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  Text(
                    text = buildString {
                      append("branch: ${repo.defaultBranch}")
                      if (repo.defaultTargetPath.isNotBlank()) {
                        append(" • /${repo.defaultTargetPath}")
                      }
                    },
                    style = MonoCodeStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
                if (isSelected) {
                  Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = "Dipilih",
                    tint = MaterialTheme.colorScheme.primary,
                  )
                } else {
                  RepoVisibilityBadge(isPrivate = repo.isPrivate)
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
fun UploadProgressDialog(
  state: UploadProgressState,
  onCancelUpload: () -> Unit,
  onDismiss: () -> Unit,
) {
  if (state is UploadProgressState.Idle) return
  val context = LocalContext.current

  AlertDialog(
    onDismissRequest = {
      if (state !is UploadProgressState.Running) onDismiss()
    },
    icon = {
      when (state) {
        is UploadProgressState.Running -> CircularProgressIndicator(modifier = Modifier.size(32.dp))
        is UploadProgressState.Success -> Icon(
          imageVector = Icons.Default.CloudDone,
          contentDescription = "Berhasil",
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(36.dp),
        )
        is UploadProgressState.Error -> Icon(
          imageVector = Icons.Default.ErrorOutline,
          contentDescription = "Gagal",
          tint = MaterialTheme.colorScheme.error,
          modifier = Modifier.size(36.dp),
        )
        UploadProgressState.Idle -> Unit
      }
    },
    title = {
      Text(
        text = when (state) {
          is UploadProgressState.Running -> "Mengunggah ke GitHub"
          is UploadProgressState.Success -> "Unggahan Berhasil!"
          is UploadProgressState.Error -> "Unggahan Gagal"
          UploadProgressState.Idle -> ""
        },
        style = MaterialTheme.typography.titleLarge,
      )
    },
    text = {
      when (state) {
        is UploadProgressState.Running -> {
          val fraction = if (state.totalFiles > 0) {
            (state.completedFiles.toFloat() / state.totalFiles.toFloat()).coerceIn(0f, 1f)
          } else 0f
          Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
              text = state.phaseLabel,
              style = MaterialTheme.typography.bodyMedium,
            )
            LinearProgressIndicator(
              progress = { fraction },
              modifier = Modifier.fillMaxWidth(),
            )
            if (!state.currentFilePath.isNullOrBlank()) {
              Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth(),
              ) {
                Text(
                  text = state.currentFilePath,
                  style = MonoCodeStyle,
                  maxLines = 2,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.padding(10.dp),
                )
              }
            }
            Surface(
              shape = RoundedCornerShape(8.dp),
              color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(
                text = "Unggahan anti-gagal aktif: tetap berjalan di latar belakang meski layar mati atau HP masuk mode hemat daya, dan otomatis lanjut jika jaringan atau server GitHub sibuk.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(10.dp),
              )
            }
          }
        }

        is UploadProgressState.Success -> {
          Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
              text = "${state.summary.fileCount} file (${PathSanitizer.formatByteSize(state.summary.totalBytes)}) berhasil dikirim dalam 1 commit ke ${state.summary.repoFullName}.",
              style = MaterialTheme.typography.bodyMedium,
            )
            Surface(
              shape = RoundedCornerShape(10.dp),
              color = MaterialTheme.colorScheme.surfaceVariant,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                Text(
                  text = "Branch: ${state.summary.branch}",
                  style = MonoCodeStyle,
                )
                Text(
                  text = "Commit SHA: ${state.summary.commitSha.take(7)}",
                  style = MonoCodeStyle,
                  fontWeight = FontWeight.Medium,
                  color = MaterialTheme.colorScheme.primary,
                )
              }
            }
          }
        }

        is UploadProgressState.Error -> {
          Text(
            text = state.message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onErrorContainer,
          )
        }

        UploadProgressState.Idle -> Unit
      }
    },
    confirmButton = {
      when (state) {
        is UploadProgressState.Running -> {
          TextButton(
            onClick = onCancelUpload,
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            modifier = Modifier.testTag("cancel_upload_button"),
          ) {
            Text("Batalkan")
          }
        }
        is UploadProgressState.Success -> {
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
              onClick = { openSafeExternalUrl(context, state.summary.commitUrl) },
              modifier = Modifier.testTag("view_commit_button"),
            ) {
              Text("Lihat Commit")
            }
            Button(
              onClick = onDismiss,
              modifier = Modifier.testTag("done_upload_dialog_button"),
            ) {
              Text("Selesai")
            }
          }
        }
        is UploadProgressState.Error -> {
          Button(
            onClick = onDismiss,
            modifier = Modifier.testTag("close_error_dialog_button"),
          ) {
            Text("Tutup")
          }
        }
        UploadProgressState.Idle -> Unit
      }
    },
  )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateTextFileSheet(
  onAddFile: (fileName: String, content: String) -> String?,
  onDismiss: () -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  var fileName by remember { mutableStateOf("") }
  var fileContent by remember { mutableStateOf("") }
  var errorText by remember { mutableStateOf<String?>(null) }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .navigationBarsPadding()
        .padding(horizontal = 24.dp)
        .padding(bottom = 24.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Icon(
          imageVector = Icons.Default.EditNote,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(26.dp),
        )
        Column {
          Text(
            text = "Buat File Teks / Kode Baru",
            style = MaterialTheme.typography.titleLarge,
          )
          Text(
            text = "Langsung masukkan ke antrean unggah tanpa perlu file di HP",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      OutlinedTextField(
        value = fileName,
        onValueChange = {
          fileName = it
          errorText = null
        },
        label = { Text("Nama File / Path Relatif") },
        placeholder = { Text("contoh: README.md atau docs/catatan.txt") },
        singleLine = true,
        isError = errorText != null,
        modifier = Modifier
          .fillMaxWidth()
          .testTag("inline_file_name_input"),
      )

      OutlinedTextField(
        value = fileContent,
        onValueChange = { fileContent = it },
        label = { Text("Isi File") },
        placeholder = { Text("Tulis atau tempel kode / catatan di sini...") },
        minLines = 5,
        maxLines = 10,
        modifier = Modifier
          .fillMaxWidth()
          .testTag("inline_file_content_input"),
      )

      if (errorText != null) {
        Text(
          text = errorText!!,
          color = MaterialTheme.colorScheme.error,
          style = MaterialTheme.typography.bodySmall,
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        OutlinedButton(
          onClick = onDismiss,
          modifier = Modifier
            .weight(1f)
            .height(48.dp),
        ) {
          Text("Batal")
        }
        Button(
          onClick = {
            val err = onAddFile(fileName, fileContent)
            if (err != null) {
              errorText = err
            } else {
              onDismiss()
            }
          },
          enabled = fileName.isNotBlank(),
          modifier = Modifier
            .weight(1f)
            .height(48.dp)
            .testTag("confirm_create_inline_file_button"),
        ) {
          Text("Tambahkan")
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RepoContentsBrowserSheet(
  state: RepoContentsUiState,
  onNavigateFolder: (RegisteredRepoEntity, String) -> Unit,
  onUploadToFolder: (RegisteredRepoEntity, String) -> Unit,
  onDismiss: () -> Unit,
) {
  val context = LocalContext.current
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .navigationBarsPadding()
        .padding(horizontal = 20.dp)
        .padding(bottom = 24.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      when (state) {
        RepoContentsUiState.Idle, RepoContentsUiState.Loading -> {
          Text(
            text = "Memuat Isi Repository",
            style = MaterialTheme.typography.titleLarge,
          )
          Box(
            modifier = Modifier
              .fillMaxWidth()
              .height(200.dp),
            contentAlignment = Alignment.Center,
          ) {
            CircularProgressIndicator()
          }
        }

        is RepoContentsUiState.Error -> {
          Text(
            text = "Gagal Membaca Repository",
            style = MaterialTheme.typography.titleLarge,
          )
          Text(
            text = state.message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
          )
          OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
            Text("Tutup")
          }
        }

        is RepoContentsUiState.Loaded -> {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = state.repo.fullName,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = if (state.currentPath.isEmpty()) {
                  "Root • branch ${state.repo.defaultBranch}"
                } else {
                  "/${state.currentPath} • branch ${state.repo.defaultBranch}"
                },
                style = MonoCodeStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            if (state.currentPath.isNotEmpty()) {
              IconButton(
                onClick = {
                  val parent = state.currentPath.substringBeforeLast('/', "")
                  onNavigateFolder(state.repo, parent)
                },
              ) {
                Icon(
                  imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                  contentDescription = "Naik ke folder induk",
                )
              }
            }
          }

          if (state.items.isEmpty()) {
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = MaterialTheme.colorScheme.surfaceVariant,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(
                text = "Folder atau repository ini masih kosong.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
              )
            }
          } else {
            LazyColumn(
              modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 320.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              items(state.items, key = { it.path }) { item ->
                val isDir = item.type == "dir"
                Surface(
                  shape = RoundedCornerShape(12.dp),
                  border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                  modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                      if (isDir) {
                        onNavigateFolder(state.repo, item.path)
                      } else {
                        item.htmlUrl?.let { openSafeExternalUrl(context, it) }
                      }
                    },
                ) {
                  Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                  ) {
                    Icon(
                      imageVector = if (isDir) Icons.Default.Folder else Icons.AutoMirrored.Filled.InsertDriveFile,
                      contentDescription = null,
                      tint = if (isDir) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                      modifier = Modifier.size(20.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                      Text(
                        text = item.name,
                        style = MonoCodeStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                      )
                      if (!isDir) {
                        Text(
                          text = PathSanitizer.formatByteSize(item.size),
                          style = MaterialTheme.typography.labelSmall,
                          color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                      }
                    }
                    if (!isDir && !item.htmlUrl.isNullOrBlank()) {
                      Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = "Buka di GitHub",
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                      )
                    }
                  }
                }
              }
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            OutlinedButton(
              onClick = onDismiss,
              modifier = Modifier
                .weight(1f)
                .height(48.dp),
            ) {
              Text("Tutup")
            }
            Button(
              onClick = {
                onUploadToFolder(state.repo, state.currentPath)
                onDismiss()
              },
              modifier = Modifier
                .weight(1.4f)
                .height(48.dp)
                .testTag("upload_into_browsed_folder_button"),
            ) {
              Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text(
                if (state.currentPath.isEmpty()) "Unggah ke Root" else "Unggah ke Folder Ini",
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
fun HowToUseDialog(onDismiss: () -> Unit) {
  AlertDialog(
    onDismissRequest = onDismiss,
    icon = {
      Icon(
        imageVector = Icons.Default.HelpOutline,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(32.dp),
      )
    },
    title = {
      Text(
        text = "Cara Menggunakan GitPush",
        style = MaterialTheme.typography.titleLarge,
      )
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
          text = "1. Hubungkan Token GitHub\nKetuk tombol Hubungkan di pojok kanan atas, lalu masukkan Personal Access Token (scope repo).",
          style = MaterialTheme.typography.bodySmall,
        )
        Text(
          text = "2. Daftarkan / Pilih Repository\nBuka tab Repository untuk menambah repo manual atau mengimpor dari akun GitHub Anda, lalu pilih sebagai tujuan.",
          style = MaterialTheme.typography.bodySmall,
        )
        Text(
          text = "3. Pilih File, Folder, ZIP, atau Buat File\nDi tab Unggah, ketuk Pilih File, Pilih Folder, Ekstrak ZIP, atau File Teks. Arsip .zip akan diekstrak otomatis isinya, lalu ketuk Unggah ke GitHub di bagian bawah.",
          style = MaterialTheme.typography.bodySmall,
        )
      }
    },
    confirmButton = {
      Button(onClick = onDismiss) {
        Text("Mengerti")
      }
    },
  )
}

