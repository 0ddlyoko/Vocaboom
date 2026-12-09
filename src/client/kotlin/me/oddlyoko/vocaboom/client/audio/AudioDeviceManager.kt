package me.oddlyoko.vocaboom.client.audio

import me.oddlyoko.vocaboom.Vocaboom
import me.oddlyoko.vocaboom.util.writeBytesAtomically
import me.oddlyoko.vocaboom.voicechat.VocaboomVoiceChatPlugin
import net.fabricmc.loader.api.FabricLoader
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.Properties
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.LineUnavailableException
import javax.sound.sampled.Mixer
import javax.sound.sampled.SourceDataLine
import javax.sound.sampled.TargetDataLine

internal object AudioDeviceManager {
    private const val JAVA_MICROPHONE_KEY = "java_microphone_implementation"
    const val DEFAULT_DEVICE = "Système par défaut"

    fun inputDevices(): List<String> = devices(true)

    fun outputDevices(): List<String> = devices(false)

    private fun devices(input: Boolean): List<String> {
        val result = mutableListOf(DEFAULT_DEVICE)
        val voiceChatDevices = if (input) {
            VocaboomVoiceChatPlugin.clientMicrophoneDevices()
        } else {
            VocaboomVoiceChatPlugin.clientSpeakerDevices()
        }
        if (voiceChatDevices.isNotEmpty()) {
            for (device in voiceChatDevices) {
                if (device !in result) {
                    result.add(device)
                }
            }
            return result
        }

        for (info in AudioSystem.getMixerInfo()) {
            try {
                val mixer = AudioSystem.getMixer(info)
                val supported = if (input) mixer.targetLineInfo.isNotEmpty() else mixer.sourceLineInfo.isNotEmpty()
                if (supported && info.name !in result) {
                    result.add(info.name)
                }
            } catch (ignored: Exception) {
            }
        }
        return result
    }

    fun openInput(format: AudioFormat, selected: String?): TargetDataLine {
        val lineInfo = DataLine.Info(TargetDataLine::class.java, format)
        val mixerInfo = findSelectedMixer(selected)
        val line = if (mixerInfo == null) {
            AudioSystem.getLine(lineInfo) as TargetDataLine
        } else {
            AudioSystem.getMixer(mixerInfo).getLine(lineInfo) as TargetDataLine
        }
        line.open(format)
        return line
    }

    fun openOutput(format: AudioFormat, selected: String?): SourceDataLine {
        val lineInfo = DataLine.Info(SourceDataLine::class.java, format)
        val mixerInfo = findSelectedMixer(selected)
        val line = if (mixerInfo == null) {
            AudioSystem.getLine(lineInfo) as SourceDataLine
        } else {
            AudioSystem.getMixer(mixerInfo).getLine(lineInfo) as SourceDataLine
        }
        line.open(format)
        return line
    }

    private fun findMixer(name: String?): Mixer.Info? {
        if (name.isNullOrBlank() || name == DEFAULT_DEVICE) {
            return null
        }
        return AudioSystem.getMixerInfo().firstOrNull { it.name == name }
    }

    fun syncSimpleVoiceChatInput(value: String?) {
        updateSimpleVoiceChatConfig("microphone", configName(value))
    }

    fun syncSimpleVoiceChatOutput(value: String?) {
        updateSimpleVoiceChatConfig("speaker", configName(value))
    }

    fun preferNativeSimpleVoiceChatBackend() {
        updateSimpleVoiceChatConfig(null, null)
    }

    fun selectedInputDevice(fallback: String): String = selectedVoiceChatDevice("microphone", fallback)

    fun selectedOutputDevice(fallback: String): String = selectedVoiceChatDevice("speaker", fallback)

    private fun selectedVoiceChatDevice(key: String, fallback: String): String {
        if (!VocaboomVoiceChatPlugin.isClientAvailable()) {
            return fallback
        }
        val selected = VocaboomVoiceChatPlugin.clientAudioDevice(key)
        return if (!selected.isNullOrBlank()) selected else DEFAULT_DEVICE
    }

    private fun updateSimpleVoiceChatConfig(changedKey: String?, changedValue: String?) {
        val file = FabricLoader.getInstance().configDir.resolve("voicechat").resolve("voicechat-client.properties")
        try {
            val properties = Properties()
            if (Files.isRegularFile(file)) {
                Files.newInputStream(file).use { properties.load(it) }
            }

            if (changedKey != null) {
                properties.setProperty(changedKey, changedValue ?: "")
                VocaboomVoiceChatPlugin.setClientAudioDevice(changedKey, changedValue)
            }

            if (changedKey == null && properties.containsKey(JAVA_MICROPHONE_KEY)) {
                return
            }
            properties.putIfAbsent(JAVA_MICROPHONE_KEY, "false")
            Files.createDirectories(file.parent)
            val bytes = ByteArrayOutputStream().also { properties.store(it, "Choix audio synchronisés par Vocaboom") }.toByteArray()
            file.writeBytesAtomically(bytes)
        } catch (exception: Exception) {
            Vocaboom.LOGGER.warn("Impossible de mettre à jour {}", file, exception)
        }
    }

    /** Null means "system default"; a named device that Java Sound does not know is an error, never a silent fallback. */
    private fun findSelectedMixer(selected: String?): Mixer.Info? {
        val mixerInfo = findMixer(selected)
        if (mixerInfo == null && !selected.isNullOrBlank() && selected != DEFAULT_DEVICE) {
            throw LineUnavailableException("périphérique « $selected » introuvable dans Java Sound")
        }
        return mixerInfo
    }

    private fun configName(value: String?): String = if (value != null && value != DEFAULT_DEVICE) value else ""
}
