package de.meshcore.pocketmonitor.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal enum class ServerKind { REPEATER, ROOM }

internal data class ServerCredentialTarget(val companion: String, val server: String, val kind: ServerKind) {
    init {
        require(companion.matches(fullKey) && server.matches(fullKey))
    }

    fun binding(): ByteArray =
        "PocketMonitor/server-password/1/${kind.name}/${companion.uppercase()}/${server.uppercase()}".encodeToByteArray()

    private companion object {
        val fullKey = Regex("[0-9a-fA-F]{64}")
    }
}

internal object ServerPasswordCipher {
    const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val VERSION: Byte = 1
    private const val IV_BYTES = 12
    private const val TAG_BYTES = 16
    private const val MAX_PASSWORD_BYTES = 15
    val recordSizes = (1 + IV_BYTES + TAG_BYTES + 1)..(1 + IV_BYTES + TAG_BYTES + MAX_PASSWORD_BYTES)

    fun encrypt(key: SecretKey, target: ServerCredentialTarget, password: String): ByteArray {
        val cleartext = password.encodeToByteArray()
        try {
            require(cleartext.size in 1..MAX_PASSWORD_BYTES && '\u0000' !in password)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            check(cipher.iv.size == IV_BYTES)
            cipher.updateAAD(target.binding())
            return byteArrayOf(VERSION) + cipher.iv + cipher.doFinal(cleartext)
        } finally {
            cleartext.fill(0)
        }
    }

    fun decrypt(key: SecretKey, target: ServerCredentialTarget, record: ByteArray): String {
        require(record.size in recordSizes && record[0] == VERSION)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BYTES * 8, record, 1, IV_BYTES))
        cipher.updateAAD(target.binding())
        val cleartext = cipher.doFinal(record, 1 + IV_BYTES, record.size - 1 - IV_BYTES)
        return try {
            cleartext.decodeToString(throwOnInvalidSequence = true)
        } finally {
            cleartext.fill(0)
        }
    }
}

internal class ServerPasswords(context: Context) {
    private val directory = File(context.noBackupFilesDir, "server-passwords")
    private val mutex = Mutex()

    suspend fun load(target: ServerCredentialTarget): String? = mutex.withLock {
        withContext(Dispatchers.IO) {
            val file = file(target)
            val record = try {
                file.openRead().use {
                    check(it.channel.size() in ServerPasswordCipher.recordSizes.first.toLong()..
                        ServerPasswordCipher.recordSizes.last.toLong())
                    it.readBytes()
                }
            } catch (missing: FileNotFoundException) {
                if (file.baseFile.exists()) throw missing
                return@withContext null
            }
            val key = checkNotNull(keyStore().getKey(KEY_ALIAS, null) as? SecretKey)
            ServerPasswordCipher.decrypt(key, target, record)
        }
    }

    suspend fun save(target: ServerCredentialTarget, password: String) = mutex.withLock {
        withContext(Dispatchers.IO) {
            val key = keyStore().getKey(KEY_ALIAS, null) as? SecretKey ?: generateKey()
            val record = ServerPasswordCipher.encrypt(key, target, password)
            val file = file(target)
            val stream = file.startWrite()
            try {
                stream.write(record)
                file.finishWrite(stream)
            } catch (failure: Exception) {
                file.failWrite(stream)
                throw failure
            }
            check(file.readFully().contentEquals(record))
        }
    }

    suspend fun delete(target: ServerCredentialTarget) = mutex.withLock {
        withContext(Dispatchers.IO) {
            val file = file(target)
            file.delete()
            check(!file.baseFile.exists())
        }
    }

    private fun file(target: ServerCredentialTarget): AtomicFile {
        val name = MessageDigest.getInstance("SHA-256").digest(target.binding()).toHexString()
        return AtomicFile(File(directory, name))
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }

    private fun generateKey(): SecretKey = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE)
        .apply {
            init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build())
        }.generateKey()

    private companion object {
        const val ANDROID_KEY_STORE = "AndroidKeyStore"
        const val KEY_ALIAS = "PocketMonitor.ServerPasswords.v1"
    }
}
