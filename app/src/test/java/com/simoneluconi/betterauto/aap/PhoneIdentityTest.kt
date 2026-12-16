package com.simoneluconi.betterauto.aap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.util.Base64

class PhoneIdentityTest {
    // Our public development pair: always in the repository
    private val pemFiles = listOf("phone_cert.pem", "phone_key.pem").map { File("src/main/assets", it).readText() }
    private val key = pemFiles.single { "PRIVATE KEY" in it }
    private val cert = pemFiles.single { "CERTIFICATE" in it }

    @Test
    fun anApksOwnCertificateIsKeptOnlyWhenItIsNotOursNorAlreadyThereNorOverAnImportedOne() {
        // Our development pair (the public release) never replaces anything
        assertFalse(PhoneIdentity.shouldKeep("dev", "dev", null, null))
        assertFalse(PhoneIdentity.shouldKeep("dev", "dev", "own", PhoneIdentity.Source.KEPT))
        // An own certificate is kept the first time, then left alone
        assertTrue(PhoneIdentity.shouldKeep("own", "dev", null, null))
        assertFalse(PhoneIdentity.shouldKeep("own", "dev", "own", PhoneIdentity.Source.KEPT))
        // A new own certificate in a rebuilt APK replaces the kept one
        assertTrue(PhoneIdentity.shouldKeep("own2", "dev", "own", PhoneIdentity.Source.KEPT))
        // What the user imported always wins
        assertFalse(PhoneIdentity.shouldKeep("own", "dev", "imported", PhoneIdentity.Source.IMPORTED))
    }

    @Test
    fun theStoredTextGivesBackTheSameIdentity() {
        val (privateKey, chain) = AapTls.findIdentity(listOf(cert, key))
        val stored = PhoneIdentity.encode(privateKey, chain)
        val (again, chainAgain) = AapTls.findIdentity(listOf(stored))
        assertEquals(chain, chainAgain)
        assertTrue(privateKey.encoded.contentEquals(again.encoded))
    }

    @Test
    fun binaryFilesAreTakenAsWellAsPem() {
        val (privateKey, chain) = AapTls.findIdentity(listOf(cert, key))
        val files = listOf(chain.first().encoded, privateKey.encoded).map(PhoneIdentity::asPem)
        assertEquals(chain, AapTls.findIdentity(files).second)
        // PEM passes as it is
        assertEquals(cert, PhoneIdentity.asPem(cert.toByteArray()))
    }

    @Test
    fun aPkcs12FileIsToldApartFromAKey() {
        val (privateKey, chain) = AapTls.findIdentity(listOf(cert, key))
        val p12 = ByteArrayOutputStream().also { out ->
            KeyStore.getInstance("PKCS12").apply {
                load(null, null)
                setKeyEntry("phone", privateKey, "secret".toCharArray(), chain.toTypedArray())
                store(out, "secret".toCharArray())
            }
        }.toByteArray()
        assertTrue(PhoneIdentity.isPkcs12(p12))
        assertFalse(PhoneIdentity.isPkcs12(privateKey.encoded))
        assertFalse(PhoneIdentity.isPkcs12(chain.first().encoded))
        val error = assertThrows(IdentityException::class.java) { PhoneIdentity.asPem(p12) }
        assertEquals(IdentityException.Problem.PKCS12, error.problem)
    }

    @Test
    fun eachRefusalSaysWhyForTheUser() {
        fun problemOf(vararg files: String) =
            assertThrows(IdentityException::class.java) { AapTls.findIdentity(files.toList()) }.problem

        assertEquals(IdentityException.Problem.NO_KEY, problemOf(cert))
        assertEquals(IdentityException.Problem.NO_CERTIFICATE, problemOf(key))
        val otherKey = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair().private
        assertEquals(IdentityException.Problem.NO_MATCH, problemOf(cert, pem("PRIVATE KEY", otherKey.encoded)))
        assertEquals(IdentityException.Problem.OLD_FORMAT, problemOf(cert, pem("RSA PRIVATE KEY", ByteArray(16))))
        assertEquals(IdentityException.Problem.ENCRYPTED, problemOf(cert, pem("ENCRYPTED PRIVATE KEY", ByteArray(16))))
    }

    @Test
    fun ourDevelopmentCertificateIsSelfSignedAndKnownByItsHash() {
        val (_, chain) = AapTls.findIdentity(listOf(cert, key))
        assertTrue(AapTls.isSelfSigned(chain.first()))
        // The hash the build gives the app (BuildConfig.DEV_CERTIFICATE_SHA256)
        assertEquals("d0dfddbd905599ee113b28a55da6404607d3ea30f51368e6fc432fccb7b83131", PhoneIdentity.sha256(chain.first()))
    }

    @Test
    fun namesAreReadAttributeByAttribute() {
        val name = "CN=Phone,OU=Projection,O=Example\\, Inc.,C=US"
        assertEquals("Phone", AapTls.attributeOf(name, "CN"))
        assertEquals("Example, Inc.", AapTls.organizationOf(name))
        assertEquals(null, AapTls.attributeOf(name, "L"))
    }

    private fun pem(type: String, der: ByteArray) =
        "-----BEGIN $type-----\n${Base64.getMimeEncoder().encodeToString(der)}\n-----END $type-----\n"
}
