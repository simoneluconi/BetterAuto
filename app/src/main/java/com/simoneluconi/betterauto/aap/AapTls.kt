package com.simoneluconi.betterauto.aap

import android.annotation.SuppressLint
import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import javax.net.ssl.KeyManager
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLEngineResult.HandshakeStatus
import javax.net.ssl.SSLEngineResult.Status
import javax.net.ssl.X509TrustManager

/** Why PEM text holds no usable identity: [problem] to tell the user in their language, the message for the log. */
class IdentityException(val problem: Problem, message: String) : GeneralSecurityException(message) {
    enum class Problem { OLD_FORMAT, ENCRYPTED, NO_KEY, NO_CERTIFICATE, NO_MATCH, SEVERAL, PKCS12 }
}

/**
 * TLS tunnelled inside AAP messages. The phone is the TLS server, the head unit
 * the client (aasdk calls SSL_set_connect_state). Handshake records travel in
 * MESSAGE_ENCAPSULATED_SSL, afterwards every encrypted frame holds TLS records.
 *
 * Certificate: the one [PhoneIdentity] picks (kept in the app's data, else the PEM files in assets/, found by
 * content). aasdk-based head units do not verify it (SSL_VERIFY_NONE); factory head units do.
 */
class AapTls(pem: Collection<String>) {
    private val engine: SSLEngine
    private var netIn: ByteBuffer = ByteBuffer.allocate(0)

    var handshakeComplete = false
        private set

    init {
        val sslContext = SSLContext.getInstance("TLS")
        sslContext.init(loadKeyManagers(pem), arrayOf(AcceptAnyHeadUnit), null)
        engine = sslContext.createSSLEngine().apply {
            useClientMode = false
            wantClientAuth = true // only to log the head unit certificate
            enabledProtocols = arrayOf("TLSv1.2")
        }
        engine.beginHandshake()
    }

    /** Feeds handshake bytes from the head unit and returns the bytes to answer with (possibly empty). */
    fun handshake(input: ByteArray): ByteArray {
        netIn = ByteBuffer.allocate(netIn.remaining() + input.size).put(netIn).put(input).flip() as ByteBuffer
        val out = ByteArrayOutputStream()
        val appScratch = ByteBuffer.allocate(engine.session.applicationBufferSize)
        val netOut = ByteBuffer.allocate(engine.session.packetBufferSize)

        while (true) {
            when (engine.handshakeStatus) {
                HandshakeStatus.NEED_UNWRAP -> {
                    val result = engine.unwrap(netIn, appScratch)
                    if (result.status == Status.BUFFER_UNDERFLOW) break // wait for the next message
                    if (result.status != Status.OK) throw IOException("TLS handshake unwrap: ${result.status}")
                }
                HandshakeStatus.NEED_WRAP -> {
                    netOut.clear()
                    val result = engine.wrap(EMPTY, netOut)
                    if (result.status != Status.OK) throw IOException("TLS handshake wrap: ${result.status}")
                    out.write(netOut.array(), 0, netOut.position())
                }
                HandshakeStatus.NEED_TASK -> {
                    var task = engine.delegatedTask
                    while (task != null) {
                        task.run()
                        task = engine.delegatedTask
                    }
                }
                else -> {
                    handshakeComplete = true
                    break
                }
            }
        }
        return out.toByteArray()
    }

    /** Record overhead, known once the handshake is done (before it no record is sealed). */
    private val packetBufferSize by lazy { engine.session.packetBufferSize }
    private var plainIn: ByteBuffer = ByteBuffer.allocate(0)

    /** Room [encrypt] needs in its output for [plainBytes]: a record per 16 KiB of plaintext. */
    fun sealedSize(plainBytes: Int): Int = packetBufferSize * (plainBytes / MAX_RECORD_PLAINTEXT + 1)

