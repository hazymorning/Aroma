package app.aroma.data.secret

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface SecretCipher {
    fun encrypt(plain: ByteArray): ByteArray

    fun decrypt(data: ByteArray): ByteArray
}

/** [value] as encrypted JSON in Base64. Keystore calls go through another process and can be slow, so this runs on IO. */
suspend fun <T> SecretCipher.seal(value: T, serializer: KSerializer<T>): String =
    withContext(Dispatchers.IO) {
        Base64.encodeToString(encrypt(Sealed.encodeToString(serializer, value).encodeToByteArray()), Base64.NO_WRAP)
    }

/** The value [seal] stored; null if it cannot be read, e.g. once the Keystore key is gone. */
suspend fun <T> SecretCipher.open(sealed: String, serializer: KSerializer<T>): T? =
    withContext(Dispatchers.IO) {
        runCatching { Sealed.decodeFromString(serializer, decrypt(Base64.decode(sealed, Base64.NO_WRAP)).decodeToString()) }.getOrNull()
    }

private val Sealed = Json { ignoreUnknownKeys = true }

/** AES-GCM with a key that never leaves the Android Keystore. Output is IV followed by ciphertext. */
class KeystoreCipher : SecretCipher {
    private val keyStore by lazy { KeyStore.getInstance(KEYSTORE).apply { load(null) } }

    private fun key(): SecretKey {
        (keyStore.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec
                .Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    override fun encrypt(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        return cipher.iv + cipher.doFinal(plain)
    }

    override fun decrypt(data: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 0, IV_SIZE))
        return cipher.doFinal(data, IV_SIZE, data.size - IV_SIZE)
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "aroma_session"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
    }
}
