package me.oddlyoko.vocaboom.client

import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import me.oddlyoko.vocaboom.Vocaboom
import me.oddlyoko.vocaboom.client.audio.MicrophonePreferences
import me.oddlyoko.vocaboom.network.ManagerSettingsPayload
import net.minecraft.core.Registry
import net.minecraft.core.registries.BuiltInRegistries
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.max

internal object ManagerClientState {
    private const val MAX_HISTORY = 40
    private const val MAX_TEAM_MESSAGES = 100
    private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")
    private val HISTORY = ArrayDeque<HistoryEntry>()
    private val TEAM_MESSAGES = ArrayDeque<TeamMessageEntry>()
    private val PINGS = ArrayList<PingEntry>()
    private val GSON = GsonBuilder().disableHtmlEscaping().create()
    private var settings = ManagerSettingsPayload(32, 5, 2, ManagerSettingsPayload.DEFAULT_FLAGS)
    private var canManage = false
    private var dictionaryEntries: List<DictionaryEntry> = listOf()
    private var families: List<FamilyEntry> = listOf()
    private var teams: List<TeamEntry> = listOf()
    private var onlinePlayers: List<String> = listOf()
    private var viewerName = ""
    private var viewerTeam = ""
    private var viewerRole = "SANS_EQUIPE"
    private var invite: InviteEntry? = null

    fun settings(): ManagerSettingsPayload = settings

    fun updateSettings(value: ManagerSettingsPayload) {
        settings = value
        addHistory("Systeme", "Reglages serveur synchronises")
    }

    fun canManage(): Boolean = canManage

    fun updateAdmin(value: Boolean) {
        canManage = value
    }

    fun updateDictionary(json: String) {
        val parsed = ArrayList<DictionaryEntry>()
        try {
            for (element in JsonParser.parseString(json).asJsonArray) {
                val obj = element.asJsonObject
                parsed.add(
                    DictionaryEntry(
                        obj.get("alias").asString,
                        if (obj.has("language")) obj.get("language").asString else "all",
                        obj.get("type").asString,
                        obj.get("id").asString,
                    ),
                )
            }
        } catch (ignored: Exception) {
            parsed.clear()
        }
        dictionaryEntries = parsed.toList()
    }

    fun dictionaryEntries(): List<DictionaryEntry> = dictionaryEntries

    fun updateFamilies(json: String) {
        families = try {
            JsonParser.parseString(json).asJsonArray.map { element ->
                val obj = element.asJsonObject
                FamilyEntry(obj.get("name").asString, obj.getAsJsonArray("members").map { it.asString })
            }
        } catch (ignored: Exception) {
            listOf()
        }
    }

    /** Families edited in game on the server; one named like a built-in family replaces it, an empty one disables it. */
    fun serverFamilies(): List<FamilyEntry> = families

    /**
     * Families shipped in the mod as data tags (`data/vocaboom/tags`), as the server sent them: name -> members as written
     * in the mod's tag files (`#namespace:path` or ids), or the resolved ids when the file is not in the mod.
     */
    fun builtInFamilies(): Map<String, List<String>> {
        val result = sortedMapOf<String, List<String>>()
        collectFamilyTags(BuiltInRegistries.BLOCK, "block", result)
        collectFamilyTags(BuiltInRegistries.ITEM, "item", result)
        return result
    }

    private fun <T : Any> collectFamilyTags(registry: Registry<T>, kind: String, result: MutableMap<String, List<String>>) {
        registry.tags.forEach { pair ->
            val location = pair.first.location()
            if (location.namespace == Vocaboom.MOD_ID) {
                val members = rawTagValues(kind, location.path) ?: pair.second.map { registry.getKey(it.value()).toString() }
                result[location.path] = (result[location.path].orEmpty() + members).distinct()
            }
        }
    }

    private fun rawTagValues(kind: String, name: String): List<String>? =
        ManagerClientState::class.java.getResourceAsStream("/data/${Vocaboom.MOD_ID}/tags/$kind/$name.json")?.reader(Charsets.UTF_8)?.use { reader ->
            JsonParser.parseReader(reader).asJsonObject.getAsJsonArray("values").map {
                if (it.isJsonObject) it.asJsonObject.get("id").asString else it.asString
            }
        }

    /** Every family name a word can target: built-in ones plus those created on the server, sorted. */
    fun familyNames(): List<String> = (builtInFamilies().keys + families.map { it.name }).toSortedSet().toList()

