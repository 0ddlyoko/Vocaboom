package me.oddlyoko.vocaboom.util

import com.google.gson.JsonObject

/** The string at [key], or [fallback] when it is missing, null or not a plain value. */
fun JsonObject.stringOr(key: String, fallback: String = ""): String {
    val value = get(key)
    return if (value != null && value.isJsonPrimitive) value.asString else fallback
}
