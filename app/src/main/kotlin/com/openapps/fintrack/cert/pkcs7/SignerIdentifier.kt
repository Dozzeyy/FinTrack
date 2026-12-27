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
import com.openapps.fintrack.cert.asn1.Asn1Tagging
import com.openapps.fintrack.cert.asn1.Asn1Type
import java.nio.ByteBuffer

@Asn1Class(type = Asn1Type.CHOICE)
class SignerIdentifier {
    @Asn1Field(type = Asn1Type.SEQUENCE)
    var issuerAndSerialNumber: IssuerAndSerialNumber? = null

    @Asn1Field(type = Asn1Type.OCTET_STRING, tagging = Asn1Tagging.IMPLICIT, tagNumber = 0)
    var subjectKeyIdentifier: ByteBuffer? = null

    constructor()
    constructor(issuerAndSerialNumber: IssuerAndSerialNumber?) {
        this.issuerAndSerialNumber = issuerAndSerialNumber
    }
}
