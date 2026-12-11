package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
  entities = [
    RegisteredRepoEntity::class,
    UploadHistoryEntity::class,
    PendingUploadJobEntity::class,
    PendingUploadFileEntity::class,
  ],
  version = 2,
  exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
  abstract fun gitPushDao(): GitPushDao

  companion object {
    @Volatile
    private var INSTANCE: AppDatabase? = null

    private val MIGRATION_1_2 = object : Migration(1, 2) {
      override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS `pending_upload_jobs` (
            `jobId` TEXT NOT NULL,
            `repoId` INTEGER NOT NULL,
            `repoFullName` TEXT NOT NULL,
            `owner` TEXT NOT NULL,
            `repoName` TEXT NOT NULL,
            `branch` TEXT NOT NULL,
            `targetFolder` TEXT NOT NULL,
            `commitMessage` TEXT NOT NULL,
            `totalFiles` INTEGER NOT NULL,
            `totalBytes` INTEGER NOT NULL,
            `createdAt` INTEGER NOT NULL,
            PRIMARY KEY(`jobId`)
          )
          """.trimIndent()
        )
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS `pending_upload_files` (
            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            `jobId` TEXT NOT NULL,
            `targetPath` TEXT NOT NULL,
            `displayName` TEXT NOT NULL,
            `uriString` TEXT NOT NULL,
            `inlineContent` TEXT,
            `sizeBytes` INTEGER NOT NULL,
            `uploadedBlobSha` TEXT
          )
          """.trimIndent()
        )
        db.execSQL(
          "CREATE INDEX IF NOT EXISTS `index_pending_upload_files_jobId` ON `pending_upload_files` (`jobId`)"
        )
      }
    }

    fun getInstance(context: Context): AppDatabase {
      return INSTANCE ?: synchronized(this) {
        INSTANCE ?: Room.databaseBuilder(
          context.applicationContext,
          AppDatabase::class.java,
          "gitpush_database.db",
        )
          .addMigrations(MIGRATION_1_2)
          .build()
          .also { INSTANCE = it }
      }
    }
  }
}
