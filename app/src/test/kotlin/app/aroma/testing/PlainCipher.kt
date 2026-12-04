package app.aroma.testing

import app.aroma.data.secret.SecretCipher

/** Stands in for the Keystore, which a test does not have: what it keeps stays as it is. */
object PlainCipher : SecretCipher {
    override fun encrypt(plain: ByteArray) = plain

    override fun decrypt(data: ByteArray) = data
}
