package me.oddlyoko.vocaboom.client.audio

import com.google.gson.JsonParser
import com.sun.jna.Native
import me.oddlyoko.vocaboom.client.ManagerClientState
import me.oddlyoko.vocaboom.client.language.LanguageItemMatcher
import me.oddlyoko.vocaboom.client.language.LanguagePackManager
import me.oddlyoko.vocaboom.client.language.RecognitionText
import me.oddlyoko.vocaboom.network.SpokenItemPayload
import me.oddlyoko.vocaboom.voicechat.VocaboomVoiceChatPlugin
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component
import org.vosk.Recognizer
import java.nio.file.Files
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.function.Consumer
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.LineUnavailableException
import javax.sound.sampled.TargetDataLine
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

internal class VoiceRecognitionService(
    private val client: Minecraft,
    private val matcher: LanguageItemMatcher,
    languagePacks: List<LanguagePackManager.ActivePack>,
) {
    private val languagePacks = languagePacks.toList()
    private val running = AtomicBoolean(false)

    // Bumped by each start(): a worker from an earlier run, still winding down, must not touch the new run's state.
    @Volatile
    private var generation = 0
    private val sharedAudio = ArrayBlockingQueue<ShortArray>(40)
    private val sharedAudioSink = Consumer<ShortArray> { acceptSharedAudio(it) }
    private var worker: Thread? = null

    @Volatile
    private var lastPartialCheck = 0L

    /** Per language: how many times each target was already sent for the utterance in progress. */
    private val sentInUtterance = ConcurrentHashMap<String, MutableMap<String, Int>>()
    private val lastPartials = ConcurrentHashMap<String, String>()

    @Volatile
    private var captureDescription = "Initialisation du microphone…"

    @Volatile
    private var inputLevel = 0.0f

    @Volatile
    private var lastAudioFrame = 0L

    @Volatile
    private var lastTranscript = "Aucune phrase reconnue"

    @Volatile
    private var audioTestStatus = "Prêt pour les tests audio"
    private val levelHistory = FloatArray(64)
    private val recentAudio = ByteArray(96000)
    private var recentWritePosition = 0
    private var recentAudioFull = false

    fun isRunning(): Boolean = running.get()

    fun captureDescription(): String = captureDescription

    fun inputLevel(): Float = if (hasRecentAudio()) inputLevel else 0.0f

    fun hasRecentAudio(): Boolean = lastAudioFrame > 0L && System.currentTimeMillis() - lastAudioFrame < 1500L

    @Synchronized
    fun levelHistory(): FloatArray = levelHistory.clone()

    fun lastTranscript(): String = lastTranscript

    fun audioTestStatus(): String = audioTestStatus

    fun start() {
        if (languagePacks.isEmpty()) {
            captureDescription = "Aucune langue installée ou active"
        } else if (running.compareAndSet(false, true)) {
            captureDescription = "Initialisation du microphone…"
            sentInUtterance.clear()
            val run = ++generation
            val shared = VocaboomVoiceChatPlugin.isClientAvailable()
            val thread = Thread(
                { if (shared) listenSharedVoiceChat(run) else listenLocalMicrophone(run) },
                if (shared) "Vocaboom-VoiceChat" else "Vocaboom-Micro",
            )
            worker = thread
            thread.isDaemon = true
            thread.start()
        }
    }

    fun stop() {
        running.set(false)
        VocaboomVoiceChatPlugin.clearClientAudioSink(sharedAudioSink)
        sharedAudio.clear()
        captureDescription = "Microphone coupé"
        worker?.interrupt()
    }

    private fun isCurrent(run: Int): Boolean = running.get() && generation == run && !Thread.currentThread().isInterrupted

    private fun listenLocalMicrophone(run: Int) {
        if (!modelsPresent(run)) {
            return
        }
        var sessions: List<ModelSession> = emptyList()
        try {
            openBestMicrophone().use { microphone ->
                sessions = openSessions()
                val format = microphone.format
                val downsampler = PcmDownsampler(format)
                microphone.start()
                announceFormat(format)
                val sourceFrames = maxOf(1, Math.round(format.sampleRate / 50.0f))
                val buffer = ByteArray(sourceFrames * format.frameSize)
                while (isCurrent(run)) {
                    val count = microphone.read(buffer, 0, buffer.size)
                    if (count > 0) {
                        val recognitionAudio = downsampler.convert(buffer, count)
                        processRecognitionAudio(sessions, recognitionAudio)
                    }
                }
                microphone.stop()
            }
        } catch (exception: Exception) {
            fail(run, "Micro/reconnaissance indisponible : ${exception.message}")
        } finally {
            closeSessions(sessions)
            if (generation == run) {
                running.set(false)
            }
        }
    }

    private fun listenSharedVoiceChat(run: Int) {
        if (!modelsPresent(run)) {
            return
        }
        VocaboomVoiceChatPlugin.setClientAudioSink(sharedAudioSink)
        var sessions: List<ModelSession> = emptyList()
        try {
            sessions = openSessions()
            captureDescription = "Simple Voice Chat · 48 kHz / 16 bits · ${languagePacks.size} langue(s)"
            while (isCurrent(run)) {
                val frame = sharedAudio.poll(250L, TimeUnit.MILLISECONDS)
                if (frame != null) {
                    processRecognitionAudio(sessions, downsampleVoiceChat(frame))
                }
            }
        } catch (ignored: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (exception: Exception) {
            fail(run, "Flux Simple Voice Chat indisponible : ${exception.message}")
        } finally {
            closeSessions(sessions)
            if (generation == run) {
                VocaboomVoiceChatPlugin.clearClientAudioSink(sharedAudioSink)
                sharedAudio.clear()
                running.set(false)
            }
        }
    }

    private fun acceptSharedAudio(audio: ShortArray?) {
        if (running.get() && audio != null && audio.isNotEmpty()) {
            if (!sharedAudio.offer(audio)) {
                sharedAudio.poll()
                sharedAudio.offer(audio)
            }
        }
    }

    private fun processRecognitionAudio(sessions: List<ModelSession>, recognitionAudio: ByteArray) {
        if (recognitionAudio.isEmpty()) {
            return
        }
        amplifyPcm16(recognitionAudio, MicrophonePreferences.inputGain())
        monitorAudio(recognitionAudio)
        val inspectPartial = System.currentTimeMillis() - lastPartialCheck >= 120L
        if (inspectPartial) {
            lastPartialCheck = System.currentTimeMillis()
        }

        for (session in sessions) {
            val recognizer = session.recognizer
            if (recognizer.acceptWaveForm(recognitionAudio, recognitionAudio.size)) {
                lastPartials.remove(session.language)
                handleResult(session.language, extractField(recognizer.result, "text"), false)
            } else if (inspectPartial) {
                val partial = extractField(recognizer.partialResult, "partial")
                val previous = lastPartials.getOrDefault(session.language, "")
                if (partial.isNotBlank() && partial != previous) {
                    lastPartials[session.language] = partial
                    handleResult(session.language, partial, true)
                }
            }
        }
    }

    private fun modelsPresent(run: Int): Boolean {
        for (pack in languagePacks) {
            if (!Files.isDirectory(pack.model)) {
                fail(run, "Modèle vocal introuvable pour ${pack.id}")
                return false
            }
        }
        return true
    }

    private fun openSessions(): List<ModelSession> {
        val result = ArrayList<ModelSession>()
        try {
            captureDescription = "Chargement du modèle vocal…"
            for (pack in languagePacks) {
                result.add(ModelSession(pack.id, Recognizer(ModelCache.get(pack.model), RECOGNITION_RATE)))
            }
            return result
        } catch (exception: Exception) {
            closeSessions(result)
            throw exception
        }
    }

    private fun announceFormat(format: AudioFormat) {
        val rate = Math.round(format.sampleRate)
        val bits = format.sampleSizeInBits
        val channels = format.channels
        captureDescription = "$rate Hz · $bits bits · ${if (channels == 2) "stéréo" else "mono"}"
        client.execute {
            client.player?.sendSystemMessage(Component.literal("§d[Vocaboom] §7Capture : $rate Hz, $bits bits, ${if (channels == 2) "stéréo" else "mono"}."))
        }
    }

    private fun handleResult(language: String, text: String?, partial: Boolean) {
        // A final result ends the utterance, even a blank one: its counts must not hold back the next utterance.
        val sent = if (partial) sentInUtterance.getOrPut(language) { HashMap() } else sentInUtterance.remove(language) ?: HashMap()
        if (text == null || text.isBlank()) {
            return
        }
        lastTranscript = "${language.uppercase()} · ${if (partial) "$text …" else text}"
        // A partial result repeats the whole utterance so far: send a target only when it is spoken once more.
        for (match in matcher.matchAll(language, text)) {
            val id = match.id.toString()
            val target = "${match.type}:$id"
            if (match.spoken > (sent[target] ?: 0)) {
                sent[target] = match.spoken
                client.execute {
                    if (client.connection != null && ClientPlayNetworking.canSend(SpokenItemPayload.ID)) {
                        ClientPlayNetworking.send(SpokenItemPayload(match.type, id))
                        ManagerClientState.addHistory(text, "${match.alias} → ${match.type}:$id")
                        client.player?.sendOverlayMessage(Component.literal("§d[Vocaboom] §7Entendu : « $text »"))
                    }
                }
            }
        }
    }

    private fun fail(run: Int, message: String) {
        if (generation != run) {
            return
        }
        running.set(false)
        captureDescription = "Erreur : $message"
        client.execute {
            client.player?.sendSystemMessage(Component.literal("§c[Vocaboom] $message"))
        }
    }

    fun playRecentAudio() {
        val sample = recentAudioSnapshot()
        if (sample.size < 3200) {
            audioTestStatus = "Pas encore assez de son enregistré"
            return
        }
        audioTestStatus = "Lecture des dernières secondes…"
        val playback = Thread({
            val format = pcmFormat(RECOGNITION_RATE, 16, 1)
            try {
                AudioDeviceManager.openOutput(format, MicrophonePreferences.outputDevice()).use { speakers ->
                    speakers.start()
                    speakers.write(sample, 0, sample.size)
                    speakers.drain()
                    audioTestStatus = "Lecture micro terminée"
                }
            } catch (exception: Exception) {
                audioTestStatus = "Lecture impossible : ${exception.message}"
            }
        }, "Vocaboom-Test-Micro")
        playback.isDaemon = true
        playback.start()
    }

    fun playTestTone() {
        audioTestStatus = "Test des haut-parleurs…"
        val tone = Thread({
            val format = pcmFormat(RECOGNITION_RATE, 16, 1)
            val audio = ByteArray(16000)
            for (sample in 0 until audio.size / 2) {
                val envelope = minOf(1.0, minOf(sample / 800.0, (audio.size / 2 - sample) / 800.0))
                val value = (sin(2764.601535159018 * sample / RECOGNITION_RATE) * 9000.0 * envelope).toInt().toShort()
                audio[sample * 2] = value.toByte()
                audio[sample * 2 + 1] = (value.toInt() ushr 8).toByte()
            }

            try {
                AudioDeviceManager.openOutput(format, MicrophonePreferences.outputDevice()).use { speakers ->
                    speakers.start()
                    speakers.write(audio, 0, audio.size)
                    speakers.drain()
                    audioTestStatus = "Haut-parleurs opérationnels"
                }
            } catch (exception: Exception) {
                audioTestStatus = "Test impossible : ${exception.message}"
            }
        }, "Vocaboom-Test-Haut-Parleurs")
        tone.isDaemon = true
        tone.start()
    }

    @Synchronized
    private fun monitorAudio(audio: ByteArray) {
        if (audio.size < 2) {
            return
        }
        lastAudioFrame = System.currentTimeMillis()
        var squares = 0.0
        val samples = audio.size / 2
        for (i in 0 until samples) {
            val value = ((audio[i * 2].toInt() and 0xFF) or (audio[i * 2 + 1].toInt() shl 8)).toShort()
            val normalized = value / 32768.0
            squares += normalized * normalized
        }

        val rms = minOf(1.0, sqrt(squares / samples) * 4.0).toFloat()
        inputLevel = inputLevel * 0.68f + rms * 0.32f
        levelHistory.copyInto(levelHistory, 0, 1, levelHistory.size)
        levelHistory[levelHistory.size - 1] = inputLevel
        var sourceOffset = 0
        while (sourceOffset < audio.size) {
            val count = minOf(audio.size - sourceOffset, recentAudio.size - recentWritePosition)
            audio.copyInto(recentAudio, recentWritePosition, sourceOffset, sourceOffset + count)
            recentWritePosition += count
            sourceOffset += count
            if (recentWritePosition == recentAudio.size) {
                recentWritePosition = 0
                recentAudioFull = true
            }
        }
    }

    @Synchronized
    private fun recentAudioSnapshot(): ByteArray {
        if (!recentAudioFull) {
            return recentAudio.copyOf(recentWritePosition)
        }
        val result = ByteArray(recentAudio.size)
        val tail = recentAudio.size - recentWritePosition
        recentAudio.copyInto(result, 0, recentWritePosition, recentWritePosition + tail)
        recentAudio.copyInto(result, tail, 0, recentWritePosition)
        return result
    }

    private class PcmDownsampler(format: AudioFormat) {
        private val channels = format.channels
        private val bytesPerSample = format.sampleSizeInBits / 8
        private val frameSize = format.frameSize
        private val framesPerOutput = maxOf(1, Math.round(format.sampleRate / RECOGNITION_RATE))

        init {
            if (format.isBigEndian ||
                (bytesPerSample != 2 && bytesPerSample != 3) ||
                abs(format.sampleRate / RECOGNITION_RATE - framesPerOutput.toFloat()) > 0.001f
            ) {
                throw IllegalArgumentException("format PCM non convertible : $format")
            }
        }

        fun convert(source: ByteArray, length: Int): ByteArray {
            val sourceFrames = length / frameSize
            val outputSamples = sourceFrames / framesPerOutput
            val output = ByteArray(outputSamples * 2)
            for (sample in 0 until outputSamples) {
                var sum = 0L
                val firstFrame = sample * framesPerOutput
                for (frame in 0 until framesPerOutput) {
                    val frameOffset = (firstFrame + frame) * frameSize
                    for (channel in 0 until channels) {
                        val offset = frameOffset + channel * bytesPerSample
                        sum += readAs16Bit(source, offset).toLong()
                    }
                }

                val mixed = (sum / (framesPerOutput * channels).toLong()).toInt().coerceIn(-32768, 32767)
                output[sample * 2] = mixed.toByte()
                output[sample * 2 + 1] = (mixed ushr 8).toByte()
            }
            return output
        }

        private fun readAs16Bit(source: ByteArray, offset: Int): Int {
            if (bytesPerSample == 2) {
                return ((source[offset].toInt() and 0xFF) or (source[offset + 1].toInt() shl 8)).toShort().toInt()
            }
            var value = (source[offset].toInt() and 0xFF) or
                ((source[offset + 1].toInt() and 0xFF) shl 8) or
                ((source[offset + 2].toInt() and 0xFF) shl 16)
            if ((value and 0x800000) != 0) {
                value = value or 0xFF000000.toInt()
            }
            return value shr 8
        }
    }

    private data class ModelSession(val language: String, val recognizer: Recognizer)

    companion object {
        private const val RECOGNITION_RATE = 16000.0f
        private val CAPTURE_FORMATS = arrayOf(
            pcmFormat(96000.0f, 24, 2),
            pcmFormat(96000.0f, 24, 1),
            pcmFormat(48000.0f, 16, 2),
            pcmFormat(48000.0f, 16, 1),
            pcmFormat(RECOGNITION_RATE, 16, 1),
        )

        private fun downsampleVoiceChat(source: ShortArray): ByteArray {
            val samples = source.size / 3
            val output = ByteArray(samples * 2)
            for (i in 0 until samples) {
                val value = (source[i * 3] + source[i * 3 + 1] + source[i * 3 + 2]) / 3
                output[i * 2] = value.toByte()
                output[i * 2 + 1] = (value ushr 8).toByte()
            }
            return output
        }

        private fun closeSessions(sessions: List<ModelSession>) {
            for (session in sessions) {
                try {
                    session.recognizer.close()
                } catch (ignored: Exception) {
                }
            }
        }

        private fun openBestMicrophone(): TargetDataLine {
            val device = MicrophonePreferences.inputDevice()
            var lastError: Exception? = null
            for (format in CAPTURE_FORMATS) {
                try {
                    return AudioDeviceManager.openInput(format, device)
                } catch (exception: Exception) {
                    lastError = exception
                }
            }
            throw LineUnavailableException("micro « $device » impossible à ouvrir en 96, 48 ou 16 kHz : ${lastError?.message}")
        }

        private fun pcmFormat(rate: Float, bits: Int, channels: Int): AudioFormat {
            val frameSize = channels * (bits / 8)
            return AudioFormat(AudioFormat.Encoding.PCM_SIGNED, rate, bits, channels, frameSize, rate, false)
        }

        private fun extractField(json: String?, field: String): String = try {
            val utf8Json = RecognitionText.decodeNativeUtf8(json, Native.getDefaultStringEncoding())
            JsonParser.parseString(utf8Json).asJsonObject.get(field).asString
        } catch (ignored: Exception) {
            ""
        }

        private fun amplifyPcm16(audio: ByteArray, gain: Float) {
            if (gain > 0.99f && gain < 1.01f) {
                return
            }
            for (i in 0 until audio.size - 1 step 2) {
                val source = ((audio[i].toInt() and 0xFF) or (audio[i + 1].toInt() shl 8)).toShort()
                val amplified = Math.round(source.toFloat() * gain).coerceIn(-32768, 32767)
                audio[i] = amplified.toByte()
                audio[i + 1] = (amplified ushr 8).toByte()
            }
        }
    }
}
