package com.kin.easynotes.presentation.components

import com.kin.easynotes.security.KeystoreManager
import kotlinx.coroutines.delay
import javax.crypto.AEADBadTagException

/**
 * Thin wrapper around KeystoreManager that preserves the existing interface
 * used throughout the app (encrypt/decrypt/isPasswordEmpty/setPassword/removePassword).
 *
 * V2 changes:
 * - All crypto operations now go through KeystoreManager → Android Keystore (TEE/StrongBox)
 * - Raw key bytes never enter JVM heap
 * - "Password" here is only used for login verification (via Argon2id in CredentialHasher)
 *   and is tracked only to know if the session is active
 * - setPassword() is called at login success — it signals that the Keystore key
 *   is now accessible (device is unlocked) and starts the session
 */
class EncryptionHelper(
    private val mutableSessionToken: StringBuilder,
    val keystoreManager: KeystoreManager
) {
    // Session state is read on Dispatchers.Default/IO (decrypt) while lock()/login mutate it
    // on the main thread. A StringBuilder is not thread-safe, so the buffer was observable
    // half-cleared. The authoritative flag is now a volatile boolean, flipped *before* the
    // buffer is wiped, and every buffer mutation happens under one monitor.
    private val sessionLock = Any()
    @Volatile private var active: Boolean = mutableSessionToken.isNotEmpty()

    fun isPasswordEmpty(): Boolean = !active

    fun removePassword() {
        active = false
        synchronized(sessionLock) {
            val cap = mutableSessionToken.capacity()
            mutableSessionToken.setLength(0)
            // Zeroize the buffer explicitly
            for (i in 0 until cap) {
                try { mutableSessionToken.setCharAt(i, '\u0000') } catch (e: Exception) { break }
            }
            mutableSessionToken.setLength(0)
        }
    }

    fun setPassword(newPassword: String) {
        synchronized(sessionLock) {
            mutableSessionToken.setLength(0)
            mutableSessionToken.append(newPassword)
            active = newPassword.isNotEmpty()
        }
    }

    /**
     * Encrypt [data] with the Keystore-backed master key.
     *
     * Never throws. The master key is generated with `setUnlockedDeviceRequired(true)`,
     * so the secure element refuses to use it while the device is locked — an encrypt
     * attempted on a lock transition (screen off, fold closed, power button) legitimately
     * fails. Callers must treat failure as "could not save right now" and retain the
     * plaintext, rather than letting it escape as an uncaught exception.
     */
    fun encrypt(data: String): Result<String> {
        if (mutableSessionToken.isEmpty()) {
            return Result.failure(SessionNotActive)
        }
        return keystoreManager.encrypt(data)
    }

    /** Thrown-free marker for "the app is locked, there is no session to encrypt under". */
    object SessionNotActive : IllegalStateException("Session not active") {
        private fun readResolve(): Any = SessionNotActive
    }

    fun decrypt(data: String): Pair<String?, DecryptionResult> {
        if (mutableSessionToken.isEmpty()) return Pair(null, DecryptionResult.LOADING)
        if (data.isBlank())               return Pair(null, DecryptionResult.BLANK_DATA)
        return try {
            val parts = data.split(":")
            val isEnvelope = parts.size == KeystoreManager.ENVELOPE_PARTS &&
                    parts[0] == KeystoreManager.ENVELOPE_PREFIX
            when {
                // v3 envelope (2.3.1+) and the older direct-Keystore form are both read by
                // KeystoreManager; it picks the right path off the same string.
                isEnvelope || parts.size == KeystoreManager.DIRECT_PARTS -> {
                    val result = keystoreManager.decrypt(data)
                    if (result.isSuccess) Pair(result.getOrNull(), DecryptionResult.SUCCESS)
                    else Pair(null, classify(result.exceptionOrNull()))
                }
                parts.size == 3 -> Pair(null, DecryptionResult.LEGACY_FORMAT) // pre-v2 format
                else -> Pair(null, DecryptionResult.INVALID_DATA)
            }
        } catch (e: Exception) {
            Pair(null, classify(e))
        }
    }

    /**
     * Only a genuine integrity failure or a missing key means the note cannot be read.
     * Everything else from the Keystore (device locked, secure element busy, provider
     * hiccup during a lock/unlock or app-switch transition) is momentary and is reported as
     * [DecryptionResult.TRANSIENT] so callers retry instead of declaring the note lost.
     */
    private fun classify(e: Throwable?): DecryptionResult = when {
        e == null -> DecryptionResult.BAD_PASSWORD
        e is KeystoreManager.KeystoreError.KeyNotFound -> DecryptionResult.BAD_PASSWORD
        e is AEADBadTagException -> DecryptionResult.BAD_PASSWORD
        e is IllegalArgumentException -> DecryptionResult.BAD_PASSWORD
        e.message == "Invalid ciphertext format" -> DecryptionResult.INVALID_DATA
        else -> DecryptionResult.TRANSIENT
    }

    /**
     * [decrypt] with bounded retry for [DecryptionResult.TRANSIENT]. Suspending, so it never
     * blocks a thread. A LOADING result (session actually locked) is not retried — that is a
     * real lock, not a race.
     */
    suspend fun decryptWithRetry(data: String): Pair<String?, DecryptionResult> {
        var attempt = 0
        while (true) {
            val r = decrypt(data)
            if (r.second != DecryptionResult.TRANSIENT || attempt >= RETRY_ATTEMPTS) return r
            attempt++
            delay(RETRY_BASE_DELAY_MS * attempt)
        }
    }

    private companion object {
        const val RETRY_ATTEMPTS = 4
        const val RETRY_BASE_DELAY_MS = 150L
    }
}

enum class DecryptionResult {
    EMPTY,
    SUCCESS,
    INVALID_DATA,
    BLANK_DATA,
    BAD_PASSWORD,
    LOADING,
    LEGACY_FORMAT,
    /** Keystore refused momentarily (device locked / app-switch); safe to retry. */
    TRANSIENT
}
