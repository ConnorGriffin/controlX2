package com.harmonichq.data

import android.app.Activity
import android.graphics.Typeface
import android.os.Bundle
import android.util.Log
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.jwoglom.controlx2.db.historylog.HistoryLogDatabase
import com.jwoglom.controlx2.db.historylog.HistoryLogRepo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File

/**
 * The one-time move of the website's history, which Connor opens over adb.
 *
 * "Compare" prints how the phone's own pump history matches the website's.
 * "Move" copies the website's history in and prints the per-table check. Each
 * report also goes to logcat (tag HarmonicData) and to a file beside the export.
 */
class MoveHistoryActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var output: TextView
    private val buttons = mutableListOf<Button>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val export = HarmonicData.exportFile(this)
        output = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 11f
            setTextIsSelectable(true)
            text = if (export.exists()) "Export found: ${export.path}\nPump time zone: ${HarmonicData.pumpZone()}"
            else "No export at ${export.path}.\nPush it there with adb first."
        }
        val compare = button("Compare with the website") {
            val repo = HistoryLogRepo(HistoryLogDatabase.getDatabase(this).historyLogDao())
            HarmonicData.compareWithWebsite(this, export, repo)
        }
        val move = button("Move the website's history") { HarmonicData.moveHistory(this, export) }
        buttons.forEach { it.isEnabled = export.exists() }
        setContentView(ScrollView(this).apply {
            addView(LinearLayout(this@MoveHistoryActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(32, 32, 32, 32)
                addView(compare)
                addView(move)
                addView(output)
            })
        })
    }

    private fun button(label: String, run: suspend () -> HarmonicData.Report) =
        Button(this).apply {
            text = label
            setOnClickListener {
                buttons.forEach { it.isEnabled = false }
                output.text = "$label…"
                scope.launch {
                    val text = try {
                        run().text
                    } catch (e: Exception) {
                        Log.e(TAG, label, e)
                        "$label failed: $e"
                    }
                    output.text = text
                    text.lines().forEach { Log.i(TAG, it) }
                    File(getExternalFilesDir(null), "harmonic-move-report.txt").appendText("$text\n\n")
                    buttons.forEach { it.isEnabled = true }
                }
            }
        }.also { buttons += it }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "HarmonicData"
    }
}
