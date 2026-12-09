package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.RegisteredRepoEntity
import com.example.ui.GitPushUiState
import com.example.ui.components.RepoVisibilityBadge
import com.example.ui.components.openSafeExternalUrl
import com.example.ui.theme.MonoCodeStyle
import java.text.DateFormat
import java.util.Date

@Composable
fun RepositoriesScreen(
  uiState: GitPushUiState,
  onNavigateBackToUpload: () -> Unit,
  onSelectForUpload: (RegisteredRepoEntity) -> Unit,
  onBrowseRepo: (RegisteredRepoEntity) -> Unit,
  onOpenAddRepo: () -> Unit,
  onOpenImportRepos: () -> Unit,
  onEditRepo: (RegisteredRepoEntity) -> Unit,
  onDeleteRepo: (RegisteredRepoEntity) -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(onBack = onNavigateBackToUpload)

  val context = LocalContext.current
  var searchQuery by remember { mutableStateOf("") }
  var pendingDeleteRepo by remember { mutableStateOf<RegisteredRepoEntity?>(null) }

  val filteredRepos = remember(uiState.registeredRepos, searchQuery) {
    val q = searchQuery.trim().lowercase()
    if (q.isEmpty()) uiState.registeredRepos
    else uiState.registeredRepos.filter {
      it.fullName.lowercase().contains(q) ||
        it.description.lowercase().contains(q) ||
        it.defaultBranch.lowercase().contains(q)
    }
  }

  Box(
    modifier = modifier.fillMaxSize(),
    contentAlignment = Alignment.TopCenter,
  ) {
    LazyColumn(
      modifier = Modifier
        .fillMaxSize()
        .widthIn(max = 680.dp),
      contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      // Top Actions Header
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Button(
            onClick = onOpenAddRepo,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
              .weight(1f)
              .height(48.dp)
              .testTag("add_manual_repo_button"),
          ) {
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Daftar Manual")
          }
          FilledTonalButton(
            onClick = onOpenImportRepos,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
              .weight(1f)
              .height(48.dp)
              .testTag("import_github_repos_button"),
          ) {
            Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Impor Akun")
          }
        }
      }

      if (uiState.registeredRepos.isNotEmpty()) {
        item {
          OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Cari repository terdaftar...") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
              .fillMaxWidth()
              .testTag("registered_repo_search_input"),
          )
        }
      }

      if (filteredRepos.isEmpty()) {
        item {
          Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(
              modifier = Modifier.padding(28.dp),
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Icon(
                imageVector = Icons.Default.FolderSpecial,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(44.dp),
              )
              Text(
                text = if (uiState.registeredRepos.isEmpty()) {
                  "Belum Ada Repository Terdaftar"
                } else {
                  "Tidak Ada Repository yang Cocok"
                },
                style = MaterialTheme.typography.titleMedium,
              )
              Text(
                text = if (uiState.registeredRepos.isEmpty()) {
                  "Tambahkan repository GitHub secara manual atau impor langsung dari akun GitHub Anda."
                } else {
                  "Coba ubah kata kunci pencarian Anda."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      } else {
        items(filteredRepos, key = { it.id }) { repo ->
          val isActive = uiState.selectedRepo?.id == repo.id
          RegisteredRepoCard(
            repo = repo,
            isActive = isActive,
            onSelectForUpload = { onSelectForUpload(repo) },
            onBrowse = { onBrowseRepo(repo) },
            onEdit = { onEditRepo(repo) },
            onOpenInGitHub = { openSafeExternalUrl(context, repo.htmlUrl) },
            onDelete = { pendingDeleteRepo = repo },
          )
        }
      }
    }
  }

  pendingDeleteRepo?.let { target ->
    AlertDialog(
      onDismissRequest = { pendingDeleteRepo = null },
      title = { Text("Hapus Repository?") },
      text = {
        Text("Hapus ${target.fullName} dari daftar terdaftar di aplikasi? Repository di GitHub tidak akan terpengaruh.")
      },
      confirmButton = {
        Button(
          onClick = {
            onDeleteRepo(target)
            pendingDeleteRepo = null
          },
          colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
          modifier = Modifier.testTag("confirm_delete_repo_button"),
        ) {
          Text("Hapus")
        }
      },
      dismissButton = {
        TextButton(onClick = { pendingDeleteRepo = null }) {
          Text("Batal")
        }
      },
    )
  }
}

@Composable
private fun RegisteredRepoCard(
  repo: RegisteredRepoEntity,
  isActive: Boolean,
  onSelectForUpload: () -> Unit,
  onBrowse: () -> Unit,
  onEdit: () -> Unit,
  onOpenInGitHub: () -> Unit,
  onDelete: () -> Unit,
) {
  Card(
    shape = RoundedCornerShape(18.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(
      width = if (isActive) 1.5.dp else 1.dp,
      color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
    ),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          modifier = Modifier.weight(1f),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Icon(
            imageVector = Icons.Default.AccountTree,
            contentDescription = null,
            tint = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
          )
          Text(
            text = repo.fullName,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        RepoVisibilityBadge(isPrivate = repo.isPrivate)
      }

      if (repo.description.isNotBlank()) {
        Text(
          text = repo.description,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
      }

      Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Surface(
          shape = RoundedCornerShape(8.dp),
          color = MaterialTheme.colorScheme.surfaceVariant,
        ) {
          Text(
            text = "branch: ${repo.defaultBranch}",
            style = MonoCodeStyle,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
          )
        }
        if (repo.defaultTargetPath.isNotBlank()) {
          Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
          ) {
            Text(
              text = "/${repo.defaultTargetPath}",
              style = MonoCodeStyle,
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
          }
        }
      }

      if (repo.lastUploadedAt != null) {
        val formatted = remember(repo.lastUploadedAt) {
          DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
            .format(Date(repo.lastUploadedAt))
        }
        Text(
          text = "Unggahan terakhir: $formatted",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        if (isActive) {
          FilledTonalButton(
            onClick = onSelectForUpload,
            modifier = Modifier.height(44.dp),
          ) {
            Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Buka Workspace")
          }
        } else {
          OutlinedButton(
            onClick = onSelectForUpload,
            modifier = Modifier.height(44.dp),
          ) {
            Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Pilih Repo")
          }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
          IconButton(
            onClick = onBrowse,
            modifier = Modifier.size(48.dp),
          ) {
            Icon(
              imageVector = Icons.Default.FolderOpen,
              contentDescription = "Lihat isi repository",
            )
          }
          IconButton(
            onClick = onOpenInGitHub,
            modifier = Modifier.size(48.dp),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Filled.OpenInNew,
              contentDescription = "Buka di GitHub",
            )
          }
          IconButton(
            onClick = onEdit,
            modifier = Modifier.size(48.dp),
          ) {
            Icon(
              imageVector = Icons.Default.Edit,
              contentDescription = "Edit repository",
            )
          }
          IconButton(
            onClick = onDelete,
            modifier = Modifier.size(48.dp),
          ) {
            Icon(
              imageVector = Icons.Default.DeleteOutline,
              contentDescription = "Hapus repository",
              tint = MaterialTheme.colorScheme.error,
            )
          }
        }
      }
    }
  }
}
