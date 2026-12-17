package com.harmonichq.oref

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/** The JSON between Kotlin and oref0. */
internal object Json {
    private val gson = Gson()

    fun quote(text: String): String = gson.toJson(text)

    fun stringList(text: String): List<String> = JsonParser.parseString(text).asJsonArray.map { it.asString }

    fun parse(text: String): JsonObject = JsonParser.parseString(text).asJsonObject

    fun write(value: JsonElement): String = gson.toJson(value)

    fun JsonObject.double(name: String): Double? =
        get(name)?.takeUnless { it.isJsonNull }?.let { if (it.isJsonPrimitive && it.asJsonPrimitive.isNumber) it.asDouble else null }

    fun JsonObject.string(name: String): String? =
        get(name)?.takeUnless { it.isJsonNull }?.let { if (it.isJsonPrimitive) it.asString else it.toString() }

    fun JsonObject.obj(name: String): JsonObject? = get(name)?.takeIf { it.isJsonObject }?.asJsonObject

    fun JsonObject.doubles(name: String): List<Double>? =
        get(name)?.takeIf { it.isJsonArray }?.asJsonArray?.map { it.asDouble }

    fun array(items: Iterable<JsonElement>): JsonArray = JsonArray().also { a -> items.forEach(a::add) }
}
