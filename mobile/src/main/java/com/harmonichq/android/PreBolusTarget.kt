package com.harmonichq.android

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.harmonichq.ui.now.PreBolus

/** The pre-bolus target (#54), in mg/dL, in the app's preferences: 80 until he changes it in Settings. */
class PreBolusTarget private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("harmonic-prebolus", Context.MODE_PRIVATE)

    var target by mutableStateOf(prefs.getInt("target", PreBolus.DEFAULT_TARGET))
        private set

    fun set(mgdl: Int) {
        prefs.edit().putInt("target", mgdl).apply()
        target = mgdl
    }

    companion object {
        private var instance: PreBolusTarget? = null
        fun of(context: Context) = instance ?: PreBolusTarget(context.applicationContext).also { instance = it }
    }
}