    fun familiesJsonWithUpsert(originalName: String?, name: String, members: List<String>): String {
        val updated = families.filter { it.name != originalName && it.name != name } + FamilyEntry(name, members)
        return familiesJson(updated)
    }

    fun familiesJsonWithout(name: String): String = familiesJson(families.filter { it.name != name })

    private fun familiesJson(entries: List<FamilyEntry>): String {
        val array = JsonArray()
        for (entry in entries) {
            val obj = JsonObject()
            obj.addProperty("name", entry.name)
            obj.add("members", JsonArray().apply { entry.members.forEach { add(it) } })
            array.add(obj)
        }
        return GSON.toJson(array)
    }

    fun dictionaryJsonWithUpsert(originalAlias: String?, alias: String, type: String, id: String): String =
        dictionaryJsonWithUpsert(originalAlias, "all", alias, MicrophonePreferences.primaryLanguage(), type, id)

    fun dictionaryJsonWithUpsert(
        originalAlias: String?,
        originalLanguage: String,
        alias: String,
        language: String,
        type: String,
        id: String,
    ): String {
        val updated = ArrayList(dictionaryEntries)
        if (!originalAlias.isNullOrBlank()) {
            updated.removeIf { it.alias.equals(originalAlias, ignoreCase = true) && it.language.equals(originalLanguage, ignoreCase = true) }
        }
        updated.removeIf { it.alias.equals(alias, ignoreCase = true) && it.language.equals(language, ignoreCase = true) }
        updated.add(DictionaryEntry(alias, language, type, id))
        return dictionaryJson(updated)
    }

    fun dictionaryJsonWithout(alias: String, language: String = "all"): String {
        val updated = ArrayList(dictionaryEntries)
        updated.removeIf { it.alias.equals(alias, ignoreCase = true) && it.language.equals(language, ignoreCase = true) }
        return dictionaryJson(updated)
    }

    private fun dictionaryJson(entries: List<DictionaryEntry>): String {
        val array = JsonArray()
        for (entry in entries) {
            val obj = JsonObject()
            obj.addProperty("alias", entry.alias)
            obj.addProperty("language", entry.language)
            obj.addProperty("type", entry.type)
            obj.addProperty("id", entry.id)
            array.add(obj)
        }
        return GSON.toJson(array)
    }

    fun updateTeams(json: String) {
        val parsed = ArrayList<TeamEntry>()
        val online = ArrayList<String>()
        var parsedViewer = ""
        var parsedTeam = ""
        var parsedRole = "SANS_EQUIPE"
        var parsedInvite: InviteEntry? = null
        try {
            val root = JsonParser.parseString(json)
            val teamArray = if (root.isJsonObject) {
                val rootObject = root.asJsonObject
                val teamsArray = rootObject.getAsJsonArray("teams")
                if (rootObject.has("online_players")) {
                    rootObject.getAsJsonArray("online_players").forEach { online.add(it.asString) }
                }
                parsedViewer = string(rootObject, "viewer_name")
                parsedTeam = string(rootObject, "viewer_team")
                parsedRole = string(rootObject, "viewer_role")
                if (rootObject.has("invite") && rootObject.get("invite").isJsonObject) {
                    val value = rootObject.getAsJsonObject("invite")
                    parsedInvite = InviteEntry(string(value, "team"), string(value, "from"))
                }
                teamsArray
            } else {
                root.asJsonArray
            }
            for (element in teamArray) {
                val obj = element.asJsonObject
                val members = strings(obj, "members")
                val officers = strings(obj, "officers")
                val onlineMembers = ArrayList<OnlineMember>()
                if (obj.has("online_members")) {
                    for (onlineElement in obj.getAsJsonArray("online_members")) {
                        val member = onlineElement.asJsonObject
                        onlineMembers.add(
                            OnlineMember(
                                string(member, "name"),
                                string(member, "dimension"),
                                member.get("x").asDouble,
                                member.get("y").asDouble,
                                member.get("z").asDouble,
                                member.get("health").asFloat,
                            ),
                        )
                    }
                }
                val base = if (obj.has("base") && obj.get("base").isJsonObject) {
                    val value = obj.getAsJsonObject("base")
                    val radius = value.get("radius").asInt
                    BaseEntry(
                        string(value, "dimension"),
                        value.get("x").asInt,
                        value.get("y").asInt,
                        value.get("z").asInt,
                        radius,
                        if (value.has("chunks")) value.get("chunks").asInt else (radius * 2 + 1) * (radius * 2 + 1),
                    )
                } else {
                    null
                }
                parsed.add(
                    TeamEntry(
                        string(obj, "name"),
                        members,
                        string(obj, "leader"),
                        officers,
                        if (obj.has("voice_mode")) string(obj, "voice_mode") else "OPEN",
                        onlineMembers.toList(),
                        base,
                    ),
                )
            }
        } catch (ignored: Exception) {
            parsed.clear()
            online.clear()
        }
        teams = parsed.toList()
        onlinePlayers = online.toList()
        viewerName = parsedViewer
        viewerTeam = parsedTeam
        viewerRole = if (parsedRole.isBlank()) "SANS_EQUIPE" else parsedRole
        invite = parsedInvite
    }

