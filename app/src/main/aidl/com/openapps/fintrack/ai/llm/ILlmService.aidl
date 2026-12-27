// FinTrack - SPDX-License-Identifier: GPL-3.0-or-later
package com.openapps.fintrack.ai.llm;

import com.openapps.fintrack.ai.llm.ILlmTextCallback;

interface ILlmService {
    String load(in ParcelFileDescriptor model, int contextSize, int threads, in String[] cpuLibPaths);

    void unload();

    String modelInfo();

    int countTokens(in String[] roles, in String[] contents, boolean enableThinking);

    boolean checkGrammar(String grammar);

    int generate(in String[] roles, in String[] contents, boolean enableThinking, String grammar,
                 int maxTokens, float temperature, float topP, int topK, int seed,
                 ILlmTextCallback callback, out String[] textOut);

    void cancel();

    void resetCache();

    String lastError();

    String loadEmbedder(in ParcelFileDescriptor model, in String[] cpuLibPaths);

    void unloadEmbedder();

    float[] embed(in String[] texts);

    int embeddingSize();
}
