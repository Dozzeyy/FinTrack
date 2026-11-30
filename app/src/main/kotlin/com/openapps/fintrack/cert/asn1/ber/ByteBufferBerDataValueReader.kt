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

package com.openapps.fintrack.cert.asn1.ber

import java.nio.ByteBuffer


class ByteBufferBerDataValueReader(buf: ByteBuffer?) : BerDataValueReader {
    private val mBuf: ByteBuffer

    init {
        if (buf == null) {
            throw NullPointerException("buf == null")
        }
        mBuf = buf
    }

    @Throws(BerDataValueFormatException::class)
    override fun readDataValue(): BerDataValue? {
        val startPosition = mBuf.position()
        if (!mBuf.hasRemaining()) {
            return null
        }
        val firstIdentifierByte = mBuf.get()
        val tagNumber = readTagNumber(firstIdentifierByte)
        val constructed = BerEncoding.isConstructed(firstIdentifierByte)
        if (!mBuf.hasRemaining()) {
            throw BerDataValueFormatException("Missing length")
        }
        val firstLengthByte = mBuf.get().toInt() and 0xff
        val contentsLength: Int
        val contentsOffsetInTag: Int
        if (firstLengthByte and 0x80 == 0) {
            
            contentsLength = readShortFormLength(firstLengthByte)
            contentsOffsetInTag = mBuf.position() - startPosition
            skipDefiniteLengthContents(contentsLength)
        } else if (firstLengthByte != 0x80) {
            
            contentsLength = readLongFormLength(firstLengthByte)
            contentsOffsetInTag = mBuf.position() - startPosition
            skipDefiniteLengthContents(contentsLength)
        } else {
            
            contentsOffsetInTag = mBuf.position() - startPosition
            contentsLength =
                if (constructed) skipConstructedIndefiniteLengthContents() else skipPrimitiveIndefiniteLengthContents()
        }

        
        val endPosition = mBuf.position()
        mBuf.position(startPosition)
        val bufOriginalLimit = mBuf.limit()
        mBuf.limit(endPosition)
        val encoded = mBuf.slice()
        mBuf.position(mBuf.limit())
        mBuf.limit(bufOriginalLimit)

        
        encoded.position(contentsOffsetInTag)
        encoded.limit(contentsOffsetInTag + contentsLength)
        val encodedContents = encoded.slice()
        encoded.clear()
        return BerDataValue(
            encoded,
            encodedContents,
            BerEncoding.getTagClass(firstIdentifierByte),
            constructed,
            tagNumber
        )
    }

    @Throws(BerDataValueFormatException::class)
    private fun readTagNumber(firstIdentifierByte: Byte): Int {
        val tagNumber = BerEncoding.getTagNumber(firstIdentifierByte)
        return if (tagNumber == 0x1f) {
            
            readHighTagNumber()
        } else {
            
            tagNumber
        }
    }

    @Throws(BerDataValueFormatException::class)
    private fun readHighTagNumber(): Int {

        var b: Int
        var result = 0
        do {
            if (!mBuf.hasRemaining()) {
                throw BerDataValueFormatException("Truncated tag number")
            }
            b = mBuf.get().toInt()
            if (result > Int.MAX_VALUE ushr 7) {
                throw BerDataValueFormatException("Tag number too large")
            }
            result = result shl 7
            result = result or (b and 0x7f)
        } while (b and 0x80 != 0)
        return result
    }

    private fun readShortFormLength(firstLengthByte: Int): Int {
        return firstLengthByte and 0x7f
    }

    @Throws(BerDataValueFormatException::class)
    private fun readLongFormLength(firstLengthByte: Int): Int {

        val byteCount = firstLengthByte and 0x7f
        if (byteCount > 4) {
            throw BerDataValueFormatException("Length too large: $byteCount bytes")
        }
        var result = 0
        for (i in 0 until byteCount) {
            if (!mBuf.hasRemaining()) {
                throw BerDataValueFormatException("Truncated length")
            }
            val b = mBuf.get().toInt()
            if (result > Int.MAX_VALUE ushr 8) {
                throw BerDataValueFormatException("Length too large")
            }
            result = result shl 8
            result = result or (b and 0xff)
        }
        return result
    }

    @Throws(BerDataValueFormatException::class)
    private fun skipDefiniteLengthContents(contentsLength: Int) {
        if (mBuf.remaining() < contentsLength) {
            throw BerDataValueFormatException(
                "Truncated contents. Need: " + contentsLength + " bytes, available: "
                        + mBuf.remaining()
            )
        }
        mBuf.position(mBuf.position() + contentsLength)
    }

    @Throws(BerDataValueFormatException::class)
    private fun skipPrimitiveIndefiniteLengthContents(): Int {
    
        var prevZeroByte = false
        var bytesRead = 0
        while (true) {
            if (!mBuf.hasRemaining()) {
                throw BerDataValueFormatException(
                    "Truncated indefinite-length contents: $bytesRead bytes read"
                )
            }
            val b = mBuf.get().toInt()
            bytesRead++
            if (bytesRead < 0) {
                throw BerDataValueFormatException("Indefinite-length contents too long")
            }
            prevZeroByte = if (b == 0) {
                if (prevZeroByte) {
                    
                    return bytesRead - 2
                }
                true
            } else {
                false
            }
        }
    }

    @Throws(BerDataValueFormatException::class)
    private fun skipConstructedIndefiniteLengthContents(): Int {

        val startPos = mBuf.position()
        while (mBuf.hasRemaining()) {

            if (mBuf.remaining() > 1 && mBuf.getShort(mBuf.position()).toInt() == 0) {
                val contentsLength = mBuf.position() - startPos
                mBuf.position(mBuf.position() + 2)
                return contentsLength
            }

            readDataValue()
        }
        throw BerDataValueFormatException(
            "Truncated indefinite-length contents: "
                    + (mBuf.position() - startPos) + " bytes read"
        )
    }
}