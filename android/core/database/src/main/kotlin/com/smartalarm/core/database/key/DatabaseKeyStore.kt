package com.smartalarm.core.database.key

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Supplies the SQLCipher passphrase (D6 "Encryption"). */
interface DatabaseKeyStore {
    /** Returns the passphrase, creating it on first use. Never logged. */
    fun passphrase(): ByteArray

    /** Deletes the passphrase and its wrapping key ("Delete all my data", D10). */
    fun destroy()
}

/**
 * A random 32-byte passphrase, wrapped with an AES-GCM key that never leaves the Android Keystore. The wrapped
 * blob lives in credential-encrypted, no-backup storage, so the database opens only after the first unlock.
 * Alarms are re-armed before unlock from the device-protected JSON mirror instead (D6, D10).
 */
class AndroidKeystoreDatabaseKeyStore(context: Context) : DatabaseKeyStore {
    private val file = AtomicFile(File(context.noBackupFilesDir, WRAPPED_KEY_FILE))

    @Synchronized
    override fun passphrase(): ByteArray {
        val existing = runCatching { file.readFully() }.getOrNull()
        if (existing != null && existing.size > IV_LENGTH) return unwrap(existing)
        val passphrase = ByteArray(PASSPHRASE_LENGTH).also { SecureRandom().nextBytes(it) }
        val wrapped = wrap(passphrase)
        val out = file.startWrite()
        try {
            out.write(wrapped)
            file.finishWrite(out)
        } catch (e: java.io.IOException) {
            file.failWrite(out)
            throw e
        }
        return passphrase
    }

    @Synchronized
    override fun destroy() {
        file.delete()
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (keyStore.containsAlias(KEY_ALIAS)) keyStore.deleteEntry(KEY_ALIAS)
    }

    private fun wrappingKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_SIZE_BITS)
                .build()
        )
        return generator.generateKey()
    }

    private fun wrap(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, wrappingKey())
        val iv = cipher.iv
        check(iv.size == IV_LENGTH) { "unexpected IV length" }
        return iv + cipher.doFinal(plain)
    }

    private fun unwrap(blob: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val spec = GCMParameterSpec(TAG_LENGTH_BITS, blob, 0, IV_LENGTH)
        cipher.init(Cipher.DECRYPT_MODE, wrappingKey(), spec)
        return cipher.doFinal(blob, IV_LENGTH, blob.size - IV_LENGTH)
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "smartalarm_db_wrap_v1"
        const val WRAPPED_KEY_FILE = "db_key.v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val PASSPHRASE_LENGTH = 32
        const val KEY_SIZE_BITS = 256
        const val IV_LENGTH = 12
        const val TAG_LENGTH_BITS = 128
    }
}
