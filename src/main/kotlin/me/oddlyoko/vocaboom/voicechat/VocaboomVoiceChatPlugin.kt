package me.oddlyoko.vocaboom.voicechat

import de.maxhenkel.voicechat.api.Group
import de.maxhenkel.voicechat.api.VoicechatApi
import de.maxhenkel.voicechat.api.VoicechatClientApi
import de.maxhenkel.voicechat.api.VoicechatConnection
import de.maxhenkel.voicechat.api.VoicechatPlugin
import de.maxhenkel.voicechat.api.VoicechatServerApi
import de.maxhenkel.voicechat.api.events.ClientSoundEvent
import de.maxhenkel.voicechat.api.events.ClientVoicechatConnectionEvent
import de.maxhenkel.voicechat.api.events.EventRegistration
import de.maxhenkel.voicechat.api.events.PlayerConnectedEvent
import de.maxhenkel.voicechat.api.events.VoicechatServerStartedEvent
import de.maxhenkel.voicechat.api.events.VoicechatServerStoppedEvent
import me.oddlyoko.vocaboom.Vocaboom
import me.oddlyoko.vocaboom.team.base.TeamClaimManager
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.function.Consumer

object VocaboomVoiceChatPlugin : VoicechatPlugin {
    @Volatile
    private var serverApi: VoicechatServerApi? = null

    @Volatile
    private var clientApi: VoicechatClientApi? = null

    @Volatile
    private var clientAvailable = false

    @Volatile
    private var clientAudioSink: Consumer<ShortArray>? = null
    private val MANAGED_GROUPS = HashSet<UUID>()

    override fun getPluginId(): String = Vocaboom.MOD_ID

    override fun initialize(api: VoicechatApi) {
        if (api is VoicechatClientApi) {
            clientApi = api
            clientAvailable = true
        }
    }

    override fun registerEvents(registration: EventRegistration) {
        registration.registerEvent(ClientVoicechatConnectionEvent::class.java, ::onClientConnection)
        registration.registerEvent(ClientSoundEvent::class.java, ::onClientSound, -100)
        registration.registerEvent(VoicechatServerStartedEvent::class.java, ::onServerStarted)
        registration.registerEvent(VoicechatServerStoppedEvent::class.java) { serverApi = null }
        registration.registerEvent(PlayerConnectedEvent::class.java, ::onPlayerConnected)
    }

    private fun onClientConnection(event: ClientVoicechatConnectionEvent) {
        clientApi = event.voicechat
        clientAvailable = true
    }

    private fun onClientSound(event: ClientSoundEvent) {
        clientApi = event.voicechat
        clientAvailable = true
        val sink = clientAudioSink
        val audio: ShortArray? = event.rawAudio
        if (sink != null && audio != null && audio.isNotEmpty()) {
            sink.accept(audio.clone())
        }
    }

    private fun onServerStarted(event: VoicechatServerStartedEvent) {
        serverApi = event.voicechat
    }

    private fun onPlayerConnected(event: PlayerConnectedEvent) {
        val player = event.connection.player.player
        if (player is ServerPlayer) {
            player.level().server.execute { syncPlayer(player) }
        }
    }

    fun isClientAvailable(): Boolean = clientAvailable

    fun isClientMutedOrDisabled(): Boolean {
        val api = clientApi ?: return false
        return try {
            api.isMuted || api.isDisabled
        } catch (ignored: Exception) {
            false
        }
    }

    fun clientAudioDevice(key: String): String {
        val api = clientApi
        if (api == null || (key != "microphone" && key != "speaker")) {
            return ""
        }
        return try {
            api.clientConfig.getString(key, "")
        } catch (ignored: Exception) {
            ""
        }
    }

    fun clientMicrophoneDevices(): List<String> =
        reflectedDeviceList("de.maxhenkel.voicechat.voice.client.microphone.MicrophoneManager", "deviceNames")

    fun clientSpeakerDevices(): List<String> =
        reflectedDeviceList("de.maxhenkel.voicechat.voice.client.SoundManager", "getAllSpeakers")

