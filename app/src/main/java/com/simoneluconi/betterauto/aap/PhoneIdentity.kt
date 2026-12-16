package com.simoneluconi.betterauto.aap

import android.content.Context
import androidx.core.content.edit
import com.simoneluconi.betterauto.BuildConfig
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.smarthome.SecretStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Base64

/**
 * The phone's TLS identity and where it comes from. One kept in the app's data (imported by the user from files
 * on the phone, or kept from an APK that carried its own) wins over the APK's: an update replaces the APK but
 * never the app's data, so it outlives an update to an APK without it (the public releases carry only our
 * self-signed development pair). The private key is stored encrypted with a Keystore key ([SecretStore]).
 */
object PhoneIdentity {
    enum class Source {
        /** Picked by the user from files on the phone. */
        IMPORTED,

        /** Carried by an APK built with its own certificate, kept in the app's data at its first start. */
        KEPT,

        /** The APK's own files, not kept: our development pair. */
        APK,
    }

    /** What the phone presents, for the settings: names from the certificate, its end of validity. */
    class Info(
        val source: Source,
        /** Our public self-signed development certificate: only head units that don't check it accept it. */
        val development: Boolean,
        val subject: String?,
        val issuer: String?,
        val notAfter: Long,
        val selfSigned: Boolean,
    )

    // Prefixed with the app's name: a library already keeps its own values under "phone_identity"
    private const val PREFS = "betterauto_phone_certificate"
    private const val KEY_SOURCE = "source"
    private const val KEY_SHA256 = "sha256"
    private const val SECRET_PEM = "pem"

    /** Largest file taken as a certificate or key: a PEM pair is a few KB. */
    const val MAX_FILE_BYTES = 64 * 1024

    /** The PEM text to start TLS with: the identity kept in the app's data, else the APK's files. */
    fun pems(context: Context): List<String> = stored(context)?.let(::listOf) ?: AapTls.assetPems(context)

    private fun stored(context: Context): String? {
        if (storedSource(context) == null) return null
        return secrets(context).get(SECRET_PEM)
            ?: null.also { EventLog.log("Phone certificate: the one kept in the app's data can't be read, the APK's is used") }
    }

    private fun storedSource(context: Context): Source? =
        prefs(context).getString(KEY_SOURCE, null)?.let { name -> Source.entries.firstOrNull { it.name == name } }

    /**
     * At every start: an APK built with its own certificate has it kept in the app's data, so an update to an APK
     * without it (the public releases) keeps working. Never over one the user imported; a newer own certificate
     * in the APK replaces an older kept one.
     */
    @Synchronized
    fun keepApkIdentity(context: Context) {
        val (key, chain) = runCatching { AapTls.findIdentity(AapTls.assetPems(context)) }.getOrNull() ?: return
        val apk = sha256(chain.first())
        // One kept but no longer readable (its Keystore key lost) counts as none: the APK's is kept again
        val readable = stored(context) != null
        val storedSha = if (readable) prefs(context).getString(KEY_SHA256, null) else null
        val source = if (readable) storedSource(context) else null
        if (!shouldKeep(apk, BuildConfig.DEV_CERTIFICATE_SHA256, storedSha, source)) return
        store(context, key, chain, Source.KEPT)
        EventLog.log("Phone certificate: the APK's own kept in the app's data (${describe(chain.first())})")
    }

    /** Whether the APK's identity ([apk], its certificate's SHA-256) should be kept over what is [stored]. */
    internal fun shouldKeep(apk: String, development: String, stored: String?, storedSource: Source?): Boolean =
        apk != development && storedSource != Source.IMPORTED && stored != apk

    /**
     * Imports the key and certificate from the files the user picked ([files], their bytes: PEM text, or a binary
     * certificate or PKCS#8 key). Throws [java.security.GeneralSecurityException] saying what is wrong.
     */
    @Synchronized
    fun import(context: Context, files: List<ByteArray>): Info {
        val (key, chain) = AapTls.findIdentity(files.map(::asPem))
        store(context, key, chain, Source.IMPORTED)
        EventLog.log("Phone certificate: imported (${describe(chain.first())})")
        return info(context) ?: throw IllegalStateException("The imported certificate can't be read back")
    }