    private fun string(obj: JsonObject, key: String): String =
        if (obj.has(key) && !obj.get(key).isJsonNull) obj.get(key).asString else ""

    private fun strings(obj: JsonObject, key: String): List<String> =
        if (obj.has(key) && obj.get(key).isJsonArray) obj.getAsJsonArray(key).map { it.asString } else listOf()

    fun teams(): List<TeamEntry> = teams

    fun onlinePlayers(): List<String> = onlinePlayers

    fun viewerName(): String = viewerName

    fun viewerTeam(): String = viewerTeam

    fun viewerRole(): String = viewerRole

    fun invite(): InviteEntry? = invite

    fun teamForPlayer(playerName: String?): TeamEntry? {
        if (playerName == null) return null
        return teams.firstOrNull { team -> team.members.any { it.equals(playerName, ignoreCase = true) } }
    }

    fun addTeamMessage(sender: String, message: String) {
        TEAM_MESSAGES.addLast(TeamMessageEntry(LocalTime.now().format(TIME), sender, message))
        while (TEAM_MESSAGES.size > MAX_TEAM_MESSAGES) {
            TEAM_MESSAGES.removeFirst()
        }
    }

    fun teamMessages(): List<TeamMessageEntry> = TEAM_MESSAGES.toList()

    fun addPing(json: String) {
        try {
            val obj = JsonParser.parseString(json).asJsonObject
            if (obj.has("clearRally") && obj.get("clearRally").asBoolean) {
                PINGS.removeIf { it.persistent }
                return
            }
            val persistent = obj.has("persistent") && obj.get("persistent").asBoolean
            if (persistent) {
                PINGS.removeIf { it.persistent }
            }
            val duration = if (obj.has("duration")) obj.get("duration").asInt else 30
            val expiresAt = if (persistent) Long.MAX_VALUE else System.currentTimeMillis() + max(5, duration).toLong() * 1000L
            PINGS.add(
                PingEntry(
                    string(obj, "type"),
                    string(obj, "sender"),
                    string(obj, "dimension"),
                    obj.get("x").asInt,
                    obj.get("y").asInt,
                    obj.get("z").asInt,
                    expiresAt,
                    persistent,
                ),
            )
            if (PINGS.size > 12) {
                PINGS.removeFirst()
            }
        } catch (ignored: Exception) {
        }
    }

    fun activePings(): List<PingEntry> {
        val now = System.currentTimeMillis()
        PINGS.removeIf { it.expiresAt < now }
        return PINGS.toList()
    }

    fun clearPings() {
        PINGS.clear()
    }

    fun addHistory(heard: String, target: String) {
        HISTORY.addFirst(HistoryEntry(LocalTime.now().format(TIME), heard, target))
        while (HISTORY.size > MAX_HISTORY) {
            HISTORY.removeLast()
        }
    }

    fun history(): List<HistoryEntry> = HISTORY.toList()

    data class HistoryEntry(val time: String, val heard: String, val target: String)

    data class DictionaryEntry(val alias: String, val language: String, val type: String, val id: String)

    data class FamilyEntry(val name: String, val members: List<String>)

    data class TeamMessageEntry(val time: String, val sender: String, val message: String)

    data class InviteEntry(val team: String, val from: String)

    data class TeamEntry(
        val name: String,
        val members: List<String>,
        val leader: String,
        val officers: List<String>,
        val voiceMode: String,
        val onlineMembers: List<OnlineMember>,
        val base: BaseEntry?,
    )

    data class OnlineMember(val name: String, val dimension: String, val x: Double, val y: Double, val z: Double, val health: Float)

    data class BaseEntry(val dimension: String, val x: Int, val y: Int, val z: Int, val radius: Int, val chunks: Int)

    data class PingEntry(
        val type: String,
        val sender: String,
        val dimension: String,
        val x: Int,
        val y: Int,
        val z: Int,
        val expiresAt: Long,
        val persistent: Boolean,
    )
}
