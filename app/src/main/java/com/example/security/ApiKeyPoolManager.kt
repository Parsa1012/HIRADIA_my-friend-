package com.example.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val TAG = "ApiKeyPoolManager"
private const val PREFS_NAME = "hiradia_secure_key_pool"
private const val PREFS_PAYLOAD_KEY = "encrypted_keys_payload"
private const val KEYSTORE_ALIAS = "hiradia_api_key_aes"
private const val ANDROID_KEYSTORE = "AndroidKeyStore"
private const val AES_GCM_MODE = "AES/GCM/NoPadding"

enum class ApiKeyStatus {
    READY,
    ACTIVE,
    COOLDOWN,
    INVALID,
    TESTING
}

data class ApiKeyEntry(
    val id: String = UUID.randomUUID().toString(),
    val label: String,
    val apiKey: String,
    val isEnabled: Boolean = true,
    val status: ApiKeyStatus = ApiKeyStatus.READY,
    val cooldownUntilMs: Long = 0L,
    val lastError: String? = null,
    val requestCount: Int = 0,
    val successCount: Int = 0
) {
    fun maskedKey(): String = maskApiKey(apiKey)

    fun isAvailableAt(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!isEnabled) return false
        if (status == ApiKeyStatus.INVALID) return false
        if (cooldownUntilMs > nowMs) return false
        return true
    }

    fun remainingCooldownSec(nowMs: Long = System.currentTimeMillis()): Long {
        val diff = cooldownUntilMs - nowMs
        return if (diff > 0L) ((diff + 999L) / 1000L) else 0L
    }
}

data class ApiKeyPoolSummary(
    val totalCount: Int = 0,
    val enabledCount: Int = 0,
    val readyCount: Int = 0,
    val cooldownCount: Int = 0,
    val invalidCount: Int = 0
)

fun maskApiKey(raw: String): String {
    val clean = raw.trim()
    if (clean.length <= 8) return "••••"
    return "${clean.take(4)}••••${clean.takeLast(4)}"
}

interface KeyVaultStorage {
    fun loadRaw(): String?
    fun saveRaw(payload: String)
}

class AndroidKeystoreVaultStorage(context: Context) : KeyVaultStorage {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun loadRaw(): String? {
        val encoded = prefs.getString(PREFS_PAYLOAD_KEY, null) ?: return null
        return runCatching {
            if (encoded.startsWith("ENC1:")) {
                decryptWithKeystore(encoded.removePrefix("ENC1:"))
            } else {
                encoded
            }
        }.getOrElse { err ->
            Log.w(TAG, "Failed to decrypt key vault: ${err.message}")
            null
        }
    }

    override fun saveRaw(payload: String) {
        val stored = runCatching {
            "ENC1:" + encryptWithKeystore(payload)
        }.getOrElse { err ->
            Log.w(TAG, "Keystore unavailable, falling back to private prefs: ${err.message}")
            payload
        }
        prefs.edit().putString(PREFS_PAYLOAD_KEY, stored).apply()
    }

