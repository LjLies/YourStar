// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar.data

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
 * Access tokens, one per host, encrypted with a key that stays in the Android Keystore (so a
 * copy of the app's files alone doesn't reveal them). Kept out of backups (backup_rules.xml):
 * the key wouldn't come along anyway.
 */
class Tokens(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("tokens", Context.MODE_PRIVATE)

    fun hosts(): Set<String> = prefs.all.keys.filter { it.startsWith(TOKEN) }.map { it.removePrefix(TOKEN) }.toSet()

    fun get(host: String): String? = prefs.getString(TOKEN + host, null)?.let { runCatching { decrypt(it) }.getOrNull() }

    /** The account name the token belongs to, as found when it was saved. */
    fun user(host: String): String? = prefs.getString(USER + host, null)

    fun set(host: String, token: String?, user: String? = null) = prefs.edit {
        if (token.isNullOrBlank()) {
            remove(TOKEN + host); remove(USER + host)
        } else {
            putString(TOKEN + host, encrypt(token.trim()))
            if (user != null) putString(USER + host, user) else remove(USER + host)
        }
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    private fun encrypt(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val iv = c.iv
        val out = c.doFinal(plain.toByteArray())
        return Base64.encodeToString(byteArrayOf(iv.size.toByte()) + iv + out, Base64.NO_WRAP)
    }

    private fun decrypt(stored: String): String {
        val b = Base64.decode(stored, Base64.NO_WRAP)
        val ivLen = b[0].toInt()
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 1, ivLen))
        return String(c.doFinal(b, 1 + ivLen, b.size - 1 - ivLen))
    }

    private companion object {
        const val ALIAS = "yourstar-tokens"
        const val TOKEN = "token:"
        const val USER = "user:"
    }
}
