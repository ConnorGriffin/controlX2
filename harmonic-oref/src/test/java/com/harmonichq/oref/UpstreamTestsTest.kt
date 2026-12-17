package com.harmonichq.oref

import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * oref0's own tests of the pieces the advisor runs (determine-basal, IOB, temp basals,
 * meal history, basal lookup), run unmodified in the app's QuickJS runtime. Every test
 * oref0 v0.7.1 passes under Node must pass here, and no other.
 *
 * `upstream-passing.txt` lists what passes under Node 26 with mocha 5.2.0 at v0.7.1;
 * docs/oref0.md says how to make it again.
 */
class UpstreamTestsTest {
    private val files = listOf(
        "determine-basal.test.js", "iob.test.js", "set-temp-basal.test.js", "cobhistory.test.js", "basal.test.js",
    )

    @Test
    fun everyUpstreamTestPassesInTheAppsRuntime() = runBlocking {
        val expected = resource("harmonic-oref-test/upstream-passing.txt").lines().filter(String::isNotBlank)
        Oref0Runtime.start(Oref0Runtime.MODULES, "oref0/test-modules.txt").use { runtime ->
            runtime.eval(resource("harmonic-oref-test/mocha.js"))
            var results = "[]"
            for (file in files) results = runtime.eval("__runTestFile(${Json.quote(file)})")
            val all = JsonParser.parseString(results).asJsonArray.map { it.asJsonObject }
            val failed = all.filter { it["state"].asString != "passed" }
                .map { "${it["title"].asString}: ${it["error"]?.asString}" }
            assertEquals("Tests that did not pass in QuickJS", emptyList<String>(), failed)
            assertEquals(expected, all.map { it["title"].asString })
        }
    }

    private fun resource(path: String): String =
        javaClass.getResourceAsStream("/$path")!!.use { it.readBytes().toString(Charsets.UTF_8) }
}
