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

    /** The token as stored, even if it has expired: for showing, not for using. */
    fun stored(host: String): String? = prefs.getString(TOKEN + host, null)?.let { runCatching { decrypt(it) }.getOrNull() }

    /** Whether the token came from signing in (and is renewed by the app), rather than being pasted. */
    fun signedIn(host: String): Boolean = prefs.contains(REFRESH + host) || prefs.getBoolean(SIGNED_IN + host, false)

    /**
     * A token to use: renewed first when it has expired or is about to (blocking: call off the
     * main thread). null when there's none, or it expired and couldn't be renewed: then it's
     * removed, and [lost] says the user has to sign in again.
     */
    @Synchronized
    fun get(host: String): String? {
        val token = stored(host) ?: return null
        val expiresAt = prefs.getLong(EXPIRES + host, 0)
        if (expiresAt == 0L || System.currentTimeMillis() < expiresAt - RENEW_MARGIN) return token
        val refresh = prefs.getString(REFRESH + host, null)?.let { runCatching { decrypt(it) }.getOrNull() }
        val renewed = refresh?.let { renew?.invoke(host, it) }
        return when {
            renewed != null -> {
                saveGrant(host, renewed, user(host))
                renewed.accessToken
            }
            // Offline: try the old one, and renew next time
            refresh != null && lastRenewOffline -> token
            else -> {
                set(host, null)
                lost += host
                null
            }
        }
    }

    /** Hosts whose sign-in ran out since the app started: the screen asks to sign in again. */
    val lost: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet())

    /** Renews a token from its refresh token (null: refused); set by whoever knows the host's sign-in. */
    var renew: ((host: String, refreshToken: String) -> DeviceSignIn.Grant?)? = null

    /** The last renewal failed for want of a connection, not because it was refused. */
    @Volatile var lastRenewOffline = false

    /** Saves a token from signing in, with its refresh token and expiry. */
    fun saveGrant(host: String, grant: DeviceSignIn.Grant, user: String?) = prefs.edit {
        putString(TOKEN + host, encrypt(grant.accessToken))
        putBoolean(SIGNED_IN + host, true)
        if (user != null) putString(USER + host, user)
        if (grant.refreshToken != null) putString(REFRESH + host, encrypt(grant.refreshToken)) else remove(REFRESH + host)
        if (grant.expiresAt != null) putLong(EXPIRES + host, grant.expiresAt) else remove(EXPIRES + host)
    }

    /** The account name the token belongs to, as found when it was saved. */
    fun user(host: String): String? = prefs.getString(USER + host, null)

    fun set(host: String, token: String?, user: String? = null) = prefs.edit {
        // Whatever was there goes: a pasted token has no refresh token or expiry
        remove(REFRESH + host); remove(EXPIRES + host); remove(SIGNED_IN + host)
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
        const val REFRESH = "refresh:"
        const val EXPIRES = "expires:"
        const val SIGNED_IN = "signedin:"

        /** Renewed this long before it expires, so a request doesn't race the expiry. */
        const val RENEW_MARGIN = 5 * 60 * 1000L
    }
}
