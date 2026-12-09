package me.oddlyoko.vocaboom.client.language

import java.lang.Character.UnicodeScript
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.text.Normalizer

internal object RecognitionText {
    private val DIACRITICS = Regex("\\p{M}+")
    private val NON_ALPHANUMERIC = Regex("[^\\p{L}\\p{N}]+")
    private val WHITESPACE = Regex("\\s+")

    fun decodeNativeUtf8(value: String?, nativeEncoding: String?): String {
        if (value.isNullOrEmpty()) {
            return value ?: ""
        }
        return try {
            val nativeUtf8 = nativeEncoding == null || nativeEncoding.equals(StandardCharsets.UTF_8.name(), ignoreCase = true)
            if (nativeUtf8 && !looksLikeUtf8Mojibake(value)) {
                value
            } else {
                val source = if (nativeUtf8) Charset.forName("windows-1252") else Charset.forName(nativeEncoding)
                val decoded = String(value.toByteArray(source), StandardCharsets.UTF_8)
                if ('\uFFFD' in decoded) value else decoded
            }
        } catch (ignored: Exception) {
            value
        }
    }

    fun normalize(value: String?): String {
        if (value.isNullOrBlank()) return ""
        val decomposed = Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
        val lettersAndNumbers = NON_ALPHANUMERIC.replace(DIACRITICS.replace(decomposed, ""), " ")
        return WHITESPACE.replace(lettersAndNumbers, " ").trim()
    }

    fun containsAlias(normalizedText: String, normalizedAlias: String): Boolean = countAlias(normalizedText, normalizedAlias) > 0

    /** How many times [normalizedAlias] is spoken in [normalizedText], as whole words. */
    fun countAlias(normalizedText: String, normalizedAlias: String): Int {
        if (normalizedText.isEmpty() || normalizedAlias.isEmpty()) return 0
        val (text, alias) = if (containsCjk(normalizedAlias)) {
            removeSpaces(normalizedText) to removeSpaces(normalizedAlias)
        } else {
            " $normalizedText " to " $normalizedAlias "
        }
        var count = 0
        var from = text.indexOf(alias)
        while (from >= 0) {
            count++
            // Step past the alias but not its trailing space, so "terre terre" counts twice.
            from = text.indexOf(alias, from + maxOf(1, alias.trimEnd().length))
        }
        return count
    }

    /** Every alias spoken in [normalizedText], longest first: "pomme de terre" also says "pomme" and "terre". */
    fun aliasesIn(normalizedText: String, aliases: Collection<String>): List<String> =
        aliases.filter { containsAlias(normalizedText, it) }.sortedByDescending { it.length }

    fun isUsableAlias(normalizedAlias: String): Boolean {
        if (normalizedAlias.isBlank()) return false
        val codePoints = normalizedAlias.codePointCount(0, normalizedAlias.length)
        return if (containsCjk(normalizedAlias)) codePoints >= 1 else codePoints >= 2
    }

    private fun containsCjk(value: String): Boolean {
        var offset = 0
        while (offset < value.length) {
            val codePoint = value.codePointAt(offset)
            val script = UnicodeScript.of(codePoint)
            if (script == UnicodeScript.HAN || script == UnicodeScript.HIRAGANA || script == UnicodeScript.KATAKANA || script == UnicodeScript.HANGUL) {
                return true
            }
            offset += Character.charCount(codePoint)
        }
        return false
    }

    private fun removeSpaces(value: String): String = value.replace(" ", "")

    private fun looksLikeUtf8Mojibake(value: String): Boolean =
        '\u00C3' in value || '\u00C2' in value || '\u00E2' in value || '\u00E6' in value || '\u00E5' in value
}
