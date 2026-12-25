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

package com.openapps.fintrack.cert.asn1.ber

import java.nio.ByteBuffer
class BerDataValue internal constructor(
    private val mEncoded: ByteBuffer,
    private val mEncodedContents: ByteBuffer,
    val tagClass: Int,
    val isConstructed: Boolean,
    val tagNumber: Int
) {

    val encoded: ByteBuffer
        get() = mEncoded.slice()
    val encodedContents: ByteBuffer
        get() = mEncodedContents.slice()

    fun contentsReader(): BerDataValueReader {
        return ByteBufferBerDataValueReader(mEncodedContents)
    }

    fun dataValueReader(): BerDataValueReader {
        return ParsedValueReader(this)
    }

    private class ParsedValueReader(private val mValue: BerDataValue) : BerDataValueReader {
        private var mValueOutput = false
        @Throws(BerDataValueFormatException::class)
        override fun readDataValue(): BerDataValue? {
            if (mValueOutput) {
                return null
            }
            mValueOutput = true
            return mValue
        }
    }
}
