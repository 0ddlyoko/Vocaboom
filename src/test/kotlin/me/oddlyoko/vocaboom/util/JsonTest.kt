package me.oddlyoko.vocaboom.util

import com.google.gson.JsonParser
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class JsonTest {
    @Test
    fun `stringOr falls back on missing, null and non-plain values`() {
        val json = JsonParser.parseString("""{"name": "fer", "none": null, "list": [1], "count": 3}""").asJsonObject
        assertEquals("fer", json.stringOr("name"))
        assertEquals("3", json.stringOr("count"))
        assertEquals("", json.stringOr("missing"))
        assertEquals("x", json.stringOr("none", "x"))
        assertEquals("x", json.stringOr("list", "x"))
    }
}
