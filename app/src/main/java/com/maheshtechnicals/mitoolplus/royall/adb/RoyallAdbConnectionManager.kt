package com.maheshtechnicals.mitoolplus.royall.adb

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import io.github.muntashirakon.adb.AdbStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.math.BigInteger
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.Certificate
import java.util.Date
import java.util.concurrent.TimeUnit
import javax.security.auth.x500.X500Principal

/**
 * Network ADB session owner for Royall Tools.
 *
 * This intentionally does not use UsbHub or the existing USB ADB transport.
 * Keep this singleton alive for the process lifetime so the Android Keystore
 * identity remains stable and paired devices can remember this host.
 */
class RoyallAdbConnectionManager private constructor(context: Context) : AbsAdbConnectionManager() {

    private val identity = RoyallAdbIdentity.load(context.applicationContext)

    init {
        setApi(Build.VERSION.SDK_INT)
        setTimeout(18, TimeUnit.SECONDS)
    }

    override fun getPrivateKey(): PrivateKey = identity.privateKey

    override fun getCertificate(): Certificate = identity.certificate

    override fun getDeviceName(): String = "Royall ADB"

    fun connected(): Boolean = isConnected()

    suspend fun pairWireless(host: String, pairingPort: Int, pairingCode: String): String =
        withContext(Dispatchers.IO) {
            val cleanHost = validateHost(host)
            require(pairingPort in 1..65535) { "Enter a valid pairing port." }
            require(pairingCode.matches(Regex("\\d{6}"))) { "Enter the six-digit pairing code." }

            disconnectQuietly()
            val paired = superPair(cleanHost, pairingPort, pairingCode)
            if (!paired) throw IOException("ADB pairing was not completed.")
            "Paired with $cleanHost:$pairingPort. Now connect using the separate ADB connect port."
        }

    suspend fun connectToDevice(host: String, port: Int): String = withContext(Dispatchers.IO) {
        val cleanHost = validateHost(host)
        require(port in 1..65535) { "Enter a valid ADB port." }

        disconnectQuietly()
        val connected = superConnect(cleanHost, port)
        if (!connected && !isConnected()) {
            throw IOException("ADB connection was rejected by $cleanHost:$port.")
        }
        "Connected to $cleanHost:$port"
    }

    suspend fun executeShellCommand(command: String): String = withContext(Dispatchers.IO) {
        require(command.isNotBlank()) { "Command cannot be empty." }
        require(command.length <= 512 && !command.contains('\u0000')) { "Command is too long or invalid." }
        if (!isConnected()) throw IOException("Connect an ADB device first.")

        val stream: AdbStream = openStream("shell:$command")
        try {
            BufferedReader(InputStreamReader(stream.openInputStream(), StandardCharsets.UTF_8)).use { reader ->
                val result = StringBuilder()
                val buffer = CharArray(2048)
                while (true) {
                    val count = reader.read(buffer)
                    if (count < 0) break
                    if (count == 0) continue
                    val remaining = 24000 - result.length
                    if (remaining <= 0) break
                    result.append(buffer, 0, minOf(count, remaining))
                    if (result.length >= 24000) break
                }
                result.toString().trim().ifBlank { "(no output)" }
            }
        } finally {
            runCatching { stream.close() }
        }
    }

    suspend fun disconnectSession() = withContext(Dispatchers.IO) {
        disconnect()
    }

    private fun superPair(host: String, port: Int, code: String): Boolean =
        super.pair(host, port, code)

    private fun superConnect(host: String, port: Int): Boolean =
        super.connect(host, port)

    private fun disconnectQuietly() {
        if (isConnected()) {
            runCatching { disconnect() }
        }
    }

    private fun validateHost(raw: String): String {
        val host = raw.trim().removePrefix("[").removeSuffix("]")
        require(host.isNotBlank() && host.length <= 253 && !host.contains(' ')) {
            "Enter a device IP address or hostname."
        }
        return host
    }

    companion object {
        @Volatile
        private var instance: RoyallAdbConnectionManager? = null

        fun getInstance(context: Context): RoyallAdbConnectionManager =
            instance ?: synchronized(this) {
                instance ?: RoyallAdbConnectionManager(context).also { instance = it }
            }
    }
}

private data class RoyallAdbIdentity(
    val privateKey: PrivateKey,
    val certificate: Certificate
) {
    companion object {
        private const val KEY_ALIAS = "royall_adb_host_rsa_v1"
        private const val KEYSTORE = "AndroidKeyStore"

        fun load(context: Context): RoyallAdbIdentity {
            val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
            val existingKey = store.getKey(KEY_ALIAS, null) as? PrivateKey
            val existingCertificate = store.getCertificate(KEY_ALIAS)
            if (existingKey != null && existingCertificate != null) {
                return RoyallAdbIdentity(existingKey, existingCertificate)
            }

            val now = System.currentTimeMillis()
            val generator = java.security.KeyPairGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_RSA,
                KEYSTORE
            )
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
            )
                .setKeySize(2048)
                .setDigests(
                    KeyProperties.DIGEST_SHA1,
                    KeyProperties.DIGEST_SHA256,
                    KeyProperties.DIGEST_SHA512
                )
                .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)
                .setCertificateSubject(X500Principal("CN=Royall ADB Host"))
                .setCertificateSerialNumber(BigInteger.valueOf(now.coerceAtLeast(1L)))
                .setCertificateNotBefore(Date(now - 60_000L))
                .setCertificateNotAfter(Date(now + 10L * 365 * 24 * 60 * 60 * 1000))
                .build()

            generator.initialize(spec)
            generator.generateKeyPair()

            val key = store.getKey(KEY_ALIAS, null) as? PrivateKey
                ?: throw IllegalStateException("Could not load the Royall ADB private key.")
            val certificate = store.getCertificate(KEY_ALIAS)
                ?: throw IllegalStateException("Could not load the Royall ADB certificate.")
            return RoyallAdbIdentity(key, certificate)
        }
    }
}
