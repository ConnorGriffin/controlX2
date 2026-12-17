package com.harmonichq.oref

import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The advisor's whole answer (oref0's suggestion, IOB, COB, glucose status) is the same
 * in the app's QuickJS as under Node for made-up scenarios. `node-answers.json` comes from
 * `src/test/node/node-answers.js`, which runs the same files through the same loader.
 */
class NodeAnswersTest {
    @Test
    fun quickJsGivesNodesAnswers() = runBlocking {
        val scenarios = JsonParser.parseString(resource("harmonic-oref-test/scenarios.json")).asJsonArray
        val expected = JsonParser.parseString(resource("harmonic-oref-test/node-answers.json")).asJsonArray
        assertEquals(scenarios.size(), expected.size())
        Oref0Runtime.start().use { runtime ->
            scenarios.forEachIndexed { i, scenario ->
                val input = Json.quote(scenario.toString())
                val answer = JsonParser.parseString(runtime.eval("__require('harmonic-oref/main.js', './advise.js')($input)"))
                val node = expected[i].asJsonObject
                assertEquals(node["name"].asString, node["answer"], answer)
            }
        }
    }

    private fun resource(path: String): String =
        javaClass.getResourceAsStream("/$path")!!.use { it.readBytes().toString(Charsets.UTF_8) }
}
