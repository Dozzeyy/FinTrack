/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later

 This program is free software: you can redistribute it and/or modify
 it under the terms of the GNU General Public License as published by
 the Free Software Foundation, either version 3 of the License, or
 (at your option) any later version.

 This program is distributed in the hope that it will be useful,
 but WITHOUT ANY WARRANTY; without even the implied warranty of
 MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 GNU General Public License for more details.
 */

package com.openapps.fintrack.cert.pkcs7

import com.openapps.fintrack.cert.asn1.Asn1Class
import com.openapps.fintrack.cert.asn1.Asn1Field
import com.openapps.fintrack.cert.asn1.Asn1OpaqueObject
import com.openapps.fintrack.cert.asn1.Asn1Tagging
import com.openapps.fintrack.cert.asn1.Asn1Type
import java.nio.ByteBuffer

@Asn1Class(type = Asn1Type.SEQUENCE)
class SignerInfo {
    @Asn1Field(index = 0, type = Asn1Type.INTEGER)
    var version = 0

    @Asn1Field(index = 1, type = Asn1Type.CHOICE)
    var sid: SignerIdentifier? = null

    @Asn1Field(index = 2, type = Asn1Type.SEQUENCE)
    var digestAlgorithm: AlgorithmIdentifier? = null

    @Asn1Field(
        index = 3,
        type = Asn1Type.SET_OF,
        tagging = Asn1Tagging.IMPLICIT,
        tagNumber = 0,
        optional = true
    )
    var signedAttrs: Asn1OpaqueObject? = null

    @Asn1Field(index = 4, type = Asn1Type.SEQUENCE)
    var signatureAlgorithm: AlgorithmIdentifier? = null

    @Asn1Field(index = 5, type = Asn1Type.OCTET_STRING)
    var signature: ByteBuffer? = null

    @Asn1Field(
        index = 6,
        type = Asn1Type.SET_OF,
        tagging = Asn1Tagging.IMPLICIT,
        tagNumber = 1,
        optional = true
    )
    var unsignedAttrs: List<Attribute>? = null
}
