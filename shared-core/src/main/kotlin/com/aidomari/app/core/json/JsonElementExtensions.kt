package com.aidomari.app.core.json

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Returns this element as a [JsonPrimitive] unless it is [JsonNull] or a non-primitive element.
 */
fun JsonElement?.asNonNullPrimitive(): JsonPrimitive? =
    (this as? JsonPrimitive)?.takeUnless { it is JsonNull }

/**
 * Extracts a string from a JSON primitive, returning `null` for [JsonNull] or composite types
 * so explicit JSON `null` is never stringified into `"null"`.
 */
fun JsonElement?.asNonNullString(): String? =
    asNonNullPrimitive()?.contentOrNull

fun JsonObject?.optStringOrNull(key: String): String? =
    this?.get(key).asNonNullString()

fun JsonObject?.optNonBlankString(key: String): String? =
    optStringOrNull(key)?.takeIf { it.isNotBlank() }

fun JsonObject?.optIntOrNull(key: String): Int? =
    this?.get(key).asNonNullPrimitive()?.intOrNull

fun JsonObject?.optLongOrNull(key: String): Long? =
    this?.get(key).asNonNullPrimitive()?.longOrNull

fun JsonObject?.optFloatOrNull(key: String): Float? =
    this?.get(key).asNonNullPrimitive()?.floatOrNull

fun JsonObject?.optBooleanOrNull(key: String): Boolean? =
    this?.get(key).asNonNullPrimitive()?.booleanOrNull

fun JsonObject?.optArrayOrNull(key: String): JsonArray? =
    this?.get(key) as? JsonArray

fun JsonObject?.optObjectOrNull(key: String): JsonObject? =
    this?.get(key) as? JsonObject
