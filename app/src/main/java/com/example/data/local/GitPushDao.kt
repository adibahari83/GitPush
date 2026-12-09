package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface GitPushDao {

  @Query("SELECT * FROM registered_repos ORDER BY COALESCE(lastUploadedAt, createdAt) DESC")
  fun observeRegisteredRepos(): Flow<List<RegisteredRepoEntity>>

  @Query("SELECT * FROM registered_repos WHERE id = :id LIMIT 1")
  suspend fun getRepoById(id: Long): RegisteredRepoEntity?

  @Query("SELECT * FROM registered_repos WHERE LOWER(owner) = LOWER(:owner) AND LOWER(name) = LOWER(:name) LIMIT 1")
  suspend fun getRepoByOwnerAndName(owner: String, name: String): RegisteredRepoEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertRepo(repo: RegisteredRepoEntity): Long

  @Update
  suspend fun updateRepo(repo: RegisteredRepoEntity)

  @Query("UPDATE registered_repos SET lastUploadedAt = :timestamp WHERE id = :repoId")
  suspend fun updateLastUploadedAt(repoId: Long, timestamp: Long)

  @Query("DELETE FROM registered_repos WHERE id = :repoId")
  suspend fun deleteRepoById(repoId: Long)

  @Query("SELECT * FROM upload_history ORDER BY timestamp DESC LIMIT 100")
  fun observeUploadHistory(): Flow<List<UploadHistoryEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertHistory(entry: UploadHistoryEntity): Long

  @Query("DELETE FROM upload_history")
  suspend fun clearHistory()
}
