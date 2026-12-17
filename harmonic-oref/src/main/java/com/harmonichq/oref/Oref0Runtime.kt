package com.harmonichq.oref

import com.dokar.quickjs.QuickJs
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

/**
 * One QuickJS runtime holding oref0 as files by their paths, with the little of Node
 * oref0 needs (`require`, `console`, `process.stderr`). Every call runs on the
 * runtime's own thread, so a caller on any thread is safe.
 *
 * [Oref0] runs the app's advice through it; the tests run oref0's own tests through it.
 */
internal class Oref0Runtime private constructor(
    private val thread: ExecutorCoroutineDispatcher,
    private val js: QuickJs,
) : AutoCloseable {

    /** Evaluates [code] as a script and returns its value as text. */
    suspend fun eval(code: String): String = withContext(thread) { js.evaluate<String>(code) }

    /** The log oref0 wrote since the last call, and clears it. */
    suspend fun takeLog(): List<String> = withContext(thread) {
        val text = js.evaluate<String>("var __l = JSON.stringify(__log); __log = []; __l")
        Json.stringList(text)
    }

    override fun close() {
        runCatching { kotlinx.coroutines.runBlocking(thread) { js.close() } }
        thread.close()
    }

    companion object {
        /** The vendored oref0 and its libraries, as the build packs them (`oref0/modules.txt`). */
        const val MODULES = "oref0/modules.txt"

        /** Starts a runtime with Harmonic's loader, [manifests]' files and Harmonic's glue defined. */
        suspend fun start(vararg manifests: String = arrayOf(MODULES)): Oref0Runtime {
            val thread = Executors.newSingleThreadExecutor { r -> Thread(r, "oref0").apply { isDaemon = true } }
                .asCoroutineDispatcher()
            val js = withContext(thread) { QuickJs.create(thread) }
            val runtime = Oref0Runtime(thread, js)
            try {
                withContext(thread) {
                    js.evaluate<Any?>(resource("harmonic-oref/require.js"), "require.js")
                    val paths = manifests.flatMap { resource(it).lines().filter(String::isNotBlank) } +
                        "harmonic-oref/advise.js"
                    for (path in paths) {
                        js.evaluate<Any?>(define(path, resource(path)), path)
                    }
                }
            } catch (e: Throwable) {
                runtime.close()
                throw e
            }
            return runtime
        }

        private fun define(path: String, source: String): String =
            "__define(${Json.quote(path)}, function (exports, require, module, __filename) {\n$source\n});"

        private fun resource(path: String): String =
            (Oref0Runtime::class.java.getResourceAsStream("/$path")
                ?: error("Missing resource $path")).use { it.readBytes().toString(Charsets.UTF_8) }
    }
}
