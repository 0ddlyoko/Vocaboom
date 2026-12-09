package me.oddlyoko.vocaboom.client.language

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import me.oddlyoko.vocaboom.Vocaboom
import me.oddlyoko.vocaboom.client.audio.MicrophonePreferences
import net.fabricmc.loader.api.FabricLoader
import java.io.BufferedInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.DigestInputStream
import java.security.MessageDigest
import java.time.Duration
import java.util.HexFormat
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.zip.ZipInputStream
import kotlin.math.max
import kotlin.math.min

internal object LanguagePackManager {
    const val CATALOG_URL = "https://raw.githubusercontent.com/LeKyks77/voice-destroy-language-packs/main/manifest.json"
    private const val MAX_ARCHIVE_SIZE = 2147483648L
    private const val MAX_EXTRACTED_SIZE = 12884901888L
    private val HTTP: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(15))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build()
    private val WORKER: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "Vocaboom-Language-Packs").apply { isDaemon = true }
    }
    private val CATALOG = LinkedHashMap<String, CatalogPack>()
    private val STATES = LinkedHashMap<String, TransferState>()
    private lateinit var root: Path

    @Volatile
    private var catalogStatus = "Catalogue local prêt"

    @Synchronized
    fun initialize() {
        if (::root.isInitialized) return
        root = FabricLoader.getInstance().configDir.resolve(Vocaboom.MOD_ID).resolve("language-packs")
        try {
            Files.createDirectories(root)
        } catch (ignored: IOException) {
        }
        loadFallbackCatalog()
        refreshCatalog()
    }

    @Synchronized
    fun catalog(): List<CatalogPack> {
        initialize()
        return CATALOG.values.sortedWith(compareBy<CatalogPack> { it.id }.thenBy { it.variantOrder() })
    }

    @Synchronized
    fun catalogLanguages(): List<CatalogLanguage> {
        initialize()
        return catalog().groupBy { it.id }.values.map { variants ->
            val first = variants.first()
            CatalogLanguage(first.id, first.language, first.nativeName, variants)
        }
    }

    fun catalogStatus(): String = catalogStatus

    @Synchronized
    fun state(id: String, variant: String?): TransferState =
        STATES[packKey(id, variant)] ?: TransferState("", 0.0, false)

    fun isInstalled(id: String): Boolean {
        initialize()
        val pack = root.resolve(id).normalize()
        return pack.startsWith(root) &&
            Files.isRegularFile(pack.resolve("pack.json")) &&
            Files.isRegularFile(pack.resolve("dictionary.json")) &&
            Files.isRegularFile(pack.resolve("model").resolve("am").resolve("final.mdl"))
    }

    fun isInstalled(id: String, variant: String?): Boolean =
        isInstalled(id) && installedVariant(id) == normalizeVariant(variant)

    fun installedVariant(id: String): String {
        initialize()
        val descriptor = root.resolve(id).resolve("pack.json")
        return try {
            val obj = JsonParser.parseString(Files.readString(descriptor, StandardCharsets.UTF_8)).asJsonObject
            if (obj.has("variant")) normalizeVariant(obj.get("variant").asString) else "small"
        } catch (ignored: Exception) {
            "small"
        }
    }

    fun activePacks(): List<ActivePack> {
        initialize()
        val result = ArrayList<ActivePack>()
        addActive(result, MicrophonePreferences.primaryLanguage())
        addActive(result, MicrophonePreferences.secondaryLanguage())
        return result
    }

    private fun addActive(result: MutableList<ActivePack>, id: String?) {
        if (!id.isNullOrBlank() && result.none { it.id == id } && isInstalled(id)) {
            val packRoot = root.resolve(id)
            result.add(ActivePack(id, packRoot, packRoot.resolve("model"), packRoot.resolve("dictionary.json")))
        }
    }

    fun refreshCatalog() {
        initialize()
        catalogStatus = "Mise à jour du catalogue…"
        val request = HttpRequest.newBuilder(URI.create(CATALOG_URL))
            .timeout(Duration.ofSeconds(20))
            .header("Accept", "application/json")
            .GET()
            .build()
        HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)).thenAccept { response ->
            if (response.statusCode() != 200) {
                throw IllegalStateException("HTTP ${response.statusCode()}")
            }
            val parsed = parseCatalog(response.body())
            synchronized(this) {
                CATALOG.clear()
                parsed.forEach { CATALOG[it.key()] = it }
            }
            val languages = parsed.map { it.id }.distinct().size
            catalogStatus = "$languages langues · ${parsed.size} modèles"
        }.exceptionally {
            catalogStatus = "Catalogue hors ligne · langues installées disponibles"
            null
        }
    }

    fun install(id: String, variant: String?, onChanged: Runnable?): CompletableFuture<Boolean> {
        initialize()
        val key = packKey(id, variant)
        val pack = synchronized(this) { CATALOG[key] } ?: return CompletableFuture.completedFuture(false)
        synchronized(this) {
            val current = STATES[key]
            if (current != null && current.busy) {
                return CompletableFuture.completedFuture(false)
            }
            STATES[key] = TransferState("Connexion…", 0.0, true)
        }
        return CompletableFuture.supplyAsync({
            val part = root.resolve("$id-${pack.variant}.zip.part")
            val installing = root.resolve("$id-${pack.variant}.installing")
            try {
                if (pack.archiveSize <= 0L || pack.archiveSize > MAX_ARCHIVE_SIZE) {
                    throw IOException("taille de pack refusée")
                }
                download(pack, part)
                updateState(key, "Vérification…", 0.96, true)
                if (Files.size(part) != pack.archiveSize) {
                    throw IOException("taille reçue incorrecte")
                }
                val hash = sha256(part)
                if (!hash.equals(pack.sha256, ignoreCase = true)) {
                    throw IOException("empreinte SHA-256 incorrecte")
                }
                deleteTree(installing)
                Files.createDirectories(installing)
                extractVerified(part, installing)
                validateInstalled(pack, installing)
                val destination = root.resolve(id)
                val backup = root.resolve("$id.previous")
                deleteTree(backup)
                if (Files.exists(destination)) {
                    move(destination, backup)
                }
                try {
                    move(installing, destination)
                    deleteTree(backup)
                } catch (installError: Exception) {
                    if (Files.exists(backup) && !Files.exists(destination)) {
                        move(backup, destination)
                    }
                    throw installError
                }
                updateState(key, "Installé · ${pack.variantName} ${pack.version}", 1.0, false)
                true
            } catch (exception: Exception) {
                updateState(key, "Échec · ${safeMessage(exception)}", 0.0, false)
                false
            } finally {
                try {
                    Files.deleteIfExists(part)
                } catch (ignored: IOException) {
                }
                try {
                    deleteTree(installing)
                } catch (ignored: IOException) {
                }
                onChanged?.run()
            }
        }, WORKER)
    }

    private fun download(pack: CatalogPack, destination: Path) {
        val request = HttpRequest.newBuilder(pack.downloadUrl).timeout(Duration.ofMinutes(60)).GET().build()
        val response = HTTP.send(request, HttpResponse.BodyHandlers.ofInputStream())
        if (response.statusCode() != 200) {
            throw IOException("téléchargement HTTP ${response.statusCode()}")
        }
        val declared = response.headers().firstValueAsLong("Content-Length").orElse(-1L)
        if (declared > MAX_ARCHIVE_SIZE || (declared > 0L && declared != pack.archiveSize)) {
            throw IOException("taille annoncée incorrecte")
        }
        var received = 0L
        BufferedInputStream(response.body()).use { input ->
            Files.newOutputStream(
                destination,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE,
            ).use { output ->
                val buffer = ByteArray(131072)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (count == 0) continue
                    received += count
                    if (received > MAX_ARCHIVE_SIZE || received > pack.archiveSize) {
                        throw IOException("archive trop volumineuse")
                    }
                    output.write(buffer, 0, count)
                    updateState(
                        pack.key(),
                        "Téléchargement · ${min(100L, received * 100L / pack.archiveSize)}%",
                        min(0.94, received.toDouble() / pack.archiveSize.toDouble() * 0.94),
                        true,
                    )
                }
            }
        }
    }

    private fun extractVerified(archive: Path, destination: Path) {
        val base = destination.toAbsolutePath().normalize()
        var extracted = 0L
        ZipInputStream(Files.newInputStream(archive), StandardCharsets.UTF_8).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name.replace('\\', '/')
                if (name.all { Character.isWhitespace(it) } || name.startsWith("/") || name.contains(":") || name.split("/").contains("..")) {
                    throw IOException("chemin dangereux dans le pack")
                }
                val target = base.resolve(name).normalize()
                if (!target.startsWith(base)) {
                    throw IOException("chemin sortant du pack")
                }
                if (entry.isDirectory) {
                    Files.createDirectories(target)
                } else {
                    Files.createDirectories(target.parent)
                    Files.newOutputStream(target, StandardOpenOption.CREATE_NEW).use { output ->
                        val buffer = ByteArray(131072)
                        while (true) {
                            val count = zip.read(buffer)
                            if (count < 0) break
                            if (count == 0) continue
                            extracted += count
                            if (extracted > MAX_EXTRACTED_SIZE) {
                                throw IOException("pack décompressé trop volumineux")
                            }
                            output.write(buffer, 0, count)
                        }
                    }
                }
                zip.closeEntry()
            }
        }
    }

    private fun validateInstalled(expected: CatalogPack, directory: Path) {
        val requiredFiles = listOf(
            "pack.json",
            "dictionary.json",
            "model/am/final.mdl",
            "model/conf/mfcc.conf",
            "model/conf/model.conf",
            "model/graph/phones/word_boundary.int",
        )
        for (required in requiredFiles) {
            if (!Files.isRegularFile(directory.resolve(required))) {
                throw IOException("fichier manquant : $required")
            }
        }
        val graph = Files.isRegularFile(directory.resolve("model/graph/HCLG.fst")) ||
            (Files.isRegularFile(directory.resolve("model/graph/HCLr.fst")) && Files.isRegularFile(directory.resolve("model/graph/Gr.fst")))
        if (!graph) {
            throw IOException("graphe Vosk incomplet")
        }
        val descriptor = JsonParser.parseString(Files.readString(directory.resolve("pack.json"), StandardCharsets.UTF_8)).asJsonObject
        if (expected.id != descriptor.get("id").asString ||
            expected.version != descriptor.get("version").asString ||
            expected.variant != (if (descriptor.has("variant")) normalizeVariant(descriptor.get("variant").asString) else "small") ||
            "vosk" != descriptor.get("engine").asString
        ) {
            throw IOException("métadonnées du pack incorrectes")
        }
        val dictionary = JsonParser.parseString(Files.readString(directory.resolve("dictionary.json"), StandardCharsets.UTF_8)).asJsonObject
        if (expected.id != dictionary.get("language").asString || !dictionary.has("aliases")) {
            throw IOException("dictionnaire incompatible")
        }
    }

    internal fun parseCatalog(json: String): List<CatalogPack> {
        val rootObject = JsonParser.parseString(json).asJsonObject
        val schema = rootObject.get("schema_version").asInt
        val result = ArrayList<CatalogPack>()
        when (schema) {
            1 -> for (element in rootObject.getAsJsonArray("packs")) {
                val obj = element.asJsonObject
                addParsedPack(
                    result,
                    obj.get("id").asString,
                    obj.get("language").asString,
                    obj.get("native_name").asString,
                    "small",
                    obj,
                )
            }
            2 -> for (languageElement in rootObject.getAsJsonArray("languages")) {
                val language = languageElement.asJsonObject
                val id = language.get("id").asString
                val englishName = language.get("language").asString
                val nativeName = language.get("native_name").asString
                for (variantElement in language.getAsJsonArray("variants")) {
                    val variant = variantElement.asJsonObject
                    addParsedPack(result, id, englishName, nativeName, variant.get("id").asString, variant)
                }
            }
            else -> throw IllegalArgumentException("catalogue incompatible")
        }
        if (result.isEmpty()) {
            throw IllegalArgumentException("catalogue vide")
        }
        return result
    }

    private fun addParsedPack(
        result: MutableList<CatalogPack>,
        rawId: String,
        language: String,
        nativeName: String,
        rawVariant: String,
        obj: JsonObject,
    ) {
        val id = rawId.lowercase()
        val variant = normalizeVariant(rawVariant)
        val size = obj.get("archive_size").asLong
        val hash = obj.get("sha256").asString
        if (id.matches(Regex("[a-z]{2,3}_[a-z0-9]{2,8}")) && size > 0L && size <= MAX_ARCHIVE_SIZE && hash.matches(Regex("(?i)[a-f0-9]{64}"))) {
            val uri = URI.create(obj.get("download_url").asString)
            if ("https".equals(uri.scheme, ignoreCase = true)) {
                val small = variant == "small"
                val variantName = string(obj, "name", if (small) "Small" else "Normal")
                val description = string(
                    obj,
                    "description",
                    if (small) {
                        "Reconnaissance légère et approximative, idéale pour les petits PC."
                    } else {
                        "Reconnaissance plus précise, modèle lourd destiné aux PC puissants."
                    },
                )
                val hardware = string(
                    obj,
                    "hardware",
                    if (small) "≈300 Mo de RAM · petits PC et Raspberry Pi" else "Jusqu’à 16 Go de RAM · i7 ou Ryzen récent recommandé",
                )
                val recommended = if (obj.has("recommended")) obj.get("recommended").asBoolean else small
                result.add(
                    CatalogPack(
                        id,
                        language,
                        nativeName,
                        variant,
                        variantName,
                        obj.get("version").asString,
                        uri,
                        size,
                        hash.uppercase(),
                        description,
                        hardware,
                        recommended,
                    ),
                )
            }
        }
    }

    @Synchronized
    private fun loadFallbackCatalog() {
        val fallback = listOf(
            CatalogPack(
                "fr_fr", "French", "Français", "small", "Small", "1.1.0",
                URI.create("https://github.com/LeKyks77/voice-destroy-language-packs/releases/download/packs-v1.1.0/voice-destroy-language-fr_fr-small-1.1.0.zip"),
                42211406L, "8C10CF725A5B6DA4E2F32C0C5A62BF3AB56BB002AD157F69D29C5FEC2D1F5203",
                "Reconnaissance légère et plus approximative, idéale pour les petits PC.",
                "Environ 300 Mo de RAM · petits PC et Raspberry Pi",
                true,
            ),
            CatalogPack(
                "fr_fr", "French", "Français", "normal", "Normal", "1.1.0",
                URI.create("https://github.com/LeKyks77/voice-destroy-language-packs/releases/download/packs-v1.1.0/voice-destroy-language-fr_fr-normal-1.1.0.zip"),
                1521755814L, "C4756B00E3B71728D4F54E86C9528CD45546E4BA18CBF2E458CDF9CADBC56309",
                "Reconnaissance plus précise, mais modèle très lourd réservé aux PC puissants.",
                "Jusqu’à 16 Go de RAM · Intel i7 ou AMD Ryzen récent recommandé",
                false,
            ),
            CatalogPack(
                "en_us", "English (United States)", "English (US)", "small", "Small", "1.1.0",
                URI.create("https://github.com/LeKyks77/voice-destroy-language-packs/releases/download/packs-v1.1.0/voice-destroy-language-en_us-small-1.1.0.zip"),
                41189848L, "DD5B8A89B21EC0674139B738ADE34BFB91CDF6D4BAFF9A6C476BBA11D67A64A0",
                "Lightweight, approximate recognition designed for low-end computers.",
                "Around 300 MB RAM · low-end PCs and Raspberry Pi",
                true,
            ),
            CatalogPack(
                "en_us", "English (United States)", "English (US)", "normal", "Normal", "1.1.0",
                URI.create("https://github.com/LeKyks77/voice-destroy-language-packs/releases/download/packs-v1.1.0/voice-destroy-language-en_us-normal-1.1.0.zip"),
                1911397674L, "4927489029760B7ECA2ECB566FB2D6BD027F1E08D93B2F5401BEDEDC52E01AFB",
                "More accurate recognition with a very large model intended for powerful PCs.",
                "Up to 16 GB RAM · recent Intel i7 or AMD Ryzen recommended",
                false,
            ),
        )
        fallback.forEach { CATALOG[it.key()] = it }
    }

    @Synchronized
    private fun updateState(id: String, message: String, progress: Double, busy: Boolean) {
        STATES[id] = TransferState(message, max(0.0, min(1.0, progress)), busy)
    }

    private fun sha256(file: Path): String {
        val digest = MessageDigest.getInstance("SHA-256")
        DigestInputStream(Files.newInputStream(file), digest).use { it.transferTo(OutputStream.nullOutputStream()) }
        return HexFormat.of().withUpperCase().formatHex(digest.digest())
    }

    private fun move(source: Path, destination: Path) {
        try {
            Files.move(source, destination, StandardCopyOption.ATOMIC_MOVE)
        } catch (ignored: AtomicMoveNotSupportedException) {
            Files.move(source, destination)
        }
    }

    private fun deleteTree(directory: Path?) {
        if (directory == null || !Files.exists(directory)) return
        val normalizedRoot = root.toAbsolutePath().normalize()
        val normalized = directory.toAbsolutePath().normalize()
        if (!normalized.startsWith(normalizedRoot) || normalized == normalizedRoot) {
            throw IOException("suppression hors du dossier des langues refusée")
        }
        if (Files.isDirectory(normalized, LinkOption.NOFOLLOW_LINKS)) {
            Files.newDirectoryStream(normalized).use { children ->
                for (child in children) {
                    deleteTree(child)
                }
            }
        }
        Files.deleteIfExists(normalized)
    }

    private fun safeMessage(exception: Exception): String {
        val message = exception.message
        return if (!message.isNullOrBlank()) message else exception.javaClass.simpleName
    }

    private fun string(obj: JsonObject, key: String, fallback: String): String = try {
        if (obj.has(key)) obj.get(key).asString else fallback
    } catch (ignored: Exception) {
        fallback
    }

    private fun normalizeVariant(variant: String?): String {
        if (variant == null) return "small"
        val normalized = variant.lowercase().trim { it <= ' ' }
        return if (normalized.matches(Regex("[a-z0-9_-]{2,16}"))) normalized else "small"
    }

    private fun packKey(id: String, variant: String?): String = "${id.lowercase()}:${normalizeVariant(variant)}"

    data class CatalogPack(
        val id: String,
        val language: String,
        val nativeName: String,
        val variant: String,
        val variantName: String,
        val version: String,
        val downloadUrl: URI,
        val archiveSize: Long,
        val sha256: String,
        val description: String,
        val hardware: String,
        val recommended: Boolean,
    ) {
        fun key(): String = packKey(id, variant)

        fun variantOrder(): Int = when (variant) {
            "small" -> 0
            "normal" -> 1
            else -> 2
        }
    }

    data class CatalogLanguage(val id: String, val language: String, val nativeName: String, val variants: List<CatalogPack>)

    data class TransferState(val message: String, val progress: Double, val busy: Boolean)

    data class ActivePack(val id: String, val root: Path, val model: Path, val dictionary: Path)
}
