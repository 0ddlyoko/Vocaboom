package me.oddlyoko.vocaboom.client.audio

import me.oddlyoko.vocaboom.Vocaboom
import org.vosk.Model
import java.nio.file.Path

/**
 * Keeps Vosk models loaded for the whole session: loading one takes seconds (much more on slow disks or with an
 * antivirus scanning it), a recognizer on a loaded model takes milliseconds. Closing a model while a recognizer still
 * uses it is safe: Vosk reference-counts models natively.
 */
internal object ModelCache {
    private val models = HashMap<Path, Model>()

    @Synchronized
    fun get(path: Path): Model = models.getOrPut(path) { Model(path.toString()) }

    /** Loads [paths] on a background thread so the first activation does not wait for the disk. */
    fun preload(paths: List<Path>) {
        val thread = Thread({
            for (path in paths) {
                try {
                    get(path)
                } catch (exception: Exception) {
                    Vocaboom.LOGGER.warn("Préchargement du modèle vocal impossible : {}", path, exception)
                }
            }
        }, "Vocaboom-Model-Preload")
        thread.isDaemon = true
        thread.start()
    }

    /** Forgets every model, e.g. after a pack was installed or replaced on disk. */
    @Synchronized
    fun clear() {
        models.values.forEach { it.close() }
        models.clear()
    }
}
