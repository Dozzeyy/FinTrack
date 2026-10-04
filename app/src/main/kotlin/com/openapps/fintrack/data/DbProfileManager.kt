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

    fun getProfileFile(context: Context, profile: DbProfile): File {
        return if (profile.id == "default") context.getDatabasePath("expenses_database")
        else context.getDatabasePath(profile.fileName)
    }

    fun isProfileEncrypted(context: Context, profile: DbProfile): Boolean {
        val dbFile = getProfileFile(context, profile)
        val xptFile = File(dbFile.path + ".xpt")
        return profile.isEncrypted || xptFile.exists()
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

    suspend fun encryptProfileIfSecure(context: Context, profile: DbProfile) = withContext(Dispatchers.IO) {
        val secureKey = if (profile.id == "default") "secure_mode_enabled" else "${profile.id}_secure_mode_enabled"
        val passKey = if (profile.id == "default") "remote_master_password" else "${profile.id}_remote_master_password"
        
        val prefs = context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
        val isSecure = prefs.getBoolean(secureKey, false)
        val masterPass = EncryptedPrefsHelper.getString(passKey, "") ?: ""

        if (isSecure && masterPass.isNotBlank()) {
            val dbFile = getProfileFile(context, profile)
            val xptFile = File(dbFile.path + ".xpt")

            AppDatabase.closeDatabase(profile.id)

            if (dbFile.exists()) {
                val passChars = masterPass.toCharArray()
                val res = EncryptionService.encryptFile(dbFile, xptFile, passChars)
                passChars.fill('\u0000')

                if (res.isSuccess) {
                    dbFile.delete()
                    File(dbFile.path + "-shm").delete()
                    File(dbFile.path + "-wal").delete()
                    File(dbFile.path + "-journal").delete()

                    EncryptedPrefsHelper.putString(passKey, "")

                    _profiles.value = _profiles.value.map {
                        if (it.id == profile.id) it.copy(isEncrypted = true) else it
                    }
                    _openProfiles.value = _openProfiles.value - profile.id
                    persistProfiles()
                    Log.d("DbProfileManager", "Encrypted profile ${profile.name} at rest upon switch out.")
                }
            }
        }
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

            if (xptFile.exists()) {
                AppDatabase.closeDatabase(profile.id)
                val passChars = password.toCharArray()
                val res = EncryptionService.decryptFile(xptFile, dbFile, passChars)
                passChars.fill('\u0000')

                if (res.isFailure) {
                    val err = res.exceptionOrNull()?.message ?: "Incorrect Master Password"
                    return@withContext Result.failure(Exception(err))
                }

                xptFile.delete()
            }

            val passKey = if (profile.id == "default") "remote_master_password" else "${profile.id}_remote_master_password"
            EncryptedPrefsHelper.putString(passKey, password)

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

            if (newFile.exists()) newFile.delete()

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

            copyFile(sourceFile, slotFile)
            AppDatabase.sanitizeDatabaseForRoom(slotFile)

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
    ) = withContext(Dispatchers.IO) {
        AppDatabase.databaseMutex.withLock {

            AppDatabase.closeDatabase(profileToClose.id)

            val sourceDbFile = if (profileToClose.id == "default") {
                context.getDatabasePath("expenses_database")
            } else {
                context.getDatabasePath(profileToClose.fileName)
            }

            if (saveDestUri != null) {
                try {
                    context.contentResolver.openOutputStream(saveDestUri)?.use { output ->
                        if (sourceDbFile.exists()) {
                            FileInputStream(sourceDbFile).use { input -> input.copyTo(output) }
                        }
                    }
                    Log.d("DbProfileManager", "Saved profile ${profileToClose.name} to SAF Uri: $saveDestUri")
                } catch (e: Exception) {
                    Log.e("DbProfileManager", "Failed to save to SAF Uri: $saveDestUri", e)
                }
            } else if (!profileToClose.originalPath.isNullOrBlank()) {
                try {
                    val uri = Uri.parse(profileToClose.originalPath)
                    context.contentResolver.openOutputStream(uri)?.use { output ->
                        if (sourceDbFile.exists()) {
                            FileInputStream(sourceDbFile).use { input -> input.copyTo(output) }
                        }
                    }
                    Log.d("DbProfileManager", "Saved profile ${profileToClose.name} to original path: ${profileToClose.originalPath}")
                } catch (e: Exception) {
                    Log.e("DbProfileManager", "Failed to save to original path: ${profileToClose.originalPath}", e)
                }
            }

            val updatedOpen = _openProfiles.value - profileToClose.id
            _openProfiles.value = if (updatedOpen.isEmpty()) setOf("default") else updatedOpen

            val updatedList = _profiles.value.filter { it.id != profileToClose.id }
            _profiles.value = if (updatedList.isEmpty()) listOf(defaultProfile) else updatedList

            if (profileToClose.id != "default" && sourceDbFile.exists()) {
                sourceDbFile.delete()
            }

            if (profileToClose.id == _activeProfileId.value) {
                _activeProfileId.value = _openProfiles.value.firstOrNull() ?: "default"
            }

            persistProfiles()
        }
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