    fun setClientAudioDevice(key: String, value: String?): Boolean {
        if (key != "microphone" && key != "speaker") {
            return false
        }
        return try {
            val voicechatClient = Class.forName("de.maxhenkel.voicechat.VoicechatClient")
            val config = voicechatClient.getField("CLIENT_CONFIG").get(null)
            val entry = config.javaClass.getField(key).get(config)
            val entryType = Class.forName("de.maxhenkel.voicechat.configbuilder.entry.ConfigEntry")
            val updated = entryType.getMethod("set", Any::class.java).invoke(entry, value ?: "")
            entryType.getMethod("save").invoke(updated)
            val manager = Class.forName("de.maxhenkel.voicechat.voice.client.ClientManager")
            val activeClient = manager.getMethod("getClient").invoke(null)
            if (activeClient != null) {
                activeClient.javaClass.getMethod("reloadAudio").invoke(activeClient)
            }
            true
        } catch (ignored: Exception) {
            false
        }
    }

    private fun reflectedDeviceList(className: String, method: String): List<String> {
        return try {
            val value = Class.forName(className).getMethod(method).invoke(null)
            if (value is Iterable<*>) {
                val result = ArrayList<String>()
                for (element in value) {
                    if (element is String && !element.isBlank() && element !in result) {
                        result.add(element)
                    }
                }
                result.toList()
            } else {
                emptyList()
            }
        } catch (ignored: Exception) {
            emptyList()
        }
    }

    fun setClientAudioSink(sink: Consumer<ShortArray>) {
        clientAudioSink = sink
    }

    fun clearClientAudioSink(sink: Consumer<ShortArray>) {
        if (clientAudioSink === sink) {
            clientAudioSink = null
        }
    }

    fun syncTeams(server: MinecraftServer) {
        val api = serverApi ?: return
        for (team in server.scoreboard.playerTeams) {
            val id = groupId(team.name)
            MANAGED_GROUPS.add(id)
            val mode = TeamClaimManager.voiceMode(team.name)
            val existing = api.getGroup(id)
            if (mode == TeamClaimManager.VOICE_PROXIMITY) {
                if (existing != null) {
                    api.removeGroup(id)
                }
            } else {
                val desired = groupType(mode)
                if (existing != null && existing.type !== desired) {
                    api.removeGroup(id)
                }
                if (api.getGroup(id) == null) {
                    buildGroup(api, team.name, id, desired)
                }
            }
        }
        for (player in server.playerList.players) {
            syncPlayer(player)
        }
    }

    private fun syncPlayer(player: ServerPlayer) {
        val api = serverApi ?: return
        val connection = api.getConnectionOf(player.uuid)
        if (connection == null || !connection.isInstalled) {
            return
        }
        val team = player.team
        if (team == null) {
            clearManagedGroup(connection)
            return
        }
        val mode = TeamClaimManager.voiceMode(team.name)
        if (mode == TeamClaimManager.VOICE_PROXIMITY) {
            clearManagedGroup(connection)
            return
        }
        val id = groupId(team.name)
        MANAGED_GROUPS.add(id)
        val group = api.getGroup(id) ?: buildGroup(api, team.name, id, groupType(mode))
        val current = connection.group
        if (current == null || current.id != group.id) {
            connection.group = group
        }
    }

    private fun clearManagedGroup(connection: VoicechatConnection) {
        val current = connection.group
        if (current != null && current.id in MANAGED_GROUPS) {
            connection.group = null
        }
    }

    private fun buildGroup(api: VoicechatServerApi, teamName: String, id: UUID, type: Group.Type): Group =
        api.groupBuilder().setId(id).setName("Équipe $teamName").setPersistent(true).setHidden(true).setType(type).build()

    fun removeTeamGroup(teamName: String?) {
        val api = serverApi
        if (api == null || teamName.isNullOrBlank()) {
            return
        }
        val id = groupId(teamName)
        if (api.getGroup(id) != null) {
            api.removeGroup(id)
        }
    }

    private fun groupId(teamName: String): UUID =
        UUID.nameUUIDFromBytes("vocaboom:team:$teamName".toByteArray(StandardCharsets.UTF_8))

    private fun groupType(mode: String): Group.Type =
        if (mode == TeamClaimManager.VOICE_ISOLATED) Group.Type.ISOLATED else Group.Type.OPEN
}