    /** Seals what remains in [srcs] (one frame's bytes, in pieces) as TLS records into [dst], from its position. */
    fun encrypt(srcs: Array<ByteBuffer>, dst: ByteBuffer) {
        while (srcs.any { it.hasRemaining() }) {
            val result = engine.wrap(srcs, dst)
            if (result.status != Status.OK) throw IOException("TLS wrap: ${result.status}")
            if (result.bytesConsumed() == 0) break
        }
    }

    /**
     * Opens the TLS records in [len] bytes of [data] from [off]. The plaintext is between position and limit
     * of the returned buffer, which the next call reuses.
     */
    fun decrypt(data: ByteArray, off: Int, len: Int): ByteBuffer {
        val src = ByteBuffer.wrap(data, off, len)
        var dst = plainIn
        if (dst.capacity() == 0) dst = ByteBuffer.allocate(engine.session.applicationBufferSize)
        dst.clear()
        while (src.hasRemaining()) {
            val result = engine.unwrap(src, dst)
            when (result.status) {
                Status.OK -> if (result.bytesConsumed() == 0) break
                // Several records in one frame: grow, keeping what is already open
                Status.BUFFER_OVERFLOW -> dst = ByteBuffer.allocate(dst.capacity() * 2).put(dst.flip() as ByteBuffer)
                else -> throw IOException("TLS unwrap: ${result.status}")
            }
        }
        plainIn = dst
        return dst.flip() as ByteBuffer
    }

    val protocol: String get() = engine.session.protocol

    fun describeSession(): String =
        "${engine.session.protocol} ${engine.session.cipherSuite}, head unit: ${peerName() ?: "no certificate"}"

    /** The head unit maker from its certificate (O=Volkswagen...), null before the handshake. */
    val peerOrganization: String? get() = peerName()?.let(::organizationOf)

    private fun peerName() =
        runCatching { (engine.session.peerCertificates.first() as X509Certificate).subjectX500Principal.name }.getOrNull()

