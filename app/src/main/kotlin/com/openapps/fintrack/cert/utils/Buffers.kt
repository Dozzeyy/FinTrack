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

package com.openapps.fintrack.cert.utils

import java.nio.ByteBuffer
import java.nio.ByteOrder

object Buffers {

    fun readUByte(buffer: ByteBuffer): Short {
        val b = buffer.get()
        return (b.toInt() and 0xff).toShort()
    }

    fun readUShort(buffer: ByteBuffer): Int {
        val s = buffer.short
        return s.toInt() and 0xffff
    }

    fun readUInt(buffer: ByteBuffer): Long {
        val i = buffer.int
        return i.toLong() and 0xffffffffL
    }
    @JvmOverloads
    fun readBytes(buffer: ByteBuffer, size: Int = buffer.remaining()): ByteArray {
        val bytes = ByteArray(size)
        buffer[bytes]
        return bytes
    }

    fun readAsciiString(buffer: ByteBuffer, strLen: Int): String {
        val bytes = ByteArray(strLen)
        buffer[bytes]
        return String(bytes)
    }

    fun readString(buffer: ByteBuffer, strLen: Int): String {
        val sb = StringBuilder(strLen)
        for (i in 0 until strLen) {
            sb.append(buffer.char)
        }
        return sb.toString()
    }

    fun readZeroTerminatedString(buffer: ByteBuffer, strLen: Int): String {
        val sb = StringBuilder(strLen)
        for (i in 0 until strLen) {
            val c = buffer.char

            if (c == '\u0000') {
                skip(buffer, (strLen - i - 1) * 2)
                break
            }
            sb.append(c)
        }
        return sb.toString()
    }

    fun skip(buffer: ByteBuffer, count: Int) {
        positionInt(buffer, buffer.position() + count)
    }
    fun positionInt(buffer: ByteBuffer, position: Int) {
        buffer.position(position)
    }

    fun position(buffer: ByteBuffer, position: Long) {
        positionInt(buffer, Unsigned.ensureUInt(position))
    }

    fun sliceAndSkip(buffer: ByteBuffer, size: Int): ByteBuffer {
        val buf = buffer.slice().order(ByteOrder.LITTLE_ENDIAN)
        val slice = buf.limit(buf.position() + size) as ByteBuffer
        skip(buffer, size)
        return slice
    }
}
