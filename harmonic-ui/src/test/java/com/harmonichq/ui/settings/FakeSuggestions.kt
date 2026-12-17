package com.harmonichq.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Suggested boluses' settings, made up, kept in memory. */
class FakeSuggestions(settings: SuggestionSettings = SuggestionSettings()) : SuggestionsLink {
    override var settings by mutableStateOf(settings)
        private set

    override fun turn(on: Boolean) {
        settings = settings.copy(on = on)
    }
}
