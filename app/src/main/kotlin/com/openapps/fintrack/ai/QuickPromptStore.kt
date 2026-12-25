/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.ai

import android.content.Context
import android.util.Log
import com.openapps.fintrack.ai.chat.QuickPrompts
import com.openapps.fintrack.data.EncryptedPrefsHelper

class QuickPromptStore(private val context: Context) {

    private companion object {
        const val TAG = "QuickPromptStore"
        const val KEY_PROMPTS = "ai_quick_prompts"
        const val KEY_SHOW = "ai_quick_prompts_show"
        const val PLAIN_PREFS = "app_settings"
    }

    val isSecure: Boolean get() = EncryptedPrefsHelper.isAvailable

    init {
        migrateFromPlainPrefs()
    }

    fun load(): List<String> = QuickPrompts.decode(EncryptedPrefsHelper.getString(KEY_PROMPTS, null))

    fun save(prompts: List<String>): Boolean {
        if (!isSecure) return false
        EncryptedPrefsHelper.putString(KEY_PROMPTS, QuickPrompts.encode(prompts))
        return true
    }

    fun isShown(): Boolean = EncryptedPrefsHelper.getBoolean(KEY_SHOW, true)

    fun setShown(show: Boolean): Boolean {
        if (!isSecure) return false
        EncryptedPrefsHelper.putBoolean(KEY_SHOW, show)
        return true
    }

    private fun migrateFromPlainPrefs() {
        try {
            val plain = context.getSharedPreferences(PLAIN_PREFS, Context.MODE_PRIVATE)
            if (!plain.contains(KEY_PROMPTS) && !plain.contains(KEY_SHOW)) return
            if (!isSecure) return
            plain.getString(KEY_PROMPTS, null)?.let { json ->
                if (EncryptedPrefsHelper.getString(KEY_PROMPTS, null) == null) {
                    EncryptedPrefsHelper.putString(KEY_PROMPTS, QuickPrompts.encode(QuickPrompts.decode(json)))
                }
            }
            if (plain.contains(KEY_SHOW)) EncryptedPrefsHelper.putBoolean(KEY_SHOW, plain.getBoolean(KEY_SHOW, true))
            plain.edit().remove(KEY_PROMPTS).remove(KEY_SHOW).commit()
        } catch (e: Exception) {
            Log.e(TAG, "Could not migrate quick prompts", e)
        }
    }

    fun legacyPlain(): List<String>? = try {
        context.getSharedPreferences(PLAIN_PREFS, Context.MODE_PRIVATE).getString(KEY_PROMPTS, null)?.let { QuickPrompts.decode(it) }
    } catch (_: Exception) { null }
}
