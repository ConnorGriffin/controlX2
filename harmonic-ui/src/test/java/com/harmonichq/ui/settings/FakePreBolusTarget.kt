package com.harmonichq.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** The pre-bolus target, kept in memory: 80 unless a test says otherwise. */
class FakePreBolusTarget(target: Int = 80) : PreBolusTargetLink {
    override var target by mutableStateOf(target)
        private set

    override fun set(mgdl: Int) {
        target = mgdl
    }
}
