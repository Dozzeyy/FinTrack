/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.ai.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.openapps.fintrack.ai.AiAssistantManager
import com.openapps.fintrack.ai.QuickPromptStore
import com.openapps.fintrack.ai.chat.MemoryFact
import com.openapps.fintrack.ai.chat.SavedExample
import com.openapps.fintrack.ai.chat.QuickPrompts
import com.openapps.fintrack.ai.model.CatalogModel
import com.openapps.fintrack.ai.model.InstalledModel
import com.openapps.fintrack.ai.model.ModelCatalog
import com.openapps.fintrack.ai.model.ModelDownloadWorker
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DownloadUi(
    val model: CatalogModel?,
    val running: Boolean,
    val phase: String,
    val progress: Float,
    val doneBytes: Long,
    val totalBytes: Long,
    val error: String?
)

@HiltViewModel
class AiChatViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    val manager: AiAssistantManager
) : ViewModel() {

    val messages = manager.messages
    val busy = manager.busy
    val engineState = manager.engineState

    private val _installed = MutableStateFlow(manager.store.installed())
    val installed: StateFlow<List<InstalledModel>> = _installed.asStateFlow()

    private val _importProgress = MutableStateFlow<Float?>(null)
    val importProgress: StateFlow<Float?> = _importProgress.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    private var importJob: Job? = null
    private val prefs get() = context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)

    private fun toUi(infos: List<WorkInfo>, model: CatalogModel?): DownloadUi? {
        val info = infos.lastOrNull() ?: return null
        return when (info.state) {
            WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED ->
                DownloadUi(model, true, "queued", 0f, 0, 0, null)
            WorkInfo.State.RUNNING -> DownloadUi(
                model, true,
                info.progress.getString(ModelDownloadWorker.KEY_PHASE) ?: "download",
                info.progress.getFloat(ModelDownloadWorker.KEY_PROGRESS, 0f),
                info.progress.getLong(ModelDownloadWorker.KEY_DONE_BYTES, 0),
                info.progress.getLong(ModelDownloadWorker.KEY_TOTAL_BYTES, model?.sizeBytes ?: 0),
                null
            )
            WorkInfo.State.SUCCEEDED -> {
                onModelsChanged()
                DownloadUi(model, false, "done", 1f, 0, 0, null)
            }
            WorkInfo.State.FAILED -> DownloadUi(model, false, "failed", 0f, 0, 0,
                info.outputData.getString(ModelDownloadWorker.KEY_ERROR) ?: "Download failed")
            WorkInfo.State.CANCELLED -> null
        }
    }

    val download: StateFlow<DownloadUi?> = WorkManager.getInstance(context)
        .getWorkInfosForUniqueWorkFlow(ModelDownloadWorker.UNIQUE_NAME)
        .map { toUi(it, ModelCatalog.byId(prefs.getString(PREF_DOWNLOADING, null))) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val embedderDownload: StateFlow<DownloadUi?> = WorkManager.getInstance(context)
        .getWorkInfosForUniqueWorkFlow(ModelDownloadWorker.UNIQUE_NAME_EMBEDDER)
        .map { toUi(it, ModelCatalog.NOMIC_EMBED) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _hasNotesModel = MutableStateFlow(manager.hasNotesSearchModel())
    val hasNotesModel: StateFlow<Boolean> = _hasNotesModel.asStateFlow()

    private val _deepAnalysis = MutableStateFlow(manager.deepAnalysis)
    val deepAnalysis: StateFlow<Boolean> = _deepAnalysis.asStateFlow()

    fun setDeepAnalysis(on: Boolean) {
        manager.deepAnalysis = on
        _deepAnalysis.value = on
    }

    fun downloadNotesModel(allowMobileData: Boolean) = ModelDownloadWorker.enqueue(context, ModelCatalog.NOMIC_EMBED, allowMobileData)

    fun cancelNotesModelDownload() = ModelDownloadWorker.cancel(context, embedder = true)

    fun deleteNotesModel() {
        manager.deleteNotesSearchModel()
        _hasNotesModel.value = false
    }

    val recommended: CatalogModel get() = manager.store.recommended()
    val ramGb: Double get() = manager.store.totalRamGb()

    fun onScreenShown() {
        onModelsChanged()
        manager.ensureLoaded()
        autoInstallNotesModel()
        refreshMemory()
    }

    private fun autoInstallNotesModel() {
        if (autoInstallTried || manager.hasNotesSearchModel() || manager.store.installed().isEmpty()) return
        autoInstallTried = true
        ModelDownloadWorker.enqueue(context, ModelCatalog.NOMIC_EMBED, prefs.getBoolean(PREF_MOBILE_DATA, false), restart = false)
    }

    private fun onModelsChanged() {
        _installed.value = manager.store.installed()
        _hasNotesModel.value = manager.hasNotesSearchModel()
        manager.refresh()
    }

    fun send(text: String) = manager.ask(text)
    fun stop() = manager.stop()
    fun clearChat() = manager.clearChat()

    fun startDownload(model: CatalogModel, allowMobileData: Boolean) {
        prefs.edit().putString(PREF_DOWNLOADING, model.id).putBoolean(PREF_MOBILE_DATA, allowMobileData).apply()
        ModelDownloadWorker.enqueue(context, model, allowMobileData)
        if (!manager.hasNotesSearchModel()) {
            ModelDownloadWorker.enqueue(context, ModelCatalog.NOMIC_EMBED, allowMobileData, restart = false)
        }
    }

    fun cancelDownload() = ModelDownloadWorker.cancel(context)

    fun import(uri: Uri) {
        if (importJob?.isActive == true) return
        importJob = viewModelScope.launch {
            _importProgress.value = 0f
            try {
                val m = manager.store.import(uri) { _importProgress.value = it }
                manager.store.selectedFileName = m.file.name
                onModelsChanged()
                manager.select(m)
                _notice.value = "Imported ${m.name}"
            } catch (e: Exception) {
                _notice.value = e.message ?: "Import failed"
            } finally {
                _importProgress.value = null
            }
        }
    }

    fun select(model: InstalledModel) {
        manager.select(model)
        _installed.value = manager.store.installed()
    }

    fun delete(model: InstalledModel) {
        manager.delete(model)
        _installed.value = manager.store.installed().filter { it.file != model.file }
    }

    fun selectedFile(): String? = manager.store.selected()?.file?.name

    fun consumeNotice() { _notice.value = null }

    private val _facts = MutableStateFlow<List<MemoryFact>>(emptyList())
    val facts: StateFlow<List<MemoryFact>> = _facts.asStateFlow()
    private val _examples = MutableStateFlow<List<SavedExample>>(emptyList())
    val examples: StateFlow<List<SavedExample>> = _examples.asStateFlow()

    init {
        viewModelScope.launch { manager.memoryVersion.collect { refreshMemory() } }
    }

    fun refreshMemory() {
        viewModelScope.launch {
            try {
                _facts.value = manager.facts()
                _examples.value = manager.examples()
            } catch (_: Exception) {
                _facts.value = emptyList(); _examples.value = emptyList()
            }
        }
    }

    fun confirmRemember(msgId: Long, index: Int, text: String) = manager.confirmRemember(msgId, index, text)
    fun confirmForget(msgId: Long, index: Int, factId: Long) = manager.confirmForget(msgId, index, factId)
    fun dismissProposal(msgId: Long, index: Int) = manager.dismissProposal(msgId, index)
    fun rate(msgId: Long, up: Boolean) = manager.rate(msgId, up)
    fun addFact(text: String) { manager.addFact(text) }
    fun updateFact(id: Long, text: String) { manager.updateFact(id, text) }
    fun deleteFact(id: Long) { manager.deleteFact(id) }
    fun deleteExample(id: Long) { manager.deleteExample(id) }
    fun clearMemory() { manager.clearMemory() }

    private val quickStore = QuickPromptStore(context)

    private val _quickPrompts = MutableStateFlow(
        if (quickStore.isSecure) quickStore.load() else quickStore.legacyPlain() ?: QuickPrompts.DEFAULTS
    )
    val quickPrompts: StateFlow<List<String>> = _quickPrompts.asStateFlow()

    private val _showQuickPrompts = MutableStateFlow(quickStore.isShown())
    val showQuickPrompts: StateFlow<Boolean> = _showQuickPrompts.asStateFlow()

    private var warnedInsecure = false

    private fun saveQuick(list: List<String>) {
        val clean = QuickPrompts.normalise(list)
        _quickPrompts.value = clean
        if (!quickStore.save(clean)) warnNotSaved()
    }

    private fun warnNotSaved() {
        if (warnedInsecure) return
        warnedInsecure = true
        _notice.value = "Secure storage isn't available on this device, so quick prompt changes last only until the app closes."
    }

    fun addQuickPrompt(text: String): Boolean {
        if (_quickPrompts.value.size >= QuickPrompts.MAX_COUNT) return false
        saveQuick(QuickPrompts.add(_quickPrompts.value, text))
        return true
    }

    fun editQuickPrompt(index: Int, text: String) = saveQuick(QuickPrompts.replace(_quickPrompts.value, index, text))
    fun deleteQuickPrompt(index: Int) = saveQuick(QuickPrompts.remove(_quickPrompts.value, index))
    fun moveQuickPrompt(index: Int, delta: Int) = saveQuick(QuickPrompts.move(_quickPrompts.value, index, delta))
    fun resetQuickPrompts() = saveQuick(QuickPrompts.DEFAULTS)

    fun setShowQuickPrompts(show: Boolean) {
        _showQuickPrompts.value = show
        if (!quickStore.setShown(show)) warnNotSaved()
    }

    private companion object {
        const val PREF_DOWNLOADING = "ai_downloading_model"
        const val PREF_MOBILE_DATA = "ai_download_mobile_data"

        @Volatile var autoInstallTried = false
    }
}
