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

package com.openapps.fintrack.data

import android.content.Context
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

@Serializable
data class DbProfile(
    val id: String,
    val name: String,
    val fileName: String,
    val originalPath: String? = null,
    val isEncrypted: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

object DbProfileManager {
    private const val PREF_PROFILES_KEY = "db_profiles_json"
    private const val PREF_ACTIVE_PROFILE_KEY = "active_db_profile_id"

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }

    val defaultProfile = DbProfile(
        id = "default",
        name = "Default DB",
        fileName = "expenses_database",
        originalPath = null
    )

    private val _profiles = MutableStateFlow<List<DbProfile>>(listOf(defaultProfile))
    val profiles: StateFlow<List<DbProfile>> = _profiles.asStateFlow()

    private val _openProfiles = MutableStateFlow<Set<String>>(setOf("default"))
    val openProfiles: StateFlow<Set<String>> = _openProfiles.asStateFlow()

    private val _activeProfileId = MutableStateFlow("default")
    val activeProfileId: StateFlow<String> = _activeProfileId.asStateFlow()

    private val profileSessionPasswords = java.util.concurrent.ConcurrentHashMap<String, CharArray>()

    fun setSessionPassword(profileId: String, password: String) {
        clearSessionPassword(profileId)
        if (password.isNotEmpty()) {
            profileSessionPasswords[profileId] = password.toCharArray()
        }
    }

    fun setSessionPassword(profileId: String, password: CharArray) {
        clearSessionPassword(profileId)
        if (password.isNotEmpty()) {
            profileSessionPasswords[profileId] = password.copyOf()
        }
    }

    fun getSessionPassword(profileId: String): CharArray? {
        return profileSessionPasswords[profileId]
    }

    fun clearSessionPassword(profileId: String) {
        profileSessionPasswords.remove(profileId)?.fill('\u0000')
    }

    fun clearAllSessionPasswords() {
        val keys = profileSessionPasswords.keys.toList()
        keys.forEach { clearSessionPassword(it) }
    }

    fun init(context: Context) {
        val savedActiveId = EncryptedPrefsHelper.getString(PREF_ACTIVE_PROFILE_KEY, "default") ?: "default"
        val savedJson = EncryptedPrefsHelper.getString(PREF_PROFILES_KEY, null)

        val profileList = if (!savedJson.isNullOrBlank()) {
            try {
                json.decodeFromString<List<DbProfile>>(savedJson)
            } catch (e: Exception) {
                Log.e("DbProfileManager", "Error parsing saved profiles", e)
                listOf(defaultProfile)
            }
        } else {
            listOf(defaultProfile)
        }

        val ensuredList = if (profileList.none { it.id == "default" }) {
            listOf(defaultProfile) + profileList
        } else {
            profileList
        }

        _profiles.value = ensuredList
        _activeProfileId.value = if (ensuredList.any { it.id == savedActiveId }) savedActiveId else "default"
        _openProfiles.value = setOf(_activeProfileId.value, "default")
    }

    fun getActiveProfile(): DbProfile {
        val activeId = _activeProfileId.value
        return _profiles.value.find { it.id == activeId } ?: defaultProfile
    }

    fun remoteSyncFileName(profileId: String, encrypted: Boolean): String {
        val base = if (profileId == "default") "expenses_database_sync" else "expenses_database_sync_$profileId"
        return if (encrypted) "$base.xpt" else "$base.db"
    }

    fun getProfileFile(context: Context, profile: DbProfile): File {
        return if (profile.id == "default") context.getDatabasePath("expenses_database")
        else context.getDatabasePath(profile.fileName)
    }

    private fun secureFlag(context: Context, profile: DbProfile): Boolean {
        val secureKey = if (profile.id == "default") "secure_mode_enabled" else "${profile.id}_secure_mode_enabled"
        return context.getSharedPreferences("app_settings", Context.MODE_PRIVATE).getBoolean(secureKey, false)
    }

    fun isLockedAtRest(context: Context, profile: DbProfile): Boolean {
        val xptFile = File(getProfileFile(context, profile).path + ".xpt")
        if (xptFile.exists()) return true
        val mode = DatabaseKeys.mode(profile.id)
        if (mode == DatabaseKeys.MODE_PASSWORD || mode == DatabaseKeys.MODE_DUAL_FACTOR) {
            return DatabaseKeys.isLocked(profile.id)
        }
        return false
    }

    fun isProfileEncrypted(context: Context, profile: DbProfile): Boolean = isLockedAtRest(context, profile)
    @Volatile var lastExportError: String? = null
        private set

    fun exportProfilePlain(context: Context, profile: DbProfile, dest: File): Boolean {
        lastExportError = null
        fun fail(reason: String): Boolean { lastExportError = reason; return false }

        val file = getProfileFile(context, profile)
        if (!file.exists()) return fail("Database file not found.")
        if (!EncryptedDb.looksEncrypted(file)) {
            if (!EncryptionService.isValidSQLite(file)) return fail("The database file is not readable.")
            copyFile(file, dest)
            return true
        }
        val key = try { DatabaseKeys.keyFor(profile.id) } catch (e: Exception) {
            return fail(e.message ?: "The database key is not available.")
        } ?: return fail("The database is locked. Unlock it and try again.")
        return try {
            EncryptedDb.encryptedToPlain(file, key, dest)
            if (EncryptionService.isValidSQLite(dest)) true else fail("The exported copy is empty.")
        } catch (e: Exception) {
            Log.e("DbProfileManager", "Plain export failed for ${profile.name}", e)
            fail("${e.javaClass.simpleName}: ${e.message.orEmpty().take(200)}")
        } finally {
            key.fill(0)
        }
    }

    fun writeToDocument(context: Context, src: File, dest: Uri) {
        check(src.length() > 0L) { "Nothing to save" }
        val resolver = context.contentResolver
        val out = try { resolver.openOutputStream(dest, "wt") } catch (_: Exception) { null } ?: resolver.openOutputStream(dest)
        checkNotNull(out) { "Could not open the chosen file" }.use { output ->
            FileInputStream(src).use { it.copyTo(output) }
        }
    }

    fun deleteIfEmpty(context: Context, dest: Uri) {
        try {
            val size = context.contentResolver.openFileDescriptor(dest, "r")?.use { it.statSize }
            if (size == 0L) android.provider.DocumentsContract.deleteDocument(context.contentResolver, dest)
        } catch (_: Exception) {}
    }

    fun unlockProfile(context: Context, profile: DbProfile, password: CharArray, onProgress: (Float) -> Unit = {}): Result<Unit> {
        val dbFile = getProfileFile(context, profile)
        val xptFile = File(dbFile.path + ".xpt")
        AppDatabase.closeDatabase(profile.id)

        if (xptFile.exists()) {
            val plain = File(dbFile.path + ".legacy_plain")
            val dec = EncryptionService.decryptFile(xptFile, plain, password, onProgress)
            if (dec.isFailure) {
                EncryptionService.wipeAndDelete(plain)
                return Result.failure(dec.exceptionOrNull() ?: Exception("Incorrect password"))
            }
            var key: ByteArray? = null
            return try {
                AppDatabase.sanitizeDatabaseForRoom(plain)
                key = DatabaseKeys.enrollPassword(profile.id, password)
                EncryptedDb.installPlainAsEncrypted(plain, dbFile, key)
                DatabaseKeys.commitPasswordMode(profile.id)
                DatabaseKeys.setSessionKey(profile.id, key)
                EncryptionService.wipeAndDelete(xptFile)
                Result.success(Unit)
            } catch (e: Exception) {
                Log.e("DbProfileManager", "Converting legacy encrypted database failed", e)
                Result.failure(e)
            } finally {
                key?.fill(0)
                EncryptionService.wipeAndDelete(plain)
            }
        }

        if (DatabaseKeys.isDualFactorMode(profile.id)) {
            if (!DatabaseKeys.isLocked(profile.id)) return Result.success(Unit)
            var derivedKey: EncryptionService.DerivedKey? = null
            var key: ByteArray? = null
            return try {
                
                derivedKey = DatabaseKeys.dualFactorDerivedKey(profile.id, password)
                    ?: return Result.failure(Exception("Incorrect Master Password"))
                key = try { DatabaseKeys.unwrapDualFactorKey(profile.id, derivedKey) }
                      catch (e: java.security.GeneralSecurityException) { null } 
                if (key != null && EncryptedDb.verifyKey(dbFile, key)) {
                    DatabaseKeys.setSessionKey(profile.id, key)
                    EncryptedPrefsHelper.putBackupKeyFor(profile.id, derivedKey)
                    Result.success(Unit)
                } else {
                    Result.failure(Exception("Incorrect Master Password"))
                }
            } catch (e: Exception) {
                Result.failure(e)
            } finally {
                key?.fill(0)
                derivedKey?.wipe()
            }
        }

        if (!DatabaseKeys.isPasswordMode(profile.id)) return Result.success(Unit) 
        if (!DatabaseKeys.isLocked(profile.id)) return Result.success(Unit)       

        return try {
            val key = DatabaseKeys.passwordKey(profile.id, password)
            if (EncryptedDb.verifyKey(dbFile, key)) {
                DatabaseKeys.setSessionKey(profile.id, key)
                key.fill(0)
                Result.success(Unit)
            } else {
                key.fill(0)
                Result.failure(Exception("Incorrect Master Password"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun ensureDualFactorWhereRequired(context: Context): Boolean {
        val prefs = context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
        var converted = false
        for (profile in _profiles.value) {
            val pfx = if (profile.id == "default") "" else "${profile.id}_"
            if (!prefs.getBoolean("${pfx}encrypt_remote_enabled", false)) continue
            if (prefs.getBoolean("${pfx}secure_mode_enabled", false)) continue
            if (DatabaseKeys.mode(profile.id) != DatabaseKeys.MODE_DEVICE) continue
            if (!getProfileFile(context, profile).exists()) continue
            val dk = EncryptedPrefsHelper.getBackupKeyFor(profile.id) ?: continue
            try {
                if (convertToDualFactorWithKey(context, profile, dk)) converted = true
            } catch (e: Exception) {
                Log.e("DbProfileManager", "Could not enforce master password on '${profile.name}'", e)
            } finally {
                dk.wipe()
            }
        }
        return converted
    }

    @Volatile var lastConversionError: Throwable? = null
        private set

    fun convertToDualFactorWithKey(context: Context, profile: DbProfile, derivedKey: EncryptionService.DerivedKey): Boolean {
        val dbFile = getProfileFile(context, profile)
        lastConversionError = null
        if (DatabaseKeys.mode(profile.id) == DatabaseKeys.MODE_DUAL_FACTOR) return true

        val current = try { DatabaseKeys.keyFor(profile.id) } catch (e: Exception) { lastConversionError = e; null } ?: run {
            if (lastConversionError == null) lastConversionError = IllegalStateException("The database key is not available")
            return false
        }
        var newKey: ByteArray? = null
        return try {
            AppDatabase.withDatabaseClosed(profile.id) {
                if (EncryptedDb.looksEncrypted(dbFile) && !EncryptedDb.verifyKey(dbFile, current)) {
                    newKey = DatabaseKeys.unwrapDualFactorKey(profile.id, derivedKey)
                    check(newKey?.let { EncryptedDb.verifyKey(dbFile, it) } == true) { "The database key does not match the database file" }
                } else {
                    newKey = DatabaseKeys.enrollDualFactor(profile.id, derivedKey)
                    if (dbFile.exists()) EncryptedDb.reencrypt(dbFile, current, newKey!!)
                }
                DatabaseKeys.commitDualFactorMode(profile.id)
                DatabaseKeys.setSessionKey(profile.id, newKey!!)
            }
            true
        } catch (e: Exception) {
            Log.e("DbProfileManager", "Converting ${profile.name} to Dual-Factor mode failed", e)
            lastConversionError = e
            false
        } finally {
            current.fill(0)
            newKey?.fill(0)
        }
    }

    fun convertToDualFactor(context: Context, profile: DbProfile, password: CharArray): Boolean {
        var derivedKey: EncryptionService.DerivedKey? = null
        return try {
            derivedKey = EncryptionService.deriveBackupKey(password)
            convertToDualFactorWithKey(context, profile, derivedKey)
        } catch (e: Exception) {
            Log.e("DbProfileManager", "Converting ${profile.name} to Dual-Factor failed", e)
            false
        } finally {
            derivedKey?.wipe()
        }
    }

    fun convertToDeviceKey(context: Context, profile: DbProfile): Boolean {
        val dbFile = getProfileFile(context, profile)
        if (DatabaseKeys.mode(profile.id) == DatabaseKeys.MODE_DEVICE) return true
        val current = DatabaseKeys.keyFor(profile.id) ?: return false
        val device = DatabaseKeys.deviceKey(profile.id)
        return try {
            AppDatabase.withDatabaseClosed(profile.id) {
                if (dbFile.exists()) EncryptedDb.reencrypt(dbFile, current, device)
                DatabaseKeys.commitDeviceMode(profile.id)
            }
            true
        } catch (e: Exception) {
            Log.e("DbProfileManager", "Switching ${profile.name} back to the device key failed", e)
            false
        } finally {
            current.fill(0)
            device.fill(0)
        }
    }

    private fun persistProfiles() {
        try {
            val encoded = json.encodeToString(_profiles.value)
            EncryptedPrefsHelper.putString(PREF_PROFILES_KEY, encoded)
            EncryptedPrefsHelper.putString(PREF_ACTIVE_PROFILE_KEY, _activeProfileId.value)
        } catch (e: Exception) {
            Log.e("DbProfileManager", "Failed to persist profiles", e)
        }
    }

    enum class EncryptAtRestResult {
        NOT_SECURE,                 
        NOTHING_TO_ENCRYPT,         
        ALREADY_ENCRYPTED,          
        ENCRYPTED,                  
        ENCRYPTED_LEFTOVER_FILES,   
        FAILED_NO_PASSWORD,         
        FAILED_ENCRYPTION,          
        FAILED_CLEANUP;             

        val isLocked: Boolean get() = this == ENCRYPTED || this == ENCRYPTED_LEFTOVER_FILES || this == ALREADY_ENCRYPTED
        val isFailure: Boolean get() = this == FAILED_NO_PASSWORD || this == FAILED_ENCRYPTION || this == FAILED_CLEANUP
    }

    suspend fun encryptProfileIfSecure(context: Context, profile: DbProfile, explicitPassword: String? = null): EncryptAtRestResult = withContext(Dispatchers.IO) {
        val secureKey = if (profile.id == "default") "secure_mode_enabled" else "${profile.id}_secure_mode_enabled"
        val prefs = context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
        val isSecure = prefs.getBoolean(secureKey, false)
        if (!isSecure) return@withContext EncryptAtRestResult.NOT_SECURE

        val dbFile = getProfileFile(context, profile)
        val xptFile = File(dbFile.path + ".xpt")

        if (xptFile.exists()) return@withContext EncryptAtRestResult.ALREADY_ENCRYPTED
        if (!dbFile.exists()) return@withContext EncryptAtRestResult.NOTHING_TO_ENCRYPT

        if (!DatabaseKeys.isPasswordMode(profile.id)) {
        
            val sessionPass = getSessionPassword(profile.id)
            val passToUse: CharArray? = when {
                !explicitPassword.isNullOrBlank() -> explicitPassword.toCharArray()
                sessionPass != null && sessionPass.isNotEmpty() -> sessionPass.copyOf()
                else -> null
            }
            if (passToUse == null || passToUse.isEmpty()) {
                passToUse?.fill('\u0000')
                Log.e("DbProfileManager", "Cannot lock '${profile.name}': no master password available")
                SecureLockNotifier.notifyFailure(
                    context,
                    "Ultra Secure Mode could not lock \"${profile.name}\" because the Master Password is not available in this session. Your data is still protected by the device key only. Open FinTrack > Database and re-enter your Master Password."
                )
                return@withContext EncryptAtRestResult.FAILED_NO_PASSWORD
            }

            AppDatabase.closeDatabase(profile.id)
            when (AppDatabase.ensureEncryptedFile(dbFile, profile.id)) {
                AppDatabase.FileState.CONVERSION_FAILED, AppDatabase.FileState.KEY_UNAVAILABLE -> {
                    passToUse.fill('\u0000')
                    val reason = AppDatabase.lastEncryptionFailure
                    SecureLockNotifier.notifyFailure(
                        context,
                        "Ultra Secure Mode could not encrypt \"${profile.name}\"." +
                            (if (reason != null) " Reason: $reason." else "") + " Your data is still unlocked."
                    )
                    return@withContext EncryptAtRestResult.FAILED_ENCRYPTION
                }
                else -> {}
            }
            var oldKey: ByteArray? = null
            var newKey: ByteArray? = null
            try {
                oldKey = DatabaseKeys.keyFor(profile.id) ?: throw IllegalStateException("Device key unavailable")
                val from = oldKey
                val to = DatabaseKeys.enrollPassword(profile.id, passToUse).also { newKey = it }
                AppDatabase.withDatabaseClosed(profile.id) {
                    EncryptedDb.reencrypt(dbFile, from, to)
                    DatabaseKeys.commitPasswordMode(profile.id)
                }
            } catch (e: Exception) {
                Log.e("DbProfileManager", "Locking '${profile.name}' failed", e)
                SecureLockNotifier.notifyFailure(
                    context,
                    "Ultra Secure Mode could not lock \"${profile.name}\" (${e.message ?: "unexpected error"}). Your data is still unlocked."
                )
                return@withContext EncryptAtRestResult.FAILED_ENCRYPTION
            } finally {
                passToUse.fill('\u0000')
                oldKey?.fill(0)
                newKey?.fill(0)
            }
        }

        AppDatabase.closeDatabase(profile.id)
        DatabaseKeys.lock(profile.id)
        val leftovers = listOf(File(dbFile.path + "-shm"), File(dbFile.path + "-wal"), File(dbFile.path + "-journal"))
            .filter { file ->
                if (file.exists()) {
                    EncryptionService.wipeAndDelete(file)
                    file.exists()
                } else false
            }

        clearSessionPassword(profile.id)

        _profiles.value = _profiles.value.map {
            if (it.id == profile.id) it.copy(isEncrypted = true) else it
        }
        _openProfiles.value = _openProfiles.value - profile.id
        persistProfiles()
        Log.d("DbProfileManager", "Locked profile ${profile.name}.")

        if (leftovers.isNotEmpty()) {
            SecureLockNotifier.notifyFailure(
                context,
                "\"${profile.name}\" was locked, but temporary database files (${leftovers.joinToString { it.name.substringAfterLast('-') }}) could not be deleted."
            )
            return@withContext EncryptAtRestResult.ENCRYPTED_LEFTOVER_FILES
        }
        EncryptAtRestResult.ENCRYPTED
    }

    suspend fun decryptAndSwitchProfile(
        context: Context,
        profileId: String,
        password: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        AppDatabase.databaseMutex.withLock {
            val profile = _profiles.value.find { it.id == profileId }
                ?: return@withContext Result.failure(Exception("Profile not found"))

            val dbFile = getProfileFile(context, profile)
            val xptFile = File(dbFile.path + ".xpt")

            val passChars = password.toCharArray()
            val unlocked = unlockProfile(context, profile, passChars)
            passChars.fill('\u0000')
            if (unlocked.isFailure) {
                val err = unlocked.exceptionOrNull()?.message ?: "Incorrect Master Password"
                return@withContext Result.failure(Exception(err))
            }

            setSessionPassword(profileId, password)

            _profiles.value = _profiles.value.map {
                if (it.id == profile.id) it.copy(isEncrypted = false) else it
            }

            val currentActive = getActiveProfile()
            if (currentActive.id != profile.id) {
                encryptProfileIfSecure(context, currentActive)
            }

            _activeProfileId.value = profile.id
            _openProfiles.value = _openProfiles.value + profile.id
            persistProfiles()

            Result.success(Unit)
        }
    }

    suspend fun switchProfile(context: Context, targetProfileId: String) = withContext(Dispatchers.IO) {
        AppDatabase.databaseMutex.withLock {
            val currentActive = getActiveProfile()
            if (currentActive.id == targetProfileId) return@withContext

            val targetProfile = _profiles.value.find { it.id == targetProfileId } ?: return@withContext

            encryptProfileIfSecure(context, currentActive)

            Log.d("DbProfileManager", "Switching active database profile to ${targetProfile.name} (ID: ${targetProfile.id})")

            _activeProfileId.value = targetProfile.id
            _openProfiles.value = _openProfiles.value + targetProfile.id
            persistProfiles()
        }
    }

    suspend fun createNewProfile(context: Context, dbName: String): DbProfile = withContext(Dispatchers.IO) {
        AppDatabase.databaseMutex.withLock {
            val id = "profile_" + System.currentTimeMillis()
            val fileName = "fintrack_profile_$id.db"
            val newFile = context.getDatabasePath(fileName)
            newFile.parentFile?.mkdirs()

            if (newFile.exists()) EncryptionService.wipeAndDelete(newFile)

            val newProfile = DbProfile(
                id = id,
                name = dbName,
                fileName = fileName,
                originalPath = null
            )

            val currentActive = getActiveProfile()
            encryptProfileIfSecure(context, currentActive)

            _profiles.value = _profiles.value + newProfile
            _openProfiles.value = _openProfiles.value + id
            _activeProfileId.value = id
            persistProfiles()

            newProfile
        }
    }

    suspend fun importProfile(
        context: Context,
        sourceFile: File,
        originalUri: Uri?,
        displayName: String,
        isEncrypted: Boolean = false
    ): DbProfile = withContext(Dispatchers.IO) {
        AppDatabase.databaseMutex.withLock {
            val id = "profile_" + System.currentTimeMillis()
            val fileName = "fintrack_profile_$id.db"
            val slotFile = context.getDatabasePath(fileName)
            slotFile.parentFile?.mkdirs()

            val plainCopy = File(slotFile.path + ".import_plain")
            try {
                copyFile(sourceFile, plainCopy)
                AppDatabase.sanitizeDatabaseForRoom(plainCopy)
                val deviceKey = DatabaseKeys.deviceKey(id)
                try {
                    EncryptedDb.installPlainAsEncrypted(plainCopy, slotFile, deviceKey)
                } finally {
                    deviceKey.fill(0)
                }
            } catch (e: Exception) {
                DatabaseKeys.forget(id)
                EncryptedDb.deleteDbFiles(slotFile)
                throw e
            } finally {
                EncryptedDb.deleteDbFiles(plainCopy, wipePlaintext = true)
            }

            val newProfile = DbProfile(
                id = id,
                name = displayName,
                fileName = fileName,
                originalPath = originalUri?.toString(),
                isEncrypted = isEncrypted
            )

            val currentActive = getActiveProfile()
            encryptProfileIfSecure(context, currentActive)

            _profiles.value = _profiles.value + newProfile
            _openProfiles.value = _openProfiles.value + id
            _activeProfileId.value = id
            persistProfiles()

            newProfile
        }
    }

    suspend fun closeAndSaveProfile(
        context: Context,
        profileToClose: DbProfile,
        saveDestUri: Uri? = null
    ): Boolean = withContext(Dispatchers.IO) {
        AppDatabase.databaseMutex.withLock {

            AppDatabase.closeDatabase(profileToClose.id)

            val sourceDbFile = if (profileToClose.id == "default") {
                context.getDatabasePath("expenses_database")
            } else {
                context.getDatabasePath(profileToClose.fileName)
            }

            val targetUri: Uri? = saveDestUri ?: profileToClose.originalPath?.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
            if (targetUri != null) {
                
                val plainTmp = File(context.cacheDir, "close_save_${System.currentTimeMillis()}.db")
                try {
                    if (!exportProfilePlain(context, profileToClose, plainTmp)) {
                        deleteIfEmpty(context, targetUri)
                        return@withContext false
                    }
                    writeToDocument(context, plainTmp, targetUri)
                } catch (e: Exception) {
                    Log.e("DbProfileManager", "Failed to save to $targetUri", e)
                    lastExportError = e.message ?: e.javaClass.simpleName
                    deleteIfEmpty(context, targetUri)
                    return@withContext false
                } finally {
                    EncryptedDb.deleteDbFiles(plainTmp, wipePlaintext = true)
                }
            }

            if (profileToClose.id != "default") {
                
                EncryptedPrefsHelper.removeBackupKeyFor(profileToClose.id)
                DatabaseKeys.forget(profileToClose.id)
                context.getSharedPreferences("app_settings", Context.MODE_PRIVATE).edit()
                    .remove("${profileToClose.id}_encrypt_remote_enabled")
                    .remove("${profileToClose.id}_secure_mode_enabled")
                    .apply()
                clearSessionPassword(profileToClose.id)
            }

            val updatedOpen = _openProfiles.value - profileToClose.id
            _openProfiles.value = if (updatedOpen.isEmpty()) setOf("default") else updatedOpen

            val updatedList = _profiles.value.filter { it.id != profileToClose.id }
            _profiles.value = if (updatedList.isEmpty()) listOf(defaultProfile) else updatedList

            if (profileToClose.id != "default" && sourceDbFile.exists()) {
                EncryptionService.wipeAndDelete(sourceDbFile)
            }

            if (profileToClose.id == _activeProfileId.value) {
                _activeProfileId.value = _openProfiles.value.firstOrNull() ?: "default"
            }

            persistProfiles()
        }
        true
    }

    private fun copyFile(src: File, dest: File) {
        if (!src.exists()) return
        dest.parentFile?.mkdirs()
        FileInputStream(src).use { input ->
            FileOutputStream(dest).use { output ->
                input.copyTo(output)
            }
        }
    }
}
