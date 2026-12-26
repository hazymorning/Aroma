package app.aroma.testing

import app.aroma.data.secret.SecretCipher

object PlainCipher : SecretCipher {
    override fun encrypt(plain: ByteArray) = plain

    override fun decrypt(data: ByteArray) = data
}
