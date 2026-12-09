package me.oddlyoko.vocaboom.client

import com.mojang.blaze3d.platform.InputConstants
import me.oddlyoko.vocaboom.Vocaboom
import me.oddlyoko.vocaboom.client.audio.AudioDeviceManager
import me.oddlyoko.vocaboom.client.audio.MicrophonePreferences
import me.oddlyoko.vocaboom.client.audio.ModelCache
import me.oddlyoko.vocaboom.client.audio.VoiceRecognitionService
import me.oddlyoko.vocaboom.client.hud.HudPreferences
import me.oddlyoko.vocaboom.client.hud.TeamBaseHud
import me.oddlyoko.vocaboom.client.language.LanguageItemMatcher
import me.oddlyoko.vocaboom.client.language.LanguagePackManager
import me.oddlyoko.vocaboom.client.screen.LanguageSetupScreen
import me.oddlyoko.vocaboom.client.screen.VoiceManagerScreen
import me.oddlyoko.vocaboom.network.AdminStatePayload
import me.oddlyoko.vocaboom.network.DictionarySyncPayload
import me.oddlyoko.vocaboom.network.FamiliesSyncPayload
import me.oddlyoko.vocaboom.network.ManagerSettingsPayload
import me.oddlyoko.vocaboom.network.MicrophoneStatusPayload
import me.oddlyoko.vocaboom.network.TeamChatPayload
import me.oddlyoko.vocaboom.network.TeamPingPayload
import me.oddlyoko.vocaboom.network.TeamStatePayload
import me.oddlyoko.vocaboom.voicechat.VocaboomVoiceChatPlugin
import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.fabricmc.fabric.api.client.screen.v1.Screens
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.PauseScreen
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier

object VocaboomClient : ClientModInitializer {
    init {
        System.setProperty("jna.encoding", "UTF-8")
    }

    private val MATCHER = LanguageItemMatcher()
    private var voice: VoiceRecognitionService? = null
    private var statusTicks = 0
    private var onboardingShown = false
    private var lastVoiceChatMuted = false
    private var lastSharedAudioAvailable = false
    private var toggleKey: KeyMapping? = null

