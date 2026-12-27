package io.github.debridread.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import io.github.debridread.network.StandaloneConfig
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

interface SecretCodec {
    fun encrypt(plaintext: ByteArray): ByteArray
    fun decrypt(ciphertext: ByteArray): ByteArray
}

/** Android Keystore AES/GCM/NoPadding codec keeping secrets out of Room/DataStore/SavedState. */
class AndroidKeystoreCodec(private val alias: String = "debridread-config-key") : SecretCodec {
    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply { init(spec) }
            .generateKey()
    }

    override fun encrypt(plaintext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        return cipher.iv + cipher.doFinal(plaintext)
    }

    override fun decrypt(ciphertext: ByteArray): ByteArray {
        require(ciphertext.size > 12) { "Données chiffrées invalides." }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, ciphertext.copyOfRange(0, 12)))
        return cipher.doFinal(ciphertext.copyOfRange(12, ciphertext.size))
    }
}

/** Encrypted config record stored inside noBackupFilesDir (never backed up in plaintext). */
class ConnectionStore(
    context: Context,
    private val codec: SecretCodec = AndroidKeystoreCodec(),
) {
    private val file = File(context.noBackupFilesDir, "connection.enc")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Synchronized
    fun read(): StandaloneConfig {
        if (!file.exists()) return StandaloneConfig()
        return try {
            val encrypted = AtomicFile(file).readFully()
            val plaintext = codec.decrypt(encrypted).toString(Charsets.UTF_8)
            json.decodeFromString<StandaloneConfig>(plaintext)
        } catch (_: Exception) {
            StandaloneConfig()
        }
    }

    @Synchronized
    fun save(config: StandaloneConfig) {
        file.parentFile?.mkdirs()
        val plaintext = json.encodeToString(config).toByteArray(Charsets.UTF_8)
        val encrypted = codec.encrypt(plaintext)
        val atomic = AtomicFile(file)
        val stream = atomic.startWrite()
        try {
            stream.write(encrypted)
            atomic.finishWrite(stream)
        } catch (e: Exception) {
            atomic.failWrite(stream)
            throw e
        }
    }

    @Synchronized
    fun clear() {
        AtomicFile(file).delete()
    }
}
