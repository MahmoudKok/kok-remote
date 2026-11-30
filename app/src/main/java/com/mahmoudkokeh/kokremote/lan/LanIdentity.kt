package com.mahmoudkokeh.kokremote.lan

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.GeneralSecurityException
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.ProviderException
import java.security.Signature
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer

internal class LanIdentity(val publicKey: String, private val signBytes: (ByteArray) -> ByteArray) {
    fun sign(transcript: String): String {
        val signature = signBytes(transcript.toByteArray(Charsets.UTF_8))
        check(signature.size == 64)
        return base64Url(signature)
    }
}

internal class LanIdentityStore(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "kok-lan-ed25519-v1"))
    private val directAlias = "kok.lan.ed25519.v1"
    private val wrappingAlias = "kok.lan.ed25519.aes.v1"
    private val associatedData = "Kok Remote LAN client identity v1".toByteArray(Charsets.UTF_8)
    private val edSpkiPrefix = byteArrayOf(0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00)

    @Synchronized
    fun load(): LanIdentity {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (file.baseFile.exists() || File(file.baseFile.path + ".bak").exists()) {
            val key = store.getKey(wrappingAlias, null) as? SecretKey
                ?: throw LanFailure("identity_unavailable")
            return wrapped(key, file.readFully())
        }
        if (store.containsAlias(directAlias)) {
            val entry = store.getEntry(directAlias, null) as KeyStore.PrivateKeyEntry
            return direct(entry.privateKey, entry.certificate.publicKey.encoded)
        }
        try {
            val generator = KeyPairGenerator.getInstance("Ed25519", "AndroidKeyStore")
            generator.initialize(KeyGenParameterSpec.Builder(directAlias, KeyProperties.PURPOSE_SIGN)
                .setDigests(KeyProperties.DIGEST_NONE).build())
            val pair = generator.generateKeyPair()
            return direct(pair.private, pair.public.encoded).also { it.sign("Kok Remote identity capability check") }
        } catch (_: GeneralSecurityException) {
            if (store.containsAlias(directAlias)) store.deleteEntry(directAlias)
        } catch (_: ProviderException) {
            if (store.containsAlias(directAlias)) store.deleteEntry(directAlias)
        }

        val key = (store.getKey(wrappingAlias, null) as? SecretKey) ?: KeyGenerator
            .getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
                init(KeyGenParameterSpec.Builder(wrappingAlias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            }.generateKey()
        val seed = randomBytes(32)
        val record = try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
            check(cipher.iv.size == 12)
            cipher.updateAAD(associatedData)
            cipher.iv + cipher.doFinal(seed)
        } finally {
            seed.fill(0)
        }
        val output = file.startWrite()
        try {
            output.write(record)
            file.finishWrite(output)
        } catch (error: Exception) {
            file.failWrite(output)
            throw error
        }
        return wrapped(key, record)
    }

    private fun direct(key: PrivateKey, spki: ByteArray): LanIdentity {
        if (spki.size != edSpkiPrefix.size + 32 ||
            !spki.copyOfRange(0, edSpkiPrefix.size).contentEquals(edSpkiPrefix)) {
            throw GeneralSecurityException("Unexpected Ed25519 public key encoding")
        }
        return LanIdentity(base64Url(spki.copyOfRange(edSpkiPrefix.size, spki.size))) { message ->
            Signature.getInstance("Ed25519").run {
                initSign(key)
                update(message)
                sign()
            }
        }
    }

    private fun wrapped(key: SecretKey, record: ByteArray): LanIdentity {
        require(record.size == 12 + 32 + 16)
        fun decrypt(): ByteArray {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, record, 0, 12))
            cipher.updateAAD(associatedData)
            return cipher.doFinal(record, 12, record.size - 12)
        }
        val seed = decrypt()
        val publicKey = try {
            Ed25519PrivateKeyParameters(seed).generatePublicKey().encoded
        } finally {
            seed.fill(0)
        }
        return LanIdentity(base64Url(publicKey)) { message ->
            val privateSeed = decrypt()
            try {
                Ed25519Signer().apply {
                    init(true, Ed25519PrivateKeyParameters(privateSeed))
                    update(message, 0, message.size)
                }.generateSignature()
            } finally {
                privateSeed.fill(0)
            }
        }
    }
}
