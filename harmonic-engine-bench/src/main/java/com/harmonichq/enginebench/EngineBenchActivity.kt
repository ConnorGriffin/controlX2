package com.harmonichq.enginebench

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.util.Log
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.chaquo.python.Python
import java.io.File
import kotlin.concurrent.thread

/**
 * Runs Harmonic's engine on the synthetic database and shows, for each piece the
 * tabs read, its time, its peak memory and whether its answer equals the
 * computer's (issue #10). Every run is also written to a JSON file under this
 * app's external files folder.
 *
 * Started from adb, `--ei runs N` runs it once on its own with N timing passes, and
 * `--ei copies C` makes the history C times the synthetic file's 42 days.
 */
class EngineBenchActivity : Activity() {
    private lateinit var output: TextView
    private val buttons = mutableListOf<Button>()

    /** Receives each step from the Python side. */
    inner class Progress {
        fun line(text: String) {
            Log.i(TAG, text)
            runOnUiThread { output.append(text + "\n") }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        output = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 11f
            setPadding(24, 24, 24, 24)
        }
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        // History length in copies of the synthetic file's 42 days, and passes.
        for ((copies, runs) in listOf(1 to 5, 3 to 3, 9 to 3)) {
            val button = Button(this).apply {
                text = "${42 * copies} days of history, $runs timing passes"
                setOnClickListener { start(runs, copies) }
            }
            buttons += button
            column.addView(button)
        }
        column.addView(output)
        setContentView(ScrollView(this).apply { addView(column) })

        if (savedInstanceState == null) startFrom(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (buttons.all { it.isEnabled }) startFrom(intent)
    }

    private fun startFrom(intent: Intent) {
        val runs = intent.getIntExtra("runs", 0)
        if (runs > 0) start(runs, intent.getIntExtra("copies", 1))
    }

    private fun start(runs: Int, copies: Int) {
        buttons.forEach { it.isEnabled = false }
        output.text = ""
        thread(name = "harmonic-engine") {
            val text = try {
                val database = copyAsset("harmonic.sqlite")
                val reference = copyAsset("reference.json")
                val out = getExternalFilesDir(null) ?: filesDir
                Python.getInstance().getModule("harmonic_bench").callAttr(
                    "run_for_app", database.path, filesDir.path, out.path, runs,
                    reference.path, copies, Progress(),
                ).toString()
            } catch (error: Throwable) {
                Log.e(TAG, "engine run failed", error)
                "FAILED: $error"
            }
            text.lines().forEach { Log.i(TAG, it) }
            Log.i(TAG, "DONE")
            runOnUiThread {
                output.append("\n" + text + "\n")
                buttons.forEach { it.isEnabled = true }
            }
        }
    }

    /** The asset as a private file: the engine is never pointed at the APK's copy. */
    private fun copyAsset(name: String): File {
        val file = File(filesDir, "asset-$name")
        assets.open(name).use { input -> file.outputStream().use { input.copyTo(it) } }
        return file
    }

    companion object {
        const val TAG = "HarmonicBench"
    }
}