    /** Forgets the identity kept in the app's data: the APK's is used again (kept again at the next start if its own). */
    @Synchronized
    fun remove(context: Context) {
        secrets(context).put(SECRET_PEM, null)
        prefs(context).edit {
            remove(KEY_SOURCE)
            remove(KEY_SHA256)
        }
        EventLog.log("Phone certificate: the one in the app's data removed, back to the APK's")
    }

    /** What the phone presents now; null when there is no usable identity at all. */
    fun info(context: Context): Info? {
        val source = storedSource(context)?.takeIf { stored(context) != null } ?: Source.APK
        val (_, chain) = runCatching { AapTls.findIdentity(pems(context)) }.getOrNull() ?: return null
        val leaf = chain.first()
        val subject = leaf.subjectX500Principal.name
        val issuer = leaf.issuerX500Principal.name
        return Info(
            source = source,
            development = sha256(leaf) == BuildConfig.DEV_CERTIFICATE_SHA256,
            subject = AapTls.attributeOf(subject, "CN") ?: AapTls.organizationOf(subject),
            issuer = AapTls.organizationOf(issuer) ?: AapTls.attributeOf(issuer, "CN"),
            notAfter = leaf.notAfter.time,
            selfSigned = AapTls.isSelfSigned(leaf),
        )
    }

    private fun store(context: Context, key: PrivateKey, chain: List<X509Certificate>, source: Source) {
        secrets(context).put(SECRET_PEM, encode(key, chain))
        prefs(context).edit {
            putString(KEY_SOURCE, source.name)
            putString(KEY_SHA256, sha256(chain.first()))
        }
    }

    /** Key and chain as one PEM text, which [AapTls.findIdentity] reads back. */
    internal fun encode(key: PrivateKey, chain: List<X509Certificate>): String =
        pem("PRIVATE KEY", key.encoded) + chain.joinToString("") { pem("CERTIFICATE", it.encoded) }

    /**
     * A picked file as PEM text: PEM as it is; a binary (DER) certificate or PKCS#8 key wrapped as one, so the files
     * a tool exported in either form are taken. Anything else is passed as text, for [AapTls.findIdentity] to refuse.
     */
    internal fun asPem(bytes: ByteArray): String {
        val text = String(bytes, Charsets.UTF_8)
        if ("-----BEGIN " in text) return text
        runCatching { CertificateFactory.getInstance("X.509").generateCertificate(bytes.inputStream()) }
            .getOrNull()?.let { return pem("CERTIFICATE", it.encoded) }
        if (isPkcs12(bytes)) throw IdentityException(IdentityException.Problem.PKCS12, "A PKCS#12 file (.p12, .pfx): export the key and the certificate as PEM")
        // A DER key is a SEQUENCE (0x30); findIdentity tries it against the certificates
        return if (bytes.isNotEmpty() && bytes[0] == 0x30.toByte()) pem("PRIVATE KEY", bytes) else text
    }

    /**
     * A PKCS#12 file (.p12, .pfx): a SEQUENCE starting with version 3, where a PKCS#8 key starts with version 0.
     * Told apart so the user hears what to do instead of "the key doesn't belong to the certificate".
     */
    internal fun isPkcs12(bytes: ByteArray): Boolean {
        if (bytes.size < 4 || bytes[0] != 0x30.toByte()) return false
        val length = bytes[1].toInt() and 0xff
        val header = if (length and 0x80 == 0) 2 else 2 + (length and 0x7f)
        if (bytes.size < header + 3) return false
        return bytes[header] == 0x02.toByte() && bytes[header + 1] == 0x01.toByte() && bytes[header + 2] == 0x03.toByte()
    }

    internal fun sha256(cert: X509Certificate): String =
        MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString("") { "%02x".format(it) }

    private fun describe(cert: X509Certificate): String {
        val issuer = cert.issuerX500Principal.name
        return "issued by ${AapTls.organizationOf(issuer) ?: AapTls.attributeOf(issuer, "CN") ?: "?"}, until ${cert.notAfter}"
    }

    private fun pem(type: String, der: ByteArray) =
        "-----BEGIN $type-----\n${Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(der)}\n-----END $type-----\n"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun secrets(context: Context) = SecretStore(context, PREFS)
}
