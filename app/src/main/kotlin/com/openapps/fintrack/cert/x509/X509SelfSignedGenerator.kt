/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later

 This program is free software; you can redistribute it and/or modify
 it under the terms of the GNU General Public License as published by
 the Free Software Foundation; either version 2 of the License, or
 (at your option) any later version.

 This program is distributed in the hope that it will be useful,
 but WITHOUT ANY WARRANTY; without even the implied warranty of
 MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 GNU General Public License for more details.
 */

package com.openapps.fintrack.cert.x509

import com.openapps.fintrack.cert.asn1.Asn1DerEncoder
import com.openapps.fintrack.cert.asn1.Asn1OpaqueObject
import java.io.ByteArrayInputStream
import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Signature
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.time.ZoneOffset
import java.util.Date


class SelfSignedCertificate(
    val certificate: X509Certificate,
    val privateKey: java.security.PrivateKey,
)

object X509SelfSignedGenerator {
    private const val SIG_ALGORITHM = "SHA256withECDSA"

    private val CURVE_PARAMETERS = listOf("secp256r1", "prime256v1", X509Oid.CURVE_P256)
    private const val KEY_SIZE_BYTES = 32
    
    private const val DEFAULT_VALIDITY_DAYS = 365L

    private val GENERALIZED_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss'Z'").withZone(ZoneOffset.UTC)

