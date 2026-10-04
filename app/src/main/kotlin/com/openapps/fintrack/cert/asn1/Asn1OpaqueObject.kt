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


package com.openapps.fintrack.cert.asn1

import java.nio.ByteBuffer

class Asn1OpaqueObject {
    private val mEncoded: ByteBuffer

    constructor(encoded: ByteBuffer?) {
        mEncoded = encoded!!.slice()
    }

    constructor(encoded: ByteArray?) {
        mEncoded = ByteBuffer.wrap(encoded)
    }

    val encoded: ByteBuffer
        get() = mEncoded.slice()
}