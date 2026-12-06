package app.aroma.testing

import app.aroma.data.secret.SecretCipher

/** Replaces the Keystore, which tests lack, with no encryption. */
object PlainCipher : SecretCipher {
    override fun encrypt(plain: ByteArray) = plain

    override fun decrypt(data: ByteArray) = data
}
