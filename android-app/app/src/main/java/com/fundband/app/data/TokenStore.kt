package com.fundband.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Tushare Token 使用 Android Keystore 中的 AES/GCM 密钥加密后写入私有 SharedPreferences。
 * 密钥不可导出，Token 不进入日志、缓存导出或任何局域网同步。
 */
class TokenStore(context: Context) {
  private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  fun load(): String? {
    val raw = prefs.getString(TOKEN_KEY, null) ?: return null
    return runCatching {
      val parts = raw.split(':')
      if (parts.size != 2) return@runCatching null
      val iv = Base64.decode(parts[0], Base64.NO_WRAP)
      val cipherText = Base64.decode(parts[1], Base64.NO_WRAP)
      val cipher = Cipher.getInstance(TRANSFORMATION)
      cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(TAG_BITS, iv))
      String(cipher.doFinal(cipherText), Charsets.UTF_8)
    }.getOrElse {
      clear()
      null
    }?.takeIf { it.isNotBlank() }
  }

  fun hasToken(): Boolean = load() != null

  fun save(token: String) {
    val trimmed = token.trim()
    if (trimmed.isEmpty()) {
      clear()
      return
    }
    val cipher = Cipher.getInstance(TRANSFORMATION)
    cipher.init(Cipher.ENCRYPT_MODE, secretKey())
    val cipherText = cipher.doFinal(trimmed.toByteArray(Charsets.UTF_8))
    val encoded =
      Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" +
        Base64.encodeToString(cipherText, Base64.NO_WRAP)
    prefs.edit { putString(TOKEN_KEY, encoded) }
  }

  fun clear() {
    prefs.edit { remove(TOKEN_KEY) }
  }

  private fun secretKey(): SecretKey {
    val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
    (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
    val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
    generator.init(
      KeyGenParameterSpec.Builder(
        KEY_ALIAS,
        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
      )
        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        .setKeySize(256)
        .build(),
    )
    return generator.generateKey()
  }

  private companion object {
    const val PREFS_NAME = "fundband-secrets"
    const val TOKEN_KEY = "tushare_token"
    const val KEYSTORE = "AndroidKeyStore"
    const val KEY_ALIAS = "fundband-tushare-token"
    const val TRANSFORMATION = "AES/GCM/NoPadding"
    const val TAG_BITS = 128
  }
}