    private fun loadKeyManagers(pem: Collection<String>): Array<KeyManager> {
        val (key, chain) = findIdentity(pem)
        val keyStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setKeyEntry("phone", key, KEY_PASSWORD, chain.toTypedArray())
        }
        return KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
            .apply { init(keyStore, KEY_PASSWORD) }
            .keyManagers
    }

    /** We are the phone: any car is welcome, its certificate is only logged. */
    @SuppressLint("CustomX509TrustManager", "TrustAllX509TrustManager")
    private object AcceptAnyHeadUnit : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    companion object {
        private val EMPTY: ByteBuffer = ByteBuffer.allocate(0)
        private const val MAX_RECORD_PLAINTEXT = 16 * 1024
        private val KEY_PASSWORD = "betterauto".toCharArray()

        private val PEM_EXTENSIONS = setOf("pem", "crt", "cer", "key")
        private val PEM_BLOCK = Regex("""-----BEGIN ([A-Z0-9 ]+)-----([\s\S]*?)-----END \1-----""")

        /** With the phone's identity: the one kept in the app's data, else the APK's ([PhoneIdentity]). */
        fun forPhone(context: Context) = AapTls(PhoneIdentity.pems(context))

        /** Every PEM file at the root of assets/, whatever its name: [findIdentity] tells them apart by content. */
        internal fun assetPems(context: Context) =
            context.assets.list("").orEmpty()
                .filter { it.substringAfterLast('.', "").lowercase() in PEM_EXTENSIONS }
                .map { name -> context.assets.open(name).bufferedReader().use { it.readText() } }

        /**
         * Whether the phone's certificate signs itself (our development one): only head units that do not check
         * it accept it, factory ones want one issued by Google. Null without a usable identity.
         */
        fun selfSigned(context: Context): Boolean? =
            runCatching { isSelfSigned(findIdentity(PhoneIdentity.pems(context)).second.first()) }.getOrNull()

        internal fun isSelfSigned(cert: X509Certificate): Boolean =
            cert.issuerX500Principal == cert.subjectX500Principal && runCatching { cert.verify(cert.publicKey) }.isSuccess

        /**
         * The phone's private key and its certificate chain (leaf first) from PEM text. Blocks are recognised
         * by their BEGIN line, so a file may hold the key, the certificates or both, in any order.
         */
        internal fun findIdentity(pem: Collection<String>): Pair<PrivateKey, List<X509Certificate>> {
            val blocks = pem.flatMap { text -> PEM_BLOCK.findAll(text).map { it.groupValues[1] to it.groupValues[2] } }
            blocks.firstOrNull { it.first == "RSA PRIVATE KEY" || it.first == "EC PRIVATE KEY" }?.let {
                throw IdentityException(
                    IdentityException.Problem.OLD_FORMAT,
                    "The ${it.first} is in the old format: convert it with `openssl pkcs8 -topk8 -nocrypt`",
                )
            }
            if (blocks.any { it.first == "ENCRYPTED PRIVATE KEY" }) {
                throw IdentityException(IdentityException.Problem.ENCRYPTED, "The private key is password protected: export it without a password")
            }
            val factory = CertificateFactory.getInstance("X.509")
            val certificates = blocks.filter { it.first == "CERTIFICATE" }
                .map { factory.generateCertificate(base64(it.second).inputStream()) as X509Certificate }
            val keys = blocks.filter { it.first == "PRIVATE KEY" }.map { base64(it.second) }
            if (keys.isEmpty()) {
                throw IdentityException(IdentityException.Problem.NO_KEY, "No private key (BEGIN PRIVATE KEY) among the PEM files")
            }
            if (certificates.isEmpty()) {
                throw IdentityException(IdentityException.Problem.NO_CERTIFICATE, "No certificate (BEGIN CERTIFICATE) among the PEM files")
            }

            val pairs = keys.flatMap { der ->
                certificates.mapNotNull { cert -> privateKeyFor(cert, der)?.let { it to cert } }
            }
            val (key, leaf) = pairs.singleOrNull() ?: throw if (pairs.isEmpty()) {
                IdentityException(IdentityException.Problem.NO_MATCH, "No certificate matches the private key")
            } else {
                IdentityException(IdentityException.Problem.SEVERAL, "${pairs.size} key and certificate pairs found: keep only one")
            }
            // The rest of the chain, each certificate followed by its issuer
            val chain = mutableListOf(leaf)
            while (true) {
                val last = chain.last()
                if (last.issuerX500Principal == last.subjectX500Principal) break
                chain += certificates.firstOrNull { it !in chain && it.subjectX500Principal == last.issuerX500Principal } ?: break
            }
            return key to chain
        }

        /** The key, when it is the private half of [cert]: proven by a signature the certificate verifies. */
        private fun privateKeyFor(cert: X509Certificate, der: ByteArray): PrivateKey? = runCatching {
            val algorithm = cert.publicKey.algorithm
            val key = KeyFactory.getInstance(algorithm).generatePrivate(PKCS8EncodedKeySpec(der))
            val signature = if (algorithm == "EC") "SHA256withECDSA" else "SHA256with$algorithm"
            val probe = "betterauto".toByteArray()
            val signed = Signature.getInstance(signature).run { initSign(key); update(probe); sign() }
            val valid = Signature.getInstance(signature).run { initVerify(cert.publicKey); update(probe); verify(signed) }
            key.takeIf { valid }
        }.getOrNull()

        private fun base64(body: String): ByteArray = Base64.getMimeDecoder().decode(body.trim())

        /** O= of an RFC 2253 name such as "OU=09,O=Volkswagen,L=Wolfsburg". */
        internal fun organizationOf(name: String): String? = attributeOf(name, "O")

        /** One attribute (CN, O...) of an RFC 2253 name, unescaped; null when it has none. */
        internal fun attributeOf(name: String, attribute: String): String? =
            Regex("""(?:^|,)$attribute=((?:\\.|[^,\\])+)""").find(name)?.groupValues?.get(1)
                ?.replace(Regex("""\\(.)"""), "$1")?.trim()?.ifEmpty { null }
    }
}
