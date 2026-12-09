package me.oddlyoko.vocaboom.config

import com.google.gson.JsonParser
import me.oddlyoko.vocaboom.Vocaboom
import me.oddlyoko.vocaboom.network.ManagerSettingsPayload
import me.oddlyoko.vocaboom.util.writeStringAtomically
import net.fabricmc.loader.api.FabricLoader
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

internal object VocaboomConfig {
    private const val DEFAULT_ENTITY_RADIUS = 32
    private const val DEFAULT_CHUNK_RADIUS = 2
    private var entityRadius = DEFAULT_ENTITY_RADIUS
    private var hostileSpawnCount = 5
    private var chunkRadius = DEFAULT_CHUNK_RADIUS
    private var flags = ManagerSettingsPayload.DEFAULT_FLAGS
    private var configFile: Path? = null

    fun load() {
        val file = FabricLoader.getInstance().configDir.resolve(Vocaboom.MOD_ID).resolve("settings.json")
        configFile = file
        try {
            Files.createDirectories(file.parent)
            if (!Files.isRegularFile(file)) {
                save()
                return
            }
            val root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).asJsonObject
            if (root.has("entity_radius")) {
                entityRadius = root.get("entity_radius").asInt.coerceIn(4, 128)
            }
            if (root.has("hostile_spawn_count")) {
                hostileSpawnCount = root.get("hostile_spawn_count").asInt.coerceIn(1, 20)
            }
            if (root.has("chunk_radius")) {
                chunkRadius = root.get("chunk_radius").asInt.coerceIn(0, 6)
            }
            if (root.has("flags")) {
                flags = root.get("flags").asInt and ManagerSettingsPayload.ALL_FLAGS
            }
        } catch (exception: Exception) {
            Vocaboom.LOGGER.warn("Impossible de lire {}, réglages par défaut utilisés", file, exception)
        }
    }

    fun entityRadius(): Int = entityRadius

    fun hostileSpawnCount(): Int = hostileSpawnCount

    fun chunkRadius(): Int = chunkRadius

    fun enabled(flag: Int): Boolean = (flags and flag) != 0

    fun payload(): ManagerSettingsPayload = ManagerSettingsPayload(entityRadius, hostileSpawnCount, chunkRadius, flags)

    fun apply(settings: ManagerSettingsPayload) {
        entityRadius = settings.entityRadius.coerceIn(4, 128)
        hostileSpawnCount = settings.hostileSpawnCount.coerceIn(1, 20)
        chunkRadius = settings.chunkRadius.coerceIn(0, 6)
        flags = settings.flags and ManagerSettingsPayload.ALL_FLAGS
        save()
    }

    private fun save() {
        val file = configFile ?: return
        try {
            Files.createDirectories(file.parent)
            file.writeStringAtomically(
                "{\n  \"schema_version\": 3,\n  \"entity_radius\": $entityRadius,\n  \"hostile_spawn_count\": $hostileSpawnCount,\n" +
                    "  \"chunk_radius\": $chunkRadius,\n  \"flags\": $flags\n}\n",
            )
        } catch (exception: Exception) {
            Vocaboom.LOGGER.error("Impossible d'enregistrer {}", file, exception)
        }
    }
}
