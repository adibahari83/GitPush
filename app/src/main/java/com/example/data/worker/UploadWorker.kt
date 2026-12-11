package com.example.data.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.R
import com.example.data.local.AppDatabase
import com.example.data.repository.GitPushRepository
import com.example.data.repository.UploadJobOutcome
import com.example.data.repository.UploadPhaseUpdate
import com.example.data.security.SecureTokenStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

class UploadWorker(
  appContext: Context,
  params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

  private val notificationManager =
    appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

  private val lastNotificationUpdateMs = AtomicLong(0L)

  override suspend fun doWork(): Result {
    val jobId = inputData.getString(KEY_JOB_ID)
      ?: return Result.failure(workDataOf(KEY_ERROR_MESSAGE to "ID antrean unggah tidak ditemukan."))

    val db = AppDatabase.getInstance(applicationContext)
    val repo = GitPushRepository(
      context = applicationContext,
      dao = db.gitPushDao(),
      tokenStorage = SecureTokenStorage(applicationContext),
    )

    val powerManager = applicationContext.getSystemService(Context.POWER_SERVICE) as PowerManager
    val wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "GitPush:UploadWakeLock")
    wakeLock.setReferenceCounted(false)

    // Promote to Foreground Service (dataSync) so uploads survive screen-off and Android hibernation
    runCatching {
      setForeground(createForegroundInfo("Menyiapkan unggahan ke GitHub...", 0, 0, true))
    }

    return try {
      wakeLock.acquire(15 * 60 * 1000L)

      var totalFilesCache = 0
      val outcome = repo.executePersistedUploadJob(jobId) { update ->
        when (update) {
          is UploadPhaseUpdate.Preparing -> {
            setProgress(
              workDataOf(
                KEY_PHASE_LABEL to update.message,
                KEY_COMPLETED_FILES to 0,
                KEY_TOTAL_FILES to totalFilesCache,
              )
            )
            updateForegroundNotification(update.message, 0, 0, true)
          }

          is UploadPhaseUpdate.UploadingFile -> {
            totalFilesCache = update.total
            val phaseText = "Mengunggah file (${update.completed}/${update.total})"
            setProgress(
              workDataOf(
                KEY_PHASE_LABEL to phaseText,
                KEY_COMPLETED_FILES to update.completed,
                KEY_TOTAL_FILES to update.total,
                KEY_CURRENT_FILE to update.currentFilePath,
              )
            )
            val now = System.currentTimeMillis()
            val prev = lastNotificationUpdateMs.get()
            if (update.completed == update.total || now - prev >= 450L) {
              lastNotificationUpdateMs.set(now)
              updateForegroundNotification(
                text = "$phaseText • ${update.currentFilePath.substringAfterLast('/')}",
                completed = update.completed,
                total = update.total,
                indeterminate = false,
              )
            }
          }

          is UploadPhaseUpdate.Finalizing -> {
            setProgress(
              workDataOf(
                KEY_PHASE_LABEL to update.message,
                KEY_COMPLETED_FILES to totalFilesCache,
                KEY_TOTAL_FILES to totalFilesCache,
              )
            )
            updateForegroundNotification(update.message, totalFilesCache, totalFilesCache, true)
          }
        }
      }

      when (outcome) {
        is UploadJobOutcome.Success -> {
          showCompletionNotification(
            success = true,
            title = "Unggahan ke ${outcome.summary.repoFullName} berhasil",
            body = "${outcome.summary.fileCount} file terkirim ke branch ${outcome.summary.branch}",
          )
          Result.success(
            workDataOf(
              KEY_COMMIT_SHA to outcome.summary.commitSha,
              KEY_COMMIT_URL to outcome.summary.commitUrl,
              KEY_FILE_COUNT to outcome.summary.fileCount,
              KEY_TOTAL_BYTES to outcome.summary.totalBytes,
              KEY_BRANCH to outcome.summary.branch,
              KEY_REPO_FULL_NAME to outcome.summary.repoFullName,
            )
          )
        }

        is UploadJobOutcome.TransientFailure -> {
          if (runAttemptCount < MAX_WORKER_RETRIES) {
            setProgress(
              workDataOf(
                KEY_PHASE_LABEL to "${outcome.reason} (Percobaan ulang ${runAttemptCount + 1}/$MAX_WORKER_RETRIES)",
                KEY_COMPLETED_FILES to 0,
                KEY_TOTAL_FILES to totalFilesCache,
              )
            )
            Result.retry()
          } else {
            val finalMsg = "${outcome.reason} Batas percobaan ulang otomatis tercapai."
            repo.recordCancelledOrFailedJob(jobId, finalMsg)
            showCompletionNotification(
              success = false,
              title = "Unggahan gagal",
              body = finalMsg,
            )
            Result.failure(workDataOf(KEY_ERROR_MESSAGE to finalMsg))
          }
        }

        is UploadJobOutcome.PermanentFailure -> {
          showCompletionNotification(
            success = false,
            title = "Unggahan gagal",
            body = outcome.reason,
          )
          Result.failure(workDataOf(KEY_ERROR_MESSAGE to outcome.reason))
        }
      }
    } catch (c: CancellationException) {
      withContext(NonCancellable) {
        repo.recordCancelledOrFailedJob(jobId, "Unggahan dibatalkan.")
      }
      throw c
    } finally {
      if (wakeLock.isHeld) {
        runCatching { wakeLock.release() }
      }
    }
  }

  private suspend fun updateForegroundNotification(
    text: String,
    completed: Int,
    total: Int,
    indeterminate: Boolean,
  ) {
    runCatching {
      setForeground(createForegroundInfo(text, completed, total, indeterminate))
    }
  }

  private fun createForegroundInfo(
    progressText: String,
    completed: Int,
    total: Int,
    indeterminate: Boolean,
  ): ForegroundInfo {
    ensureChannel()
    val cancelIntent = WorkManager.getInstance(applicationContext).createCancelPendingIntent(id)

    val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
      .setContentTitle("GitPush • Mengunggah ke GitHub")
      .setContentText(progressText)
      .setSmallIcon(R.drawable.ic_upload_notification)
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .setProgress(total, completed, indeterminate)
      .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Batalkan", cancelIntent)
      .build()

    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      ForegroundInfo(
        NOTIFICATION_ID,
        notification,
        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
      )
    } else {
      ForegroundInfo(NOTIFICATION_ID, notification)
    }
  }

  private fun showCompletionNotification(success: Boolean, title: String, body: String) {
    runCatching {
      ensureChannel()
      val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
        .setContentTitle(title)
        .setContentText(body)
        .setSmallIcon(R.drawable.ic_upload_notification)
        .setAutoCancel(true)
        .build()
      notificationManager.notify(if (success) RESULT_NOTIFICATION_ID else ERROR_NOTIFICATION_ID, notification)
    }
  }

  private fun ensureChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val existing = notificationManager.getNotificationChannel(CHANNEL_ID)
      if (existing == null) {
        val channel = NotificationChannel(
          CHANNEL_ID,
          "Unggahan GitHub",
          NotificationManager.IMPORTANCE_LOW,
        ).apply {
          description = "Menampilkan progres unggahan file dan folder ke GitHub di latar belakang."
        }
        notificationManager.createNotificationChannel(channel)
      }
    }
  }

  companion object {
    const val UNIQUE_WORK_NAME = "gitpush_background_upload"
    const val CHANNEL_ID = "gitpush_upload_channel"
    private const val NOTIFICATION_ID = 4101
    private const val RESULT_NOTIFICATION_ID = 4102
    private const val ERROR_NOTIFICATION_ID = 4103
    private const val MAX_WORKER_RETRIES = 6

    const val KEY_JOB_ID = "job_id"
    const val KEY_PHASE_LABEL = "phase_label"
    const val KEY_COMPLETED_FILES = "completed_files"
    const val KEY_TOTAL_FILES = "total_files"
    const val KEY_CURRENT_FILE = "current_file"

    const val KEY_COMMIT_SHA = "commit_sha"
    const val KEY_COMMIT_URL = "commit_url"
    const val KEY_FILE_COUNT = "file_count"
    const val KEY_TOTAL_BYTES = "total_bytes"
    const val KEY_BRANCH = "branch"
    const val KEY_REPO_FULL_NAME = "repo_full_name"
    const val KEY_ERROR_MESSAGE = "error_message"
  }
}
