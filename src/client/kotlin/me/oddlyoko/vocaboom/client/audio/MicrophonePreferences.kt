package me.oddlyoko.vocaboom.client.audio

import com.google.gson.Gson
import com.google.gson.JsonParser
import me.oddlyoko.vocaboom.Vocaboom
import me.oddlyoko.vocaboom.dictionary.ServerDictionary
import me.oddlyoko.vocaboom.util.writeStringAtomically
import net.fabricmc.loader.api.FabricLoader
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

internal object MicrophonePreferences {
    private var noMicrophone = false
    private var inputGain = 2.0f
    private var inputDevice = AudioDeviceManager.DEFAULT_DEVICE
    private var outputDevice = AudioDeviceManager.DEFAULT_DEVICE
    private var managerKeyMigrated = false
    private var onboardingComplete = false
    private var primaryLanguage = "fr_fr"
    private var secondaryLanguage = ""
    private var file: Path? = null

    fun load() {
        val path = FabricLoader.getInstance().configDir.resolve(Vocaboom.MOD_ID).resolve("client-accessibility.json")
        file = path
        try {
            if (Files.isRegularFile(path)) {
                val root = JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8)).asJsonObject
                noMicrophone = root.has("no_microphone") && root.get("no_microphone").asBoolean
                if (root.has("input_gain")) {
                    inputGain = root.get("input_gain").asFloat.coerceIn(0.5f, 4.0f)
                }

                if (root.has("input_device")) {
                    inputDevice = root.get("input_device").asString
                }

                if (root.has("output_device")) {
                    outputDevice = root.get("output_device").asString
                }

                managerKeyMigrated = root.has("manager_key_migrated") && root.get("manager_key_migrated").asBoolean
                onboardingComplete = root.has("onboarding_complete") && root.get("onboarding_complete").asBoolean
                if (root.has("primary_language")) {
                    primaryLanguage = languageId(root.get("primary_language").asString)
                }

                if (root.has("secondary_language")) {
                    secondaryLanguage = languageId(root.get("secondary_language").asString)
                }

                if (primaryLanguage == secondaryLanguage) {
                    secondaryLanguage = ""
                }
            }
        } catch (ignored: Exception) {
            noMicrophone = false
        }
    }

    fun noMicrophone(): Boolean = noMicrophone

    fun setNoMicrophone(value: Boolean) {
        noMicrophone = value
        save()
    }

    fun inputGain(): Float = inputGain

    fun setInputGain(value: Float) {
        inputGain = (Math.round(value * 4.0f).toFloat() / 4.0f).coerceIn(0.5f, 4.0f)
        save()
    }

    fun inputDevice(): String = AudioDeviceManager.selectedInputDevice(inputDevice)

    fun outputDevice(): String = AudioDeviceManager.selectedOutputDevice(outputDevice)

    fun setInputDevice(value: String?) {
        inputDevice = if (value.isNullOrBlank()) AudioDeviceManager.DEFAULT_DEVICE else value
        save()
        AudioDeviceManager.syncSimpleVoiceChatInput(inputDevice)
    }

    fun setOutputDevice(value: String?) {
        outputDevice = if (value.isNullOrBlank()) AudioDeviceManager.DEFAULT_DEVICE else value
        save()
        AudioDeviceManager.syncSimpleVoiceChatOutput(outputDevice)
    }

    fun managerKeyMigrated(): Boolean = managerKeyMigrated

    fun markManagerKeyMigrated() {
        managerKeyMigrated = true
        save()
    }

    fun onboardingComplete(): Boolean = onboardingComplete

    fun setOnboardingComplete(value: Boolean) {
        onboardingComplete = value
        save()
    }

    fun primaryLanguage(): String = primaryLanguage

    fun secondaryLanguage(): String = secondaryLanguage

    fun setPrimaryLanguage(value: String?) {
        val selected = languageId(value)
        if (selected.isBlank()) {
            return
        }
        primaryLanguage = selected
        if (primaryLanguage == secondaryLanguage) {
            secondaryLanguage = ""
        }
        save()
    }

    fun setSecondaryLanguage(value: String?) {
        val selected = languageId(value)
        secondaryLanguage = if (selected == primaryLanguage) "" else selected
        save()
    }

    private fun save() {
        val file = file ?: return
        try {
            Files.createDirectories(file.parent)
            file.writeStringAtomically(
                "{\n" +
                    "  \"no_microphone\": $noMicrophone,\n" +
                    "  \"input_gain\": $inputGain,\n" +
                    "  \"input_device\": ${quote(inputDevice)},\n" +
                    "  \"output_device\": ${quote(outputDevice)},\n" +
                    "  \"manager_key_migrated\": $managerKeyMigrated,\n" +
                    "  \"onboarding_complete\": $onboardingComplete,\n" +
                    "  \"primary_language\": ${quote(primaryLanguage)},\n" +
                    "  \"secondary_language\": ${quote(secondaryLanguage)}\n" +
                    "}\n",
            )
        } catch (exception: Exception) {
            Vocaboom.LOGGER.warn("Impossible d'enregistrer {}", file, exception)
        }
    }

    private fun quote(value: String?): String = Gson().toJson(value ?: "")

    private fun languageId(value: String?): String {
        if (value == null) {
            return ""
        }
        val normalized = value.lowercase().trim { it <= ' ' }
        return if (normalized.matches(ServerDictionary.LANGUAGE_ID)) normalized else ""
    }
}
