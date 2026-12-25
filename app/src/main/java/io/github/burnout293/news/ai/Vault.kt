package io.github.burnout293.news.ai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Keeps the key of the user's AI, encrypted with a key that never leaves the phone's secure hardware. */
class Vault(context: Context) {
    // Not in Android's backups either: see res/xml/data_extraction_rules.xml.
    private val file = File(context.noBackupFilesDir, "ai.key")

    /** False when the phone refuses to encrypt: the key is then not kept at all. */
    fun put(secret: String): Boolean = try {
        if (secret.isEmpty()) file.delete()
        else {
            val cipher = Cipher.getInstance(MODE).apply { init(Cipher.ENCRYPT_MODE, key()) }
            file.writeBytes(cipher.iv + cipher.doFinal(secret.encodeToByteArray()))
        }
        true
    } catch (e: GeneralSecurityException) {
        Log.e(TAG, "Key not kept", e)
        false
    } catch (e: IOException) {
        Log.e(TAG, "Key not kept", e)
        false
    }

    /** Empty when there is none. */
    fun get(): String = try {
        if (!file.exists()) "" else {
            val bytes = file.readBytes()
            val cipher = Cipher.getInstance(MODE).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV)) }
            cipher.doFinal(bytes, IV, bytes.size - IV).decodeToString()
        }
    } catch (e: GeneralSecurityException) {
        Log.w(TAG, "Key unreadable", e)
        ""
    } catch (e: IOException) {
        Log.w(TAG, "Key unreadable", e)
        ""
    }

    fun forget() {
        file.delete()
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(STORE).apply { load(null) }
        (store.getKey(NAME, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).run {
            init(
                KeyGenParameterSpec.Builder(NAME, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build(),
            )
            generateKey()
        }
    }

    private companion object {
        const val TAG = "Vault"
        const val STORE = "AndroidKeyStore"
        const val NAME = "ai"
        const val MODE = "AES/GCM/NoPadding"
        const val IV = 12
    }
}
