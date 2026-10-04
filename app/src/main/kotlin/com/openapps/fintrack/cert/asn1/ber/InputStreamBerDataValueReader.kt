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

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer

class InputStreamBerDataValueReader(`in`: InputStream?) : BerDataValueReader {
    private val mIn: InputStream

    init {
        if (`in` == null) {
            throw NullPointerException("in == null")
        }
        mIn = `in`
    }

    @Throws(BerDataValueFormatException::class)
    override fun readDataValue(): BerDataValue? {
        return readDataValue(mIn)
    }

    private class RecordingInputStream(private val mIn: InputStream) : InputStream() {
        private val mBuf: ByteArrayOutputStream = ByteArrayOutputStream()

        val readBytes: ByteArray
            get() = mBuf.toByteArray()
        val readByteCount: Int
            get() = mBuf.size()

        @Throws(IOException::class)
        override fun read(): Int {
            val b = mIn.read()
            if (b != -1) {
                mBuf.write(b)
            }
            return b
        }

        @Throws(IOException::class)
        override fun read(b: ByteArray): Int {
            val len = mIn.read(b)
            if (len > 0) {
                mBuf.write(b, 0, len)
            }
            return len
        }

        @Throws(IOException::class)
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            var len = len
            len = mIn.read(b, off, len)
            if (len > 0) {
                mBuf.write(b, off, len)
            }
            return len
        }

        @Throws(IOException::class)
        override fun skip(n: Long): Long {
            if (n <= 0) {
                return 0
            }
            val buf = ByteArray(4096)
            val len = mIn.read(buf, 0, Math.min(buf.size.toLong(), n).toInt())
            if (len > 0) {
                mBuf.write(buf, 0, len)
            }
            return Math.max(len, 0).toLong()
        }

        @Throws(IOException::class)
        override fun available(): Int {
            return super.available()
        }

        @Throws(IOException::class)
        override fun close() {
            super.close()
        }

        @Synchronized
        override fun mark(readlimit: Int) {
        }

        @Synchronized
        @Throws(IOException::class)
        override fun reset() {
            throw IOException("mark/reset not supported")
        }

