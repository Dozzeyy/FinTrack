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

import com.openapps.fintrack.cert.asn1.Asn1Class
import com.openapps.fintrack.cert.asn1.Asn1Field
import com.openapps.fintrack.cert.asn1.Asn1OpaqueObject
import com.openapps.fintrack.cert.asn1.Asn1Tagging
import com.openapps.fintrack.cert.asn1.Asn1Type
import java.math.BigInteger

object X509Oid {
    const val SHA256_WITH_ECDSA = "1.2.840.10045.4.3.2"
    const val EC_PUBLIC_KEY = "1.2.840.10045.2.1"
    const val CURVE_P256 = "1.2.840.10045.3.1.7"
    const val AT_COMMON_NAME = "2.5.4.3"
    const val AT_ORGANIZATION = "2.5.4.10"

    val NULL_DER = byteArrayOf(0x05, 0x00)
}

@Asn1Class(type = Asn1Type.SEQUENCE)
class AttributeTypeAndValue {
    @Asn1Field(index = 0, type = Asn1Type.OBJECT_IDENTIFIER)
    var type: String? = null

    @Asn1Field(index = 1, type = Asn1Type.UTF8_STRING)
    var value: String? = null

    constructor()
    constructor(type: String?, value: String?) {
        this.type = type
        this.value = value
    }
}

@Asn1Class(type = Asn1Type.SEQUENCE)
class X500Name {
    @Asn1Field(index = 0, type = Asn1Type.SET_OF)
    var attributes: List<AttributeTypeAndValue>? = null

    constructor()
    constructor(commonName: String) {
        attributes = listOf(
            AttributeTypeAndValue(X509Oid.AT_COMMON_NAME, commonName),
            AttributeTypeAndValue(X509Oid.AT_ORGANIZATION, commonName),
        )
    }
}

@Asn1Class(type = Asn1Type.SEQUENCE)
class Validity {
    @Asn1Field(index = 0, type = Asn1Type.GENERALIZED_TIME)
    var notBefore: String? = null

    @Asn1Field(index = 1, type = Asn1Type.GENERALIZED_TIME)
    var notAfter: String? = null

    constructor()
    constructor(notBefore: String?, notAfter: String?) {
        this.notBefore = notBefore
        this.notAfter = notAfter
    }
}

@Asn1Class(type = Asn1Type.SEQUENCE)
class EcdsaSignatureAlgorithm {
    @Asn1Field(index = 0, type = Asn1Type.OBJECT_IDENTIFIER)
    var algorithm: String? = null

    @Asn1Field(index = 1, type = Asn1Type.ANY, optional = true)
    var parameters: Asn1OpaqueObject? = null

    constructor()
    constructor(algorithmOid: String?, parameters: Asn1OpaqueObject?) {
        algorithm = algorithmOid
        this.parameters = parameters
    }
}

@Asn1Class(type = Asn1Type.SEQUENCE)
class EcPublicKeyAlgorithm {
    @Asn1Field(index = 0, type = Asn1Type.OBJECT_IDENTIFIER)
    var algorithm: String? = null

    @Asn1Field(index = 1, type = Asn1Type.OBJECT_IDENTIFIER)
    var curve: String? = null

    constructor()
    constructor(algorithmOid: String?, curveOid: String?) {
        algorithm = algorithmOid
        curve = curveOid
    }
}


@Asn1Class(type = Asn1Type.SEQUENCE)
class SubjectPublicKeyInfo {
    @Asn1Field(index = 0, type = Asn1Type.SEQUENCE)
    var algorithm: EcPublicKeyAlgorithm? = null

    @Asn1Field(index = 1, type = Asn1Type.BIT_STRING)
    var subjectPublicKey: ByteArray? = null

    constructor()
    constructor(algorithm: EcPublicKeyAlgorithm?, subjectPublicKey: ByteArray?) {
        this.algorithm = algorithm
        this.subjectPublicKey = subjectPublicKey
    }
}


@Asn1Class(type = Asn1Type.SEQUENCE)
class TbsCertificate {
    @Asn1Field(index = 0, type = Asn1Type.INTEGER, tagging = Asn1Tagging.EXPLICIT, tagNumber = 0)
    var version: Int? = null

    @Asn1Field(index = 1, type = Asn1Type.INTEGER)
    var serialNumber: BigInteger? = null

    @Asn1Field(index = 2, type = Asn1Type.SEQUENCE)
    var signature: EcdsaSignatureAlgorithm? = null

    @Asn1Field(index = 3, type = Asn1Type.SEQUENCE)
    var issuer: X500Name? = null

    @Asn1Field(index = 4, type = Asn1Type.SEQUENCE)
    var validity: Validity? = null

    @Asn1Field(index = 5, type = Asn1Type.SEQUENCE)
    var subject: X500Name? = null

    @Asn1Field(index = 6, type = Asn1Type.SEQUENCE)
    var subjectPublicKeyInfo: SubjectPublicKeyInfo? = null
}


@Asn1Class(type = Asn1Type.SEQUENCE)
class X509CertificateStructure {
    @Asn1Field(index = 0, type = Asn1Type.ANY)
    var tbsCertificate: Asn1OpaqueObject? = null

    @Asn1Field(index = 1, type = Asn1Type.SEQUENCE)
    var signatureAlgorithm: EcdsaSignatureAlgorithm? = null

    @Asn1Field(index = 2, type = Asn1Type.BIT_STRING)
    var signatureValue: ByteArray? = null

    constructor()
    constructor(tbsCertificate: Asn1OpaqueObject?, signatureAlgorithm: EcdsaSignatureAlgorithm?, signatureValue: ByteArray?) {
        this.tbsCertificate = tbsCertificate
        this.signatureAlgorithm = signatureAlgorithm
        this.signatureValue = signatureValue
    }
}