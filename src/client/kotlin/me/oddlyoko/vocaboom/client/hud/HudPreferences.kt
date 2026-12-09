package me.oddlyoko.vocaboom.client.hud

import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import me.oddlyoko.vocaboom.Vocaboom
import me.oddlyoko.vocaboom.util.writeStringAtomically
import net.fabricmc.loader.api.FabricLoader
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.EnumMap
import java.util.Locale

internal object HudPreferences {
    const val MIN_SCALE = 0.5f
    const val MAX_SCALE = 2.5f
    private val SETTINGS = EnumMap<Element, Setting>(Element::class.java)
    private val GSON = GsonBuilder().setPrettyPrinting().create()
    private var file: Path? = null

    fun load() {
        val file = FabricLoader.getInstance().configDir.resolve(Vocaboom.MOD_ID).resolve("client-hud.json")
        this.file = file
        resetDefaults()
        try {
            if (!Files.isRegularFile(file)) {
                save()
                return
            }
            val root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).asJsonObject
            for (element in Element.entries) {
                val value = root.get(element.id)
                if (value != null && value.isJsonObject) {
                    val entry = value.asJsonObject
                    val fallback = SETTINGS.getValue(element)
                    val x = number(entry, "x", fallback.x)
                    val y = number(entry, "y", fallback.y)
                    val scale = number(entry, "scale", fallback.scale)
                    val visible = !entry.has("visible") || entry.get("visible").asBoolean
                    SETTINGS[element] = sanitize(x, y, scale, visible)
                }
            }
        } catch (ignored: Exception) {
            resetDefaults()
        }
    }

    fun get(element: Element): Setting = SETTINGS[element] ?: defaults(element)

    fun setPosition(element: Element, x: Float, y: Float) {
        val current = get(element)
        SETTINGS[element] = sanitize(x, y, current.scale, current.visible)
    }

    fun setScale(element: Element, scale: Float) {
        val current = get(element)
        SETTINGS[element] = sanitize(current.x, current.y, snapScale(scale), current.visible)
        save()
    }

    fun setVisible(element: Element, visible: Boolean) {
        val current = get(element)
        SETTINGS[element] = Setting(current.x, current.y, current.scale, visible)
        save()
    }

    fun reset(element: Element) {
        SETTINGS[element] = defaults(element)
        save()
    }

    fun resetAll() {
        resetDefaults()
        save()
    }

    fun save() {
        val file = file ?: return
        try {
            Files.createDirectories(file.parent)
            val root = JsonObject()
            for (element in Element.entries) {
                val setting = get(element)
                val entry = JsonObject()
                entry.addProperty("x", round(setting.x))
                entry.addProperty("y", round(setting.y))
                entry.addProperty("scale", round(setting.scale))
                entry.addProperty("visible", setting.visible)
                root.add(element.id, entry)
            }
            file.writeStringAtomically("${GSON.toJson(root)}\n")
        } catch (exception: Exception) {
            Vocaboom.LOGGER.warn("Impossible d'enregistrer {}", file, exception)
        }
    }

    private fun resetDefaults() {
        SETTINGS.clear()
        for (element in Element.entries) {
            SETTINGS[element] = defaults(element)
        }
    }

    private fun defaults(element: Element): Setting = Setting(element.defaultX, element.defaultY, element.defaultScale, true)

    private fun sanitize(x: Float, y: Float, scale: Float, visible: Boolean): Setting =
        Setting(clamp(x, 0.02f, 0.98f), clamp(y, 0.05f, 0.95f), clamp(scale, MIN_SCALE, MAX_SCALE), visible)

    private fun snapScale(value: Float): Float = Math.round(value * 20.0f).toFloat() / 20.0f

    private fun number(obj: JsonObject, key: String, fallback: Float): Float = try {
        if (obj.has(key)) obj.get(key).asFloat else fallback
    } catch (ignored: Exception) {
        fallback
    }

    private fun clamp(value: Float, min: Float, max: Float): Float = Math.max(min, Math.min(max, value))

    private fun round(value: Float): Float = String.format(Locale.ROOT, "%.3f", value).toFloat()

    enum class Element(
        val id: String,
        val label: String,
        val defaultX: Float,
        val defaultY: Float,
        val defaultScale: Float,
        val color: Int,
    ) {
        RALLY("rally", "Ralliement", 0.5f, 0.82f, 1.0f, -49290),
        BASE("base", "Base", 0.36f, 0.76f, 1.0f, -12394797),
        PING("ping", "Ping tactique", 0.64f, 0.76f, 1.0f, -11149174),
        TEAMMATE("teammate", "Coéquipier", 0.5f, 0.7f, 0.9f, -10311425),
    }

    data class Setting(val x: Float, val y: Float, val scale: Float, val visible: Boolean)
}