    private fun getOrCreateAesKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = (keyStore.getEntry(KEYSTORE_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEYSTORE_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encryptWithKeystore(plainText: String): String {
        val cipher = Cipher.getInstance(AES_GCM_MODE)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateAesKey())
        val iv = cipher.iv
        val cipherBytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(1 + iv.size + cipherBytes.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(cipherBytes, 0, combined, 1 + iv.size, cipherBytes.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decryptWithKeystore(encoded: String): String {
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        val ivLen = combined[0].toInt() and 0xFF
        val iv = combined.copyOfRange(1, 1 + ivLen)
        val cipherBytes = combined.copyOfRange(1 + ivLen, combined.size)
        val cipher = Cipher.getInstance(AES_GCM_MODE)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateAesKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
    }
}

class ApiKeyPoolManager(
    private val storage: KeyVaultStorage,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    constructor(context: Context) : this(AndroidKeystoreVaultStorage(context))

    private val mutex = Mutex()
    private var roundRobinCursor = 0

    private val _keys = MutableStateFlow<List<ApiKeyEntry>>(loadFromVault())
    val keys: StateFlow<List<ApiKeyEntry>> = _keys.asStateFlow()

    fun currentSummary(nowMs: Long = clockMs()): ApiKeyPoolSummary {
        val list = _keys.value
        val enabled = list.filter { it.isEnabled }
        return ApiKeyPoolSummary(
            totalCount = list.size,
            enabledCount = enabled.size,
            readyCount = enabled.count { it.isAvailableAt(nowMs) },
            cooldownCount = enabled.count { it.status != ApiKeyStatus.INVALID && it.cooldownUntilMs > nowMs },
            invalidCount = enabled.count { it.status == ApiKeyStatus.INVALID }
        )
    }

    fun activeConcurrencyLimit(): Int {
        val ready = currentSummary().readyCount
        return ready.coerceIn(1, 4)
    }

    fun hasAnyEnabledKey(): Boolean = _keys.value.any { it.isEnabled }

    suspend fun addKeys(rawInput: String, customLabel: String = ""): Int = mutex.withLock {
        val parsed = rawInput.split('\n', ',', ';', ' ')
            .map { it.trim() }
            .filter { it.length >= 16 }
            .distinct()
        if (parsed.isEmpty()) return@withLock 0

        val current = _keys.value.toMutableList()
        var added = 0
        parsed.forEach { keyStr ->
            val exists = current.any { it.apiKey == keyStr }
            if (!exists) {
                val indexNum = current.size + 1
                val label = when {
                    customLabel.isNotBlank() && parsed.size == 1 -> customLabel.trim()
                    customLabel.isNotBlank() -> "${customLabel.trim()} #$indexNum"
                    else -> "API Key #$indexNum"
                }
                current += ApiKeyEntry(
                    label = label,
                    apiKey = keyStr,
                    isEnabled = true,
                    status = ApiKeyStatus.READY
                )
                added++
            }
        }
        if (added > 0) {
            _keys.value = current
            persistToVault(current)
        }
        added
    }

    suspend fun updateKey(id: String, newLabel: String, newKey: String): Boolean = mutex.withLock {
        val cleanKey = newKey.trim()
        if (cleanKey.length < 16) return@withLock false
        val next = _keys.value.map { entry ->
            if (entry.id == id) {
                val keyChanged = entry.apiKey != cleanKey
                entry.copy(
                    label = newLabel.trim().ifBlank { entry.label },
                    apiKey = cleanKey,
                    status = if (keyChanged) ApiKeyStatus.READY else entry.status,
                    cooldownUntilMs = if (keyChanged) 0L else entry.cooldownUntilMs,
                    lastError = if (keyChanged) null else entry.lastError
                )
            } else entry
        }
        _keys.value = next
        persistToVault(next)
        true
    }

    suspend fun toggleKey(id: String, enabled: Boolean) = mutex.withLock {
        val next = _keys.value.map { entry ->
            if (entry.id == id) {
                entry.copy(
                    isEnabled = enabled,
                    status = if (enabled && entry.status == ApiKeyStatus.INVALID) ApiKeyStatus.READY else entry.status,
                    cooldownUntilMs = if (enabled) 0L else entry.cooldownUntilMs,
                    lastError = if (enabled) null else entry.lastError
                )
            } else entry
        }
        _keys.value = next
        persistToVault(next)
    }

    suspend fun removeKey(id: String) = mutex.withLock {
        val next = _keys.value.filterNot { it.id == id }
        _keys.value = next
        persistToVault(next)
    }

    suspend fun clearAllCooldowns() = mutex.withLock {
        val next = _keys.value.map { entry ->
            if (entry.isEnabled) {
                entry.copy(status = ApiKeyStatus.READY, cooldownUntilMs = 0L, lastError = null)
            } else entry
        }
        _keys.value = next
        persistToVault(next)
    }

    suspend fun setKeyTesting(id: String) = mutex.withLock {
        _keys.value = _keys.value.map {
            if (it.id == id) it.copy(status = ApiKeyStatus.TESTING, lastError = null) else it
        }
    }

    suspend fun recordTestResult(id: String, valid: Boolean, message: String? = null) = mutex.withLock {
        val next = _keys.value.map { entry ->
            if (entry.id == id) {
                entry.copy(
                    status = if (valid) ApiKeyStatus.READY else ApiKeyStatus.INVALID,
                    cooldownUntilMs = 0L,
                    lastError = if (valid) null else (message ?: "API key test failed")
                )
            } else entry
        }
        _keys.value = next
        persistToVault(next)
    }

    /**
     * Picks the next available key using round-robin load balancing across non-cooling keys.
     * Refreshes expired cooldowns automatically.
     */
    suspend fun acquireKey(excludedIds: Set<String> = emptySet()): ApiKeyEntry? = mutex.withLock {
        val now = clockMs()
        val refreshed = _keys.value.map { entry ->
            if (entry.status == ApiKeyStatus.COOLDOWN && entry.cooldownUntilMs <= now) {
                entry.copy(status = ApiKeyStatus.READY, cooldownUntilMs = 0L, lastError = null)
            } else entry
        }

        val candidates = refreshed.filter { it.isAvailableAt(now) && it.id !in excludedIds }
        if (candidates.isEmpty()) {
            _keys.value = refreshed
            return@withLock null
        }

        val selected = candidates[roundRobinCursor % candidates.size]
        roundRobinCursor = (roundRobinCursor + 1) % Int.MAX_VALUE

        _keys.value = refreshed.map { entry ->
            if (entry.id == selected.id) {
                entry.copy(
                    status = ApiKeyStatus.ACTIVE,
                    requestCount = entry.requestCount + 1
                )
            } else entry
        }
        selected
    }

    suspend fun markSuccess(id: String) = mutex.withLock {
        val now = clockMs()
        _keys.value = _keys.value.map { entry ->
            if (entry.id == id) {
                val restoredStatus = if (entry.cooldownUntilMs > now) ApiKeyStatus.COOLDOWN else ApiKeyStatus.READY
                entry.copy(
                    status = restoredStatus,
                    lastError = null,
                    successCount = entry.successCount + 1
                )
            } else entry
        }
    }

    suspend fun markCooldown(id: String, cooldownMs: Long, reason: String) = mutex.withLock {
        val until = clockMs() + cooldownMs.coerceIn(5_000L, 180_000L)
        _keys.value = _keys.value.map { entry ->
            if (entry.id == id) {
                entry.copy(
                    status = ApiKeyStatus.COOLDOWN,
                    cooldownUntilMs = until,
                    lastError = reason.take(140)
                )
            } else entry
        }
    }

    suspend fun markInvalid(id: String, reason: String) = mutex.withLock {
        val next = _keys.value.map { entry ->
            if (entry.id == id) {
                entry.copy(
                    status = ApiKeyStatus.INVALID,
                    cooldownUntilMs = 0L,
                    lastError = reason.take(140)
                )
            } else entry
        }
        _keys.value = next
        persistToVault(next)
    }

    suspend fun earliestCooldownRemainingMs(): Long = mutex.withLock {
        val now = clockMs()
        val diffs = _keys.value
            .filter { it.isEnabled && it.status == ApiKeyStatus.COOLDOWN && it.cooldownUntilMs > now }
            .map { it.cooldownUntilMs - now }
        diffs.minOrNull() ?: 0L
    }

    private fun loadFromVault(): List<ApiKeyEntry> {
        val raw = storage.loadRaw() ?: return emptyList()
        return runCatching {
            raw.lineSequence()
                .map { it.trim() }
                .filter { it.startsWith("V1\t") }
                .mapIndexedNotNull { idx, line ->
                    val parts = line.split('\t')
                    if (parts.size < 5) return@mapIndexedNotNull null
                    val id = decodeHexUtf8(parts[1]).ifBlank { UUID.randomUUID().toString() }
                    val label = decodeHexUtf8(parts[2]).ifBlank { "API Key #${idx + 1}" }
                    val key = decodeHexUtf8(parts[3]).trim()
                    if (key.isBlank()) return@mapIndexedNotNull null
                    val enabled = parts[4] != "0"
                    ApiKeyEntry(
                        id = id,
                        label = label,
                        apiKey = key,
                        isEnabled = enabled,
                        status = ApiKeyStatus.READY
                    )
                }
                .toList()
        }.getOrDefault(emptyList())
    }

    private fun persistToVault(list: List<ApiKeyEntry>) {
        val serialized = list.joinToString("\n") { entry ->
            listOf(
                "V1",
                encodeHexUtf8(entry.id),
                encodeHexUtf8(entry.label),
                encodeHexUtf8(entry.apiKey),
                if (entry.isEnabled) "1" else "0"
            ).joinToString("\t")
        }
        storage.saveRaw(serialized)
    }

    private fun encodeHexUtf8(value: String): String {
        val bytes = value.toByteArray(Charsets.UTF_8)
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append("0123456789abcdef"[v ushr 4])
            sb.append("0123456789abcdef"[v and 0x0F])
        }
        return sb.toString()
    }

    private fun decodeHexUtf8(hex: String): String {
        if (hex.length % 2 != 0) return ""
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            val hi = hex[i * 2].digitToIntOrNull(16) ?: return ""
            val lo = hex[i * 2 + 1].digitToIntOrNull(16) ?: return ""
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return String(out, Charsets.UTF_8)
    }
}
