// FinTrack - SPDX-License-Identifier: GPL-3.0-or-later
package com.openapps.fintrack.ai.llm;

oneway interface ILlmTextCallback {
    void onText(String chunk);
}
