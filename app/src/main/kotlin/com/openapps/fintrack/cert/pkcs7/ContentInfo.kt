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

@Asn1Class(type = Asn1Type.SEQUENCE)
class ContentInfo {
    @Asn1Field(index = 1, type = Asn1Type.OBJECT_IDENTIFIER)
    var contentType: String? = null

    @Asn1Field(index = 2, type = Asn1Type.ANY, tagging = Asn1Tagging.EXPLICIT, tagNumber = 0)
    var content: Asn1OpaqueObject? = null
}
