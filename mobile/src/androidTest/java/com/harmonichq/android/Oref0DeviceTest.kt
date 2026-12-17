package com.harmonichq.android

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.harmonichq.oref.BasalDelivery
import com.harmonichq.oref.Bolus
import com.harmonichq.oref.Carbs
import com.harmonichq.oref.Glucose
import com.harmonichq.oref.Oref0
import com.harmonichq.oref.Oref0Inputs
import com.harmonichq.oref.Oref0Settings
import com.harmonichq.oref.ProfileSegment
import com.harmonichq.oref.PumpProfile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant

/**
 * oref0 runs inside the app, in the app's own QuickJS for Android, and gives the answers
 * Node gives for harmonic-oref's made-up scenarios (`node-answers.json`). The scenarios
 * hold one profile segment, so the answers do not depend on the device's time zone.
 *
 * Run it with the smoke test's headless emulator (docs/smoke-test.md), naming this class.
 */
@RunWith(AndroidJUnit4::class)
class Oref0DeviceTest {
    @Test
    fun oref0GivesNodesAnswersInTheApp() = runBlocking {
        val scenarios = JsonParser.parseString(resource("scenarios.json")).asJsonArray.map { it.asJsonObject }
        val answers = JsonParser.parseString(resource("node-answers.json")).asJsonArray.map { it.asJsonObject }
        Oref0.start().use { oref0 ->
            scenarios.zip(answers).forEach { (scenario, expected) ->
                val name = expected["name"].asString
                val node = expected["answer"].asJsonObject["suggestion"].asJsonObject
                val s = oref0.suggest(inputs(scenario))
                assertEquals(name, node["units"]?.asDouble ?: 0.0, s.smbUnits, 0.0)
                assertEquals(name, node["reason"].asString, s.reason)
                assertEquals(name, node["eventualBG"].asDouble, s.eventualBg!!, 0.0)
                assertEquals(name, node["predBGs"].asJsonObject["IOB"].asJsonArray.map { it.asDouble }, s.predictions.iob)
            }
        }
    }

    private fun inputs(s: JsonObject): Oref0Inputs {
        fun time(o: JsonObject) = Instant.ofEpochMilli(o["t"].asLong)
        fun list(name: String) = s[name].asJsonArray.map { it.asJsonObject }
        val prefs = s["preferences"].asJsonObject
        val profile = s["profile"].asJsonObject
        return Oref0Inputs(
            now = Instant.ofEpochMilli(s["now"].asLong),
            glucose = list("glucose").map { Glucose(time(it), it["mgdl"].asDouble) },
            boluses = list("boluses").map { Bolus(time(it), it["units"].asDouble) },
            basal = list("basal").map { BasalDelivery(time(it), it["minutes"].asDouble, it["rate"].asDouble) },
            carbs = list("carbs").map { Carbs(time(it), it["grams"].asDouble) },
            profile = PumpProfile(
                profile["segments"].asJsonArray.map { it.asJsonObject }.map {
                    ProfileSegment(it["startMinute"].asInt, it["basalRate"].asDouble, it["isf"].asDouble, it["carbRatio"].asDouble, it["targetBg"].asDouble)
                },
                profile["diaHours"].asDouble,
            ),
            settings = Oref0Settings(
                maxIob = prefs["max_iob"].asDouble,
                maxBasal = s["maxBasal"].asDouble,
                preferences = prefs.entrySet().filter { it.key != "max_iob" }.associate { (k, v) ->
                    val p = v.asJsonPrimitive
                    k to (if (p.isBoolean) p.asBoolean else if (p.isNumber) p.asDouble else p.asString)
                },
            ),
        )
    }

    private fun resource(name: String): String =
        javaClass.getResourceAsStream("/harmonic-oref-test/$name")!!.use { it.readBytes().toString(Charsets.UTF_8) }
}
