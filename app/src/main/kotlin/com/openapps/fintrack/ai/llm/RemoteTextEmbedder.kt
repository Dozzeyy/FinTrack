/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.openapps.fintrack.ai.llm

import com.openapps.fintrack.ai.model.CatalogModel
import com.openapps.fintrack.ai.tools.TextEmbedder
import java.io.File

class RemoteTextEmbedder(
    private val engine: RemoteLlmEngine,
    private val file: File,
    private val model: CatalogModel?
) : TextEmbedder {

    override val modelId: String = file.name

    private suspend fun ready(): Boolean = try {
        engine.loadEmbedder(file)
        true
    } catch (_: Exception) {
        false
    }

    override suspend fun embedDocuments(texts: List<String>): List<FloatArray>? {
        if (!ready()) return null
        return engine.embed(texts.map { (model?.documentPrefix ?: "") + it })
    }

    override suspend fun embedQuery(text: String): FloatArray? {
        if (!ready()) return null
        return engine.embed(listOf((model?.queryPrefix ?: "") + text))?.firstOrNull()
    }
}
