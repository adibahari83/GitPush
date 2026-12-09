package com.example.data.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.gitPushDataStore: DataStore<Preferences> by preferencesDataStore(name = "gitpush_prefs")

data class GitHubUserProfile(
  val login: String,
  val displayName: String,
  val avatarUrl: String?,
  val publicRepos: Int,
  val privateRepos: Int,
)

class SecureTokenStorage(private val context: Context) {

  private object Keys {
    val ENCRYPTED_TOKEN = stringPreferencesKey("encrypted_pat")
    val TOKEN_IV = stringPreferencesKey("pat_iv")
    val USER_LOGIN = stringPreferencesKey("user_login")
    val USER_NAME = stringPreferencesKey("user_name")
    val USER_AVATAR = stringPreferencesKey("user_avatar")
    val USER_PUBLIC_REPOS = stringPreferencesKey("user_public_repos")
    val USER_PRIVATE_REPOS = stringPreferencesKey("user_private_repos")
    val SELECTED_REPO_ID = longPreferencesKey("selected_repo_id")
    val SKIP_HIDDEN_FILES = booleanPreferencesKey("skip_hidden_files")
  }

  val userProfileFlow: Flow<GitHubUserProfile?> = context.gitPushDataStore.data.map { prefs ->
    val login = prefs[Keys.USER_LOGIN]
    val hasToken = !prefs[Keys.ENCRYPTED_TOKEN].isNullOrBlank()
    if (login.isNullOrBlank() || !hasToken) {
      null
    } else {
      GitHubUserProfile(
        login = login,
        displayName = prefs[Keys.USER_NAME].orEmpty().ifBlank { login },
        avatarUrl = prefs[Keys.USER_AVATAR],
        publicRepos = prefs[Keys.USER_PUBLIC_REPOS]?.toIntOrNull() ?: 0,
        privateRepos = prefs[Keys.USER_PRIVATE_REPOS]?.toIntOrNull() ?: 0,
      )
    }
  }

  val hasTokenFlow: Flow<Boolean> = context.gitPushDataStore.data.map { prefs ->
    !prefs[Keys.ENCRYPTED_TOKEN].isNullOrBlank()
  }

  val selectedRepoIdFlow: Flow<Long?> = context.gitPushDataStore.data.map { prefs ->
    prefs[Keys.SELECTED_REPO_ID]?.takeIf { it > 0L }
  }

  val skipHiddenFilesFlow: Flow<Boolean> = context.gitPushDataStore.data.map { prefs ->
    prefs[Keys.SKIP_HIDDEN_FILES] ?: true
  }

  suspend fun saveTokenAndProfile(token: String, profile: GitHubUserProfile) {
    val trimmedToken = token.trim()
    val (cipherBase64, ivBase64) = encrypt(trimmedToken)
    context.gitPushDataStore.edit { prefs ->
      prefs[Keys.ENCRYPTED_TOKEN] = cipherBase64
      prefs[Keys.TOKEN_IV] = ivBase64
      prefs[Keys.USER_LOGIN] = profile.login
      prefs[Keys.USER_NAME] = profile.displayName
      if (profile.avatarUrl != null) {
        prefs[Keys.USER_AVATAR] = profile.avatarUrl
      } else {
        prefs.remove(Keys.USER_AVATAR)
      }
      prefs[Keys.USER_PUBLIC_REPOS] = profile.publicRepos.toString()
      prefs[Keys.USER_PRIVATE_REPOS] = profile.privateRepos.toString()
    }
  }

  suspend fun getDecryptedToken(): String? {
    val prefs = context.gitPushDataStore.data.first()
    val encrypted = prefs[Keys.ENCRYPTED_TOKEN] ?: return null
    val iv = prefs[Keys.TOKEN_IV] ?: return null
    return runCatching { decrypt(encrypted, iv) }.getOrNull()?.takeIf { it.isNotBlank() }
  }

  suspend fun clearToken() {
    context.gitPushDataStore.edit { prefs ->
      prefs.remove(Keys.ENCRYPTED_TOKEN)
      prefs.remove(Keys.TOKEN_IV)
      prefs.remove(Keys.USER_LOGIN)
      prefs.remove(Keys.USER_NAME)
      prefs.remove(Keys.USER_AVATAR)
      prefs.remove(Keys.USER_PUBLIC_REPOS)
      prefs.remove(Keys.USER_PRIVATE_REPOS)
    }
  }

  suspend fun setSelectedRepoId(repoId: Long?) {
    context.gitPushDataStore.edit { prefs ->
      if (repoId != null && repoId > 0L) {
        prefs[Keys.SELECTED_REPO_ID] = repoId
      } else {
        prefs.remove(Keys.SELECTED_REPO_ID)
      }
    }
  }

  suspend fun setSkipHiddenFiles(skip: Boolean) {
    context.gitPushDataStore.edit { prefs ->
      prefs[Keys.SKIP_HIDDEN_FILES] = skip
    }
  }

  private fun getOrCreateKey(): SecretKey {
    val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
    val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
    if (existing != null) return existing

    val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
    val spec = KeyGenParameterSpec.Builder(
      KEY_ALIAS,
      KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
    )
      .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
      .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
      .setKeySize(256)
      .build()
    keyGenerator.init(spec)
    return keyGenerator.generateKey()
  }

  private fun encrypt(plainText: String): Pair<String, String> {
    val cipher = Cipher.getInstance(TRANSFORMATION)
    cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
    val encryptedBytes = cipher.doFinal(plainText.toByteArray(StandardCharsets.UTF_8))
    val cipherBase64 = Base64.encodeToString(encryptedBytes, Base64.NO_WRAP)
    val ivBase64 = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
    return cipherBase64 to ivBase64
  }

  private fun decrypt(cipherBase64: String, ivBase64: String): String {
    val encryptedBytes = Base64.decode(cipherBase64, Base64.NO_WRAP)
    val ivBytes = Base64.decode(ivBase64, Base64.NO_WRAP)
    val cipher = Cipher.getInstance(TRANSFORMATION)
    val spec = GCMParameterSpec(GCM_TAG_LENGTH, ivBytes)
    cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), spec)
    val decryptedBytes = cipher.doFinal(encryptedBytes)
    return String(decryptedBytes, StandardCharsets.UTF_8)
  }

  companion object {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "gitpush_pat_aes_key_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_LENGTH = 128
  }
}
