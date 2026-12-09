package me.oddlyoko.vocaboom.client.audio

import java.util.concurrent.atomic.AtomicBoolean
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.TargetDataLine
import kotlin.math.sin
import kotlin.math.sqrt

internal class AudioSetupProbe : AutoCloseable {
    // One flag per capture run: an earlier run still winding down after stop() cannot end the new one.
    private var running = AtomicBoolean()

    @Volatile
    private var level = 0.0f

    @Volatile
    private var status = "Initialisation du microphone…"

    @Volatile
    private var captureFormat: AudioFormat? = null

    @Volatile
    private var recent = ByteArray(0)
    private var writePosition = 0
    private var full = false
    private var thread: Thread? = null

    @Synchronized
    fun start() {
        stop()
        val run = AtomicBoolean(true)
        running = run
        val worker = Thread({ capture(run) }, "Vocaboom-Audio-Test")
        thread = worker
        worker.isDaemon = true
        worker.start()
    }

    fun level(): Float = level

    fun status(): String = status

    @Synchronized
    fun stop() {
        running.set(false)
        val previous = thread
        thread = null
        if (previous != null && previous !== Thread.currentThread()) {
            previous.interrupt()
            try {
                previous.join(350L)
            } catch (ignored: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }

    private fun capture(run: AtomicBoolean) {
        var line: TargetDataLine? = null
        try {
            for (candidate in FORMATS) {
                try {
                    line = AudioDeviceManager.openInput(candidate, MicrophonePreferences.inputDevice())
                    break
                } catch (ignored: Exception) {
                }
            }

            if (line == null) {
                throw IllegalStateException("aucun format compatible")
            }

            val format = line.format
            captureFormat = format
            resetRecent(ByteArray(maxOf(4096, Math.round(format.frameRate) * format.frameSize * 3)))
            line.start()
            status = describe(format)
            val buffer = ByteArray(maxOf(1024, Math.round(format.frameRate / 40.0f) * format.frameSize))
            while (run.get() && !Thread.currentThread().isInterrupted) {
                val count = line.read(buffer, 0, buffer.size)
                if (count > 0) {
                    monitor(buffer, count, format)
                }
            }
        } catch (exception: Exception) {
            status = "Micro indisponible · ${safeMessage(exception)}"
        } finally {
            if (line != null) {
                try {
                    line.stop()
                } catch (ignored: Exception) {
                }

                line.close()
            }
            run.set(false)
        }
    }

    @Synchronized
    private fun resetRecent(buffer: ByteArray) {
        recent = buffer
        writePosition = 0
        full = false
    }

    @Synchronized
    private fun monitor(audio: ByteArray, length: Int, format: AudioFormat) {
        val bytes = format.sampleSizeInBits / 8
        val channels = format.channels
        val frameSize = format.frameSize
        val frames = length / frameSize
        if (frames <= 0) {
            return
        }
        var squares = 0.0
        for (frame in 0 until frames) {
            var mixed = 0.0
            for (channel in 0 until channels) {
                val offset = frame * frameSize + channel * bytes
                if (bytes == 3) {
                    val sample = (audio[offset].toInt() and 0xFF) or
                        ((audio[offset + 1].toInt() and 0xFF) shl 8) or
                        (audio[offset + 2].toInt() shl 16)
                    mixed += sample / 8388608.0
                } else {
                    val sample = ((audio[offset].toInt() and 0xFF) or (audio[offset + 1].toInt() shl 8)).toShort()
                    mixed += sample / 32768.0
                }
            }

            mixed /= channels
            squares += mixed * mixed
        }

        val measured = minOf(1.0, sqrt(squares / frames) * 4.0 * MicrophonePreferences.inputGain()).toFloat()
        level = level * 0.72f + measured * 0.28f
        var source = 0
        while (source < length && recent.isNotEmpty()) {
            val count = minOf(length - source, recent.size - writePosition)
            audio.copyInto(recent, writePosition, source, source + count)
            source += count
            writePosition += count
            if (writePosition >= recent.size) {
                writePosition = 0
                full = true
            }
        }
    }

    fun playRecent() {
        val format = captureFormat
        val sample = snapshot()
        if (format != null && sample.size >= format.frameSize * 100) {
            play(sample, format, "Lecture du microphone terminée")
        } else {
            status = "Parlez quelques secondes avant l'écoute"
        }
    }

    fun playTone() {
        val toneFormat = format(16000.0f, 16, 1)
        val audio = ByteArray(32000)
        for (sample in 0 until 16000) {
            val envelope = minOf(1.0, minOf(sample / 900.0, (16000 - sample) / 900.0))
            val value = (sin(3287.6767119817187 * sample / 16000.0) * 8500.0 * envelope).toInt().toShort()
            audio[sample * 2] = value.toByte()
            audio[sample * 2 + 1] = (value.toInt() ushr 8).toByte()
        }
        play(audio, toneFormat, "Sortie audio opérationnelle")
    }

    private fun play(audio: ByteArray, format: AudioFormat, complete: String) {
        status = "Lecture en cours…"
        val playback = Thread({
            try {
                AudioDeviceManager.openOutput(format, MicrophonePreferences.outputDevice()).use { output ->
                    output.start()
                    output.write(audio, 0, audio.size)
                    output.drain()
                    status = complete
                }
            } catch (exception: Exception) {
                status = "Lecture impossible · ${safeMessage(exception)}"
            }
        }, "Vocaboom-Audio-Playback")
        playback.isDaemon = true
        playback.start()
    }

    @Synchronized
    private fun snapshot(): ByteArray {
        if (recent.isEmpty()) {
            return ByteArray(0)
        }
        if (!full) {
            return recent.copyOf(writePosition)
        }
        val result = ByteArray(recent.size)
        val tail = recent.size - writePosition
        recent.copyInto(result, 0, writePosition, writePosition + tail)
        recent.copyInto(result, tail, 0, writePosition)
        return result
    }

    override fun close() {
        stop()
    }

    companion object {
        private val FORMATS = arrayOf(
            format(96000.0f, 24, 2),
            format(48000.0f, 16, 2),
            format(48000.0f, 16, 1),
            format(16000.0f, 16, 1),
        )

        private fun format(rate: Float, bits: Int, channels: Int): AudioFormat =
            AudioFormat(AudioFormat.Encoding.PCM_SIGNED, rate, bits, channels, channels * (bits / 8), rate, false)

        private fun describe(format: AudioFormat): String =
            "${Math.round(format.sampleRate)} Hz · ${format.sampleSizeInBits} bits · ${if (format.channels == 2) "stéréo" else "mono"}"

        private fun safeMessage(exception: Exception): String = exception.message ?: exception.javaClass.simpleName
    }
}
