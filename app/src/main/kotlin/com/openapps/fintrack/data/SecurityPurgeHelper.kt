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

package com.openapps.fintrack.data

import android.content.Context
import android.util.Log
import java.util.concurrent.CopyOnWriteArrayList

object SecurityPurgeHelper {

    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    fun addPurgeListener(l: () -> Unit) { listeners.addIfAbsent(l) }
    fun removePurgeListener(l: () -> Unit) { listeners.remove(l) }

    data class Result(val keysWiped: Boolean, val unprotectedProfiles: List<String>) {
        val fullyLocked: Boolean get() = keysWiped && unprotectedProfiles.isEmpty()
    }

    fun message(r: Result): String = when {
        r.fullyLocked -> "Security keys purged. Database locked."
        !r.keysWiped -> "Purge incomplete - some keys could not be wiped. Force-stop the app."
        else -> "Keys purged, but " + r.unprotectedProfiles.joinToString() +
            " is protected only by the phone lock (master password not applied). Open FinTrack > Database to fix."
    }

    fun purgeSessionKeys(context: Context): Result {
        var wiped = true
        fun step(name: String, block: () -> Unit) {
            try { block() } catch (e: Exception) { wiped = false; Log.e("SecurityPurgeHelper", "Purge step failed: $name", e) }
        }

        
        step("close databases") { AppDatabase.closeDatabase(null) }

        step("wipe RAM keys") { DatabaseKeys.lockAll() }
        
        step("wipe passwords") { DbProfileManager.clearAllSessionPasswords() }
        step("notify holders") { listeners.forEach { try { it() } catch (_: Exception) {} } }
        
        step("purge stored backup key") {
            if (!EncryptedPrefsHelper.purgeMasterPasswordTraces(durable = true)) {
                throw IllegalStateException("backup key removal was not persisted")
            }
        }

        val unprotected = try {
            DbProfileManager.profiles.value
                .filter { DatabaseKeys.mode(it.id) == DatabaseKeys.MODE_DEVICE }
                .map { it.name }
        } catch (e: Exception) { emptyList() }

        Log.i("SecurityPurgeHelper", "Purge finished: keysWiped=$wiped, deviceKeyOnlyProfiles=${unprotected.size}")
        return Result(wiped, unprotected)
    }
}