    fun newSelfSigned(
        commonName: String,
        notBefore: Date,
        notAfter: Date,
        ipSans: List<String> = emptyList(),
        dnsSans: List<String> = emptyList(),
    ): SelfSignedCertificate {
        val keyPair = newEcKeyPair()
        val tbsDer = buildTbsCertificate(keyPair, commonName, notBefore, notAfter, ipSans, dnsSans)
        val signature = sign(tbsDer, keyPair.private)
        val certDer = Asn1DerEncoder.encode(
            X509CertificateStructure(
                Asn1OpaqueObject(tbsDer),
                EcdsaSignatureAlgorithm(X509Oid.SHA256_WITH_ECDSA, null),
                signature,
            ),
        )!!
        val x509 = CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(certDer)) as X509Certificate
        return SelfSignedCertificate(x509, keyPair.private)
    }

    fun newSelfSignedKeyStore(
        alias: String,
        password: String,
        commonName: String,
        ipSans: List<String> = emptyList(),
        dnsSans: List<String> = emptyList(),
        validityDays: Long = DEFAULT_VALIDITY_DAYS,
    ): KeyStore {
        val now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS)
        val generated = newSelfSigned(
            commonName,
            
            Date.from(now.minusSeconds(5 * 60L)),
            Date.from(now.plusSeconds(validityDays * 24L * 60L * 60L)),
            ipSans,
            dnsSans,
        )
        return keyStoreOf(alias, password, generated)
    }

    fun keyStoreOf(alias: String, password: String, generated: SelfSignedCertificate): KeyStore =
        KeyStore.getInstance("PKCS12").apply {
            load(null, null)
            setKeyEntry(alias, generated.privateKey, password.toCharArray(), arrayOf<Certificate>(generated.certificate))
        }

    private fun newEcKeyPair(): KeyPair {
        var lastError: Exception? = null
        for (curve in CURVE_PARAMETERS) {
            try {
                val generator = KeyPairGenerator.getInstance("EC")
                generator.initialize(ECGenParameterSpec(curve))
                return generator.generateKeyPair()
            } catch (ex: Exception) {
                lastError = ex
            }
        }
        throw lastError!!
    }

    private fun buildTbsCertificate(
        keyPair: KeyPair,
        commonName: String,
        notBefore: Date,
        notAfter: Date,
        ipSans: List<String>,
        dnsSans: List<String>,
    ): ByteArray {
        val tbs = TbsCertificate().apply {
            version = 2 // v3
            serialNumber = BigInteger.valueOf(System.nanoTime())
            signature = EcdsaSignatureAlgorithm(X509Oid.SHA256_WITH_ECDSA, null)
            issuer = X500Name(commonName)
            validity = Validity(generalizedTime(notBefore), generalizedTime(notAfter))
            subject = X500Name(commonName)
            subjectPublicKeyInfo = subjectPublicKeyInfo(keyPair.public as ECPublicKey)
        }
        val encoded = Asn1DerEncoder.encode(tbs)!!
        return appendExtensions(encoded, buildExtensions(ipSans, dnsSans))
    }

    

    private fun derLength(n: Int): ByteArray = when {
        n < 0x80 -> byteArrayOf(n.toByte())
        n < 0x100 -> byteArrayOf(0x81.toByte(), n.toByte())
        else -> byteArrayOf(0x82.toByte(), (n shr 8).toByte(), n.toByte())
    }

    private fun der(tag: Int, content: ByteArray): ByteArray = byteArrayOf(tag.toByte()) + derLength(content.size) + content

    private fun extension(oid: ByteArray, critical: Boolean, value: ByteArray): ByteArray =
        der(0x30, der(0x06, oid) + (if (critical) der(0x01, byteArrayOf(0xFF.toByte())) else ByteArray(0)) + der(0x04, value))

    private fun buildExtensions(ipSans: List<String>, dnsSans: List<String>): ByteArray {
        if (ipSans.isEmpty() && dnsSans.isEmpty()) return ByteArray(0)
        var names = ByteArray(0)
        for (d in dnsSans) names += der(0x82, d.toByteArray(Charsets.US_ASCII))
        for (ip in ipSans) names += der(0x87, java.net.InetAddress.getByName(ip).address)
        val exts =
            extension(byteArrayOf(0x55, 0x1D, 0x11), false, der(0x30, names)) +
            extension(byteArrayOf(0x55, 0x1D, 0x13), true, der(0x30, ByteArray(0))) +
            extension(byteArrayOf(0x55, 0x1D, 0x0F), true, der(0x03, byteArrayOf(0x07, 0x80.toByte()))) +
            extension(
                byteArrayOf(0x55, 0x1D, 0x25), false,
                der(0x30, der(0x06, byteArrayOf(0x2B, 0x06, 0x01, 0x05, 0x05, 0x07, 0x03, 0x01))),
            )
        return der(0xA3, der(0x30, exts))
    }

    
    private fun appendExtensions(tbsDer: ByteArray, extra: ByteArray): ByteArray {
        if (extra.isEmpty()) return tbsDer
        val first = tbsDer[1].toInt() and 0xFF
        val headerLen: Int
        val contentLen: Int
        if (first < 0x80) {
            headerLen = 2
            contentLen = first
        } else {
            val n = first and 0x7F
            var l = 0
            for (i in 0 until n) l = (l shl 8) or (tbsDer[2 + i].toInt() and 0xFF)
            headerLen = 2 + n
            contentLen = l
        }
        return der(0x30, tbsDer.copyOfRange(headerLen, headerLen + contentLen) + extra)
    }

    private fun generalizedTime(date: Date): String = GENERALIZED_TIME.format(date.toInstant())

    private fun subjectPublicKeyInfo(publicKey: ECPublicKey): SubjectPublicKeyInfo {
        val point = publicKey.w
        val encoded = byteArrayOf(0x04) +
            toFixedBytes(point.affineX) + toFixedBytes(point.affineY)
        return SubjectPublicKeyInfo(
            EcPublicKeyAlgorithm(X509Oid.EC_PUBLIC_KEY, X509Oid.CURVE_P256),
            encoded,
        )
    }

    private fun toFixedBytes(value: BigInteger): ByteArray {
        val raw = value.toByteArray()
        if (raw.size == KEY_SIZE_BYTES) return raw
        val padded = ByteArray(KEY_SIZE_BYTES)
        
        if (raw.size < KEY_SIZE_BYTES) {
            System.arraycopy(raw, 0, padded, KEY_SIZE_BYTES - raw.size, raw.size)
        } else {
        
            System.arraycopy(raw, raw.size - KEY_SIZE_BYTES, padded, 0, KEY_SIZE_BYTES)
        }
        return padded
    }

    private fun sign(tbsDer: ByteArray, privateKey: java.security.PrivateKey): ByteArray {
        val signature = Signature.getInstance(SIG_ALGORITHM)
        signature.initSign(privateKey)
        signature.update(tbsDer)
        return signature.sign()
    }
}