        override fun markSupported(): Boolean {
            return false
        }
    }

    companion object {

        @Throws(BerDataValueFormatException::class)
        private fun readDataValue(input: InputStream): BerDataValue? {
            val `in` = RecordingInputStream(input)
            return try {
                val firstIdentifierByte = `in`.read()
                if (firstIdentifierByte == -1) {
                    
                    return null
                }
                val tagNumber = readTagNumber(`in`, firstIdentifierByte)
                val firstLengthByte = `in`.read()
                if (firstLengthByte == -1) {
                    throw BerDataValueFormatException("Missing length")
                }
                val constructed = BerEncoding.isConstructed(firstIdentifierByte.toByte())
                val contentsLength: Int
                val contentsOffsetInDataValue: Int
                if (firstLengthByte and 0x80 == 0) {
                    
                    contentsLength = readShortFormLength(firstLengthByte)
                    contentsOffsetInDataValue = `in`.readByteCount
                    skipDefiniteLengthContents(`in`, contentsLength)
                } else if (firstLengthByte and 0xff != 0x80) {
                    
                    contentsLength = readLongFormLength(`in`, firstLengthByte)
                    contentsOffsetInDataValue = `in`.readByteCount
                    skipDefiniteLengthContents(`in`, contentsLength)
                } else {
                    
                    contentsOffsetInDataValue = `in`.readByteCount
                    contentsLength =
                        if (constructed) skipConstructedIndefiniteLengthContents(`in`) else skipPrimitiveIndefiniteLengthContents(
                            `in`
                        )
                }
                val encoded: ByteArray = `in`.readBytes
                val encodedContents =
                    ByteBuffer.wrap(encoded, contentsOffsetInDataValue, contentsLength)
                BerDataValue(
                    ByteBuffer.wrap(encoded),
                    encodedContents,
                    BerEncoding.getTagClass(firstIdentifierByte.toByte()),
                    constructed,
                    tagNumber
                )
            } catch (e: IOException) {
                throw BerDataValueFormatException("Failed to read data value", e)
            }
        }

        @Throws(IOException::class, BerDataValueFormatException::class)
        private fun readTagNumber(`in`: InputStream, firstIdentifierByte: Int): Int {
            val tagNumber = BerEncoding.getTagNumber(firstIdentifierByte.toByte())
            return if (tagNumber == 0x1f) {
                
                readHighTagNumber(`in`)
            } else {
                
                tagNumber
            }
        }

        @Throws(IOException::class, BerDataValueFormatException::class)
        private fun readHighTagNumber(`in`: InputStream): Int {
            
            var b: Int
            var result = 0
            do {
                b = `in`.read()
                if (b == -1) {
                    throw BerDataValueFormatException("Truncated tag number")
                }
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

        @Throws(IOException::class, BerDataValueFormatException::class)
        private fun readLongFormLength(`in`: InputStream, firstLengthByte: Int): Int {
            
            val byteCount = firstLengthByte and 0x7f
            if (byteCount > 4) {
                throw BerDataValueFormatException("Length too large: $byteCount bytes")
            }
            var result = 0
            for (i in 0 until byteCount) {
                val b = `in`.read()
                if (b == -1) {
                    throw BerDataValueFormatException("Truncated length")
                }
                if (result > Int.MAX_VALUE ushr 8) {
                    throw BerDataValueFormatException("Length too large")
                }
                result = result shl 8
                result = result or (b and 0xff)
            }
            return result
        }

        @Throws(IOException::class, BerDataValueFormatException::class)
        private fun skipDefiniteLengthContents(`in`: InputStream, len: Int) {
            var len = len
            var bytesRead: Long = 0
            while (len > 0) {
                val skipped = `in`.skip(len.toLong()).toInt()
                if (skipped <= 0) {
                    throw BerDataValueFormatException(
                        "Truncated definite-length contents: " + bytesRead + " bytes read"
                                + ", " + len + " missing"
                    )
                }
                len -= skipped
                bytesRead += skipped.toLong()
            }
        }

        @Throws(IOException::class, BerDataValueFormatException::class)
        private fun skipPrimitiveIndefiniteLengthContents(`in`: InputStream): Int {
            
            var prevZeroByte = false
            var bytesRead = 0
            while (true) {
                val b = `in`.read()
                if (b == -1) {
                    throw BerDataValueFormatException(
                        "Truncated indefinite-length contents: $bytesRead bytes read"
                    )
                }
                bytesRead++
                if (bytesRead < 0) {
                    throw BerDataValueFormatException("Indefinite-length contents too long")
                }
                if (b == 0) {
                    if (prevZeroByte) {
                        
                        return bytesRead - 2
                    }
                    prevZeroByte = true
                    continue
                } else {
                    prevZeroByte = false
                }
            }
        }

        @Throws(BerDataValueFormatException::class)
        private fun skipConstructedIndefiniteLengthContents(`in`: RecordingInputStream): Int {
            
            val readByteCountBefore: Int = `in`.readByteCount
            while (true) {

                val dataValue = readDataValue(`in`)
                    ?: throw BerDataValueFormatException(
                        "Truncated indefinite-length contents: "
                                + (`in`.readByteCount - readByteCountBefore) + " bytes read"
                    )
                if (`in`.readByteCount <= 0) {
                    throw BerDataValueFormatException("Indefinite-length contents too long")
                }
                val encoded = dataValue.encoded
                if (encoded.remaining() == 2 && encoded[0].toInt() == 0 && encoded[1].toInt() == 0) {
                    
                    return `in`.readByteCount - readByteCountBefore - 2
                }
            }
        }
    }
}