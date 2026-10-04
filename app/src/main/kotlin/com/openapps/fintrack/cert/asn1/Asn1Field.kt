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

@Target(AnnotationTarget.FIELD)
@Retention(AnnotationRetention.RUNTIME)
annotation class Asn1Field(

    val index: Int = 0, val cls: Asn1TagClass = Asn1TagClass.AUTOMATIC, val type: Asn1Type,
    val tagging: Asn1Tagging = Asn1Tagging.NORMAL,
    val tagNumber: Int = -1,
    val optional: Boolean = false,
    val elementType: Asn1Type = Asn1Type.ANY
)
