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
    private var entityRadius = ManagerSettingsPayload.DEFAULTS.entityRadius
    private var hostileSpawnCount = ManagerSettingsPayload.DEFAULTS.hostileSpawnCount
    private var chunkRadius = ManagerSettingsPayload.DEFAULTS.chunkRadius
    private var flags = ManagerSettingsPayload.DEFAULTS.flags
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
                entityRadius = root.get("entity_radius").asInt.coerceIn(ManagerSettingsPayload.ENTITY_RADIUS_RANGE)
            }
            if (root.has("hostile_spawn_count")) {
                hostileSpawnCount = root.get("hostile_spawn_count").asInt.coerceIn(ManagerSettingsPayload.HOSTILE_SPAWN_RANGE)
            }
            if (root.has("chunk_radius")) {
                chunkRadius = root.get("chunk_radius").asInt.coerceIn(ManagerSettingsPayload.CHUNK_RADIUS_RANGE)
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
        entityRadius = settings.entityRadius.coerceIn(ManagerSettingsPayload.ENTITY_RADIUS_RANGE)
        hostileSpawnCount = settings.hostileSpawnCount.coerceIn(ManagerSettingsPayload.HOSTILE_SPAWN_RANGE)
        chunkRadius = settings.chunkRadius.coerceIn(ManagerSettingsPayload.CHUNK_RADIUS_RANGE)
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
