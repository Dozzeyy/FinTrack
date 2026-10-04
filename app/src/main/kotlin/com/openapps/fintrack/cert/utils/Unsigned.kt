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

package com.openapps.fintrack.cert.utils

object Unsigned {
    fun toLong(value: Int): Long {
        return value.toLong() and 0xffffffffL
    }

    fun toUInt(value: Long): Int {
        return value.toInt()
    }

    fun toInt(value: Short): Int {
        return value.toInt() and 0xffff
    }

    fun toUShort(value: Int): Short {
        return value.toShort()
    }

    fun ensureUInt(value: Long): Int {
        if (value < 0 || value > Int.MAX_VALUE) {
            throw ArithmeticException("unsigned integer overflow")
        }
        return value.toInt()
    }

    fun ensureULong(value: Long): Long {
        if (value < 0) {
            throw ArithmeticException("unsigned long overflow")
        }
        return value
    }

    fun toShort(value: Byte): Short {
        return (value.toInt() and 0xff).toShort()
    }

    fun toUByte(value: Short): Byte {
        return value.toByte()
    }
}