    override fun onInitializeClient() {
        MicrophonePreferences.load()
        HudPreferences.load()
        AudioDeviceManager.preferNativeSimpleVoiceChatBackend()
        LanguagePackManager.initialize()
        val category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(Vocaboom.MOD_ID, "main"))
        val toggle = KeyMappingHelper.registerKeyMapping(
            KeyMapping("key.vocaboom.toggle", InputConstants.Type.KEYBOARD, InputConstants.KEY_F9, category),
        )
        toggleKey = toggle
        val manager = KeyMappingHelper.registerKeyMapping(
            KeyMapping("key.vocaboom.manager", InputConstants.Type.KEYBOARD, InputConstants.UNKNOWN.value, category),
        )
        ScreenEvents.AFTER_INIT.register { client, screen, scaledWidth, _ ->
            if (screen is PauseScreen) {
                val buttonWidth = 68
                Screens.getWidgets(screen).add(
                    Button.builder(Component.literal("VOCABOOM")) { client.gui.setScreen(VoiceManagerScreen()) }
                        .bounds(maxOf(4, scaledWidth - buttonWidth - 6), 6, buttonWidth, 20)
                        .build(),
                )
            }
        }
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(Vocaboom.MOD_ID, "team_base_hud")) { context, _ -> TeamBaseHud.render(context) }
        ClientPlayNetworking.registerGlobalReceiver(ManagerSettingsPayload.ID) { payload, context ->
            context.client().execute { ManagerClientState.updateSettings(payload) }
        }
        ClientPlayNetworking.registerGlobalReceiver(MicrophoneStatusPayload.ID) { _, context ->
            context.client().execute(::sendMicrophoneStatus)
        }
        ClientPlayNetworking.registerGlobalReceiver(AdminStatePayload.ID) { payload, context ->
            context.client().execute { ManagerClientState.updateAdmin(payload.canManage) }
        }
        ClientPlayNetworking.registerGlobalReceiver(FamiliesSyncPayload.ID) { payload, context ->
            context.client().execute { ManagerClientState.updateFamilies(payload.json) }
        }
        ClientPlayNetworking.registerGlobalReceiver(DictionarySyncPayload.ID) { payload, context ->
            context.client().execute {
                ManagerClientState.updateDictionary(payload.json)
                MATCHER.setCustomAliases(ManagerClientState.dictionaryEntries(), context.client())
            }
        }
        ClientPlayNetworking.registerGlobalReceiver(TeamStatePayload.ID) { payload, context ->
            context.client().execute { ManagerClientState.updateTeams(payload.json) }
        }
        ClientPlayNetworking.registerGlobalReceiver(TeamChatPayload.ID) { payload, context ->
            context.client().execute { ManagerClientState.addTeamMessage(payload.sender, payload.message) }
        }
        ClientPlayNetworking.registerGlobalReceiver(TeamPingPayload.ID) { payload, context ->
            context.client().execute { ManagerClientState.addPing(payload.json) }
        }
        ClientPlayConnectionEvents.JOIN.register { _, _, client ->
            reloadVoice(client, true)
            val modelReady = LanguagePackManager.activePacks().isNotEmpty()
            sendMicrophoneStatus()
            client.player?.sendSystemMessage(Component.literal(
                    when {
                        MicrophonePreferences.noMicrophone() ->
                            "§7[Vocaboom] Mode sans microphone actif. Modifiez-le dans Échap > VOCABOOM > Audio."
                        modelReady -> "§d[Vocaboom] §fSimple Voice Chat raccordé. Échap > VOCABOOM ouvre le manager."
                        else -> "§6[Vocaboom] Installez au moins une langue dans Échap > VOCABOOM > Audio > Langues."
                    },
                ))
        }
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ ->
            voice?.stop()
            statusTicks = 0
            ManagerClientState.updateAdmin(false)
            ManagerClientState.updateDictionary("[]")
            ManagerClientState.updateFamilies("[]")
            ManagerClientState.updateTeams("[]")
            ManagerClientState.clearPings()
        }
        ClientTickEvents.END_CLIENT_TICK.register { client ->
            val screen = client.gui.screen()
            if (!MicrophonePreferences.onboardingComplete() && !onboardingShown && screen != null && screen !is LanguageSetupScreen) {
                onboardingShown = true
                client.gui.setScreen(LanguageSetupScreen(screen, true))
            }

            if (!MicrophonePreferences.managerKeyMigrated()) {
                manager.setKey(InputConstants.UNKNOWN)
                KeyMapping.resetMapping()
                client.options.save()
                MicrophonePreferences.markManagerKeyMigrated()
            }

            while (toggle.consumeClick()) {
                toggleVoice(client, true)
            }

            while (manager.consumeClick()) {
                client.gui.setScreen(VoiceManagerScreen())
            }

            val voiceChatMuted = VocaboomVoiceChatPlugin.isClientMutedOrDisabled()
            if (voiceChatMuted != lastVoiceChatMuted) {
                lastVoiceChatMuted = voiceChatMuted
                sendMicrophoneStatus()
            }

            val sharedAudioAvailable = VocaboomVoiceChatPlugin.isClientAvailable()
            if (sharedAudioAvailable != lastSharedAudioAvailable) {
                lastSharedAudioAvailable = sharedAudioAvailable
                if (voice?.isRunning() == true) {
                    reloadVoice(client, true)
                }
            }

            if (++statusTicks >= 100) {
                statusTicks = 0
                sendMicrophoneStatus()
            }
        }
    }

    fun isVoiceRunning(): Boolean = voice?.isRunning() == true && !VocaboomVoiceChatPlugin.isClientMutedOrDisabled()

    fun isRecognitionRunning(): Boolean = voice?.isRunning() == true

    fun hasRecentMicrophoneAudio(): Boolean = voice?.hasRecentAudio() == true

    fun captureDescription(): String = voice?.captureDescription() ?: "En attente de connexion"

    fun inputLevel(): Float = voice?.inputLevel() ?: 0.0f

    fun levelHistory(): FloatArray = voice?.levelHistory() ?: FloatArray(64)

    fun lastTranscript(): String = voice?.lastTranscript() ?: "Aucune phrase reconnue"

    fun audioTestStatus(): String = voice?.audioTestStatus() ?: "Microphone indisponible"

    fun hasNoMicrophoneExemption(): Boolean = MicrophonePreferences.noMicrophone()

    fun inputGain(): Float = MicrophonePreferences.inputGain()

    fun adjustInputGain(difference: Float) {
        MicrophonePreferences.setInputGain(MicrophonePreferences.inputGain() + difference)
    }

    fun inputDevices(): List<String> = AudioDeviceManager.inputDevices()

    fun outputDevices(): List<String> = AudioDeviceManager.outputDevices()

    fun inputDevice(): String = MicrophonePreferences.inputDevice()

    fun outputDevice(): String = MicrophonePreferences.outputDevice()

    fun cycleInputDevice(direction: Int): String {
        val selected = cycle(AudioDeviceManager.inputDevices(), MicrophonePreferences.inputDevice(), direction)
        MicrophonePreferences.setInputDevice(selected)
        return selected
    }

    fun cycleOutputDevice(direction: Int): String {
        val selected = cycle(AudioDeviceManager.outputDevices(), MicrophonePreferences.outputDevice(), direction)
        MicrophonePreferences.setOutputDevice(selected)
        return selected
    }

    fun usesSimpleVoiceChat(): Boolean = VocaboomVoiceChatPlugin.isClientAvailable()

    private fun cycle(devices: List<String>, current: String, direction: Int): String {
        if (devices.isEmpty()) {
            return AudioDeviceManager.DEFAULT_DEVICE
        }
        val index = devices.indexOf(current).coerceAtLeast(0)
        return devices[Math.floorMod(index + direction, devices.size)]
    }

    fun setNoMicrophoneExemption(value: Boolean) {
        MicrophonePreferences.setNoMicrophone(value)
        voice?.let { if (value) it.stop() else it.start() }
        sendMicrophoneStatus()
    }

    fun playRecentAudio() {
        voice?.playRecentAudio()
    }

    fun playTestTone() {
        voice?.playTestTone()
    }

    /** The key currently bound to start or stop word analysis, as shown in the controls screen. */
    fun toggleKeyName(): String = toggleKey?.translatedKeyMessage?.string ?: "F9"

    fun toggleVoiceFromManager() {
        val client = Minecraft.getInstance()
        toggleVoice(client, false)
    }

    fun openLanguageSetup(parent: Screen) {
        Minecraft.getInstance().gui.setScreen(LanguageSetupScreen(parent, false))
    }

    /** Called after a language change or a pack (re)installation: cached models may be stale. */
    fun reloadLanguageConfiguration() {
        val client = Minecraft.getInstance()
        ModelCache.clear()
        reloadVoice(client, client.level != null && !MicrophonePreferences.noMicrophone())
    }

    fun primaryLanguage(): String = MicrophonePreferences.primaryLanguage()

    fun secondaryLanguage(): String = MicrophonePreferences.secondaryLanguage()

    fun setPrimaryLanguage(id: String) {
        if (!LanguagePackManager.isInstalled(id)) {
            return
        }
        val previousPrimary = MicrophonePreferences.primaryLanguage()
        val promotedSecondary = id == MicrophonePreferences.secondaryLanguage()
        MicrophonePreferences.setPrimaryLanguage(id)
        if (promotedSecondary && LanguagePackManager.isInstalled(previousPrimary)) {
            MicrophonePreferences.setSecondaryLanguage(previousPrimary)
        }
        reloadLanguageConfiguration()
    }

    fun setSecondaryLanguage(id: String?) {
        if (id.isNullOrBlank() || LanguagePackManager.isInstalled(id)) {
            MicrophonePreferences.setSecondaryLanguage(id ?: "")
            reloadLanguageConfiguration()
        }
    }

    private fun reloadVoice(client: Minecraft, start: Boolean) {
        voice?.stop()
        MATCHER.rebuild(client)
        val packs = LanguagePackManager.activePacks()
        voice = VoiceRecognitionService(client, MATCHER, packs)
        if (!MicrophonePreferences.noMicrophone()) {
            ModelCache.preload(packs.map { it.model })
            if (start) {
                voice?.start()
            }
        }
    }

    private fun toggleVoice(client: Minecraft, showChatMessage: Boolean) {
        val voice = voice ?: return
        if (voice.isRunning()) {
            voice.stop()
            if (showChatMessage) {
                client.player?.sendSystemMessage(Component.literal("§7[Vocaboom] Analyse des mots coupée."))
            }
        } else {
            MicrophonePreferences.setNoMicrophone(false)
            voice.start()
            if (showChatMessage) {
                client.player?.sendSystemMessage(Component.literal("§d[Vocaboom] Analyse des mots activée."))
            }
        }
        sendMicrophoneStatus()
    }

    private fun sendMicrophoneStatus() {
        if (ClientPlayNetworking.canSend(MicrophoneStatusPayload.ID)) {
            ClientPlayNetworking.send(MicrophoneStatusPayload(isVoiceRunning(), MicrophonePreferences.noMicrophone()))
        }
    }
}
