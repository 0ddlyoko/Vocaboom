package me.oddlyoko.vocaboom.client.screen

import com.mojang.blaze3d.platform.InputConstants
import me.oddlyoko.vocaboom.client.VocaboomClient
import me.oddlyoko.vocaboom.client.audio.AudioDeviceManager
import me.oddlyoko.vocaboom.client.audio.AudioSetupProbe
import me.oddlyoko.vocaboom.client.audio.MicrophonePreferences
import me.oddlyoko.vocaboom.client.language.LanguagePackManager
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign

internal class LanguageSetupScreen(
    private val parent: Screen?,
    private val firstRun: Boolean,
) : Screen(Component.literal("Configuration de Vocaboom")) {
    private val probe = AudioSetupProbe()
    private var notice = ""
    private var noticeUntil = 0L
    private var expandedLanguage =
        if (MicrophonePreferences.primaryLanguage().isBlank()) "fr_fr" else MicrophonePreferences.primaryLanguage()
    private var languageScroll = 0

    override fun init() {
        if (firstRun) {
            probe.start()
        }
    }

    override fun isPauseScreen(): Boolean = false

    override fun extractBlurredBackground(context: GuiGraphicsExtractor) {}

    override fun extractRenderState(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        super.extractRenderState(context, mouseX, mouseY, delta)
        context.fill(0, 0, width, height, BG)
        context.fillGradient(0, 0, width, max(1, height / 2), -15395021, BG)
        val layout = layout()
        panel(context, layout.x, layout.y, layout.w, layout.h, -16052195, BORDER)
        context.text(font, if (firstRun) "BIENVENUE DANS VOCABOOM" else "LANGUES & INSTALLATION", layout.x + 14, layout.y + 13, WHITE)
        context.text(
            font,
            if (firstRun) "Configurez votre son et installez au moins une langue." else "Choisissez vos modèles vocaux · ils restent disponibles hors ligne.",
            layout.x + 14, layout.y + 29, MUTED,
        )
        context.text(
            font, trim(LanguagePackManager.catalogStatus(), layout.w / 2),
            layout.x + layout.w - font.width(trim(LanguagePackManager.catalogStatus(), layout.w / 2)) - 14, layout.y + 13, CYAN,
        )
        when {
            !firstRun -> drawLanguages(context, layout.x + 10, layout.contentY, layout.w - 20, layout.contentH, mouseX, mouseY)
            layout.wide -> {
                drawAudio(context, layout.audioX, layout.contentY, layout.columnW, layout.contentH, mouseX, mouseY)
                drawLanguages(context, layout.languageX, layout.contentY, layout.columnW, layout.contentH, mouseX, mouseY)
            }
            else -> {
                val audioH = max(126, layout.contentH * 45 / 100)
                drawAudio(context, layout.audioX, layout.contentY, layout.columnW, audioH, mouseX, mouseY)
                drawLanguages(context, layout.languageX, layout.contentY + audioH + 5, layout.columnW, layout.contentH - audioH - 5, mouseX, mouseY)
            }
        }
        val buttonY = layout.y + layout.h - 31
        val finishW = min(190, max(110, layout.w / 4))
        button(
            context, layout.x + layout.w - finishW - 10, buttonY, finishW, 22,
            if (firstRun) "TERMINER LA CONFIGURATION" else "ENREGISTRER ET FERMER", mouseX, mouseY, GREEN, true,
        )
        if (firstRun) {
            val noMic = if (MicrophonePreferences.noMicrophone()) "Mode sans microphone activé" else "Je n'ai pas de microphone"
            context.text(font, noMic, layout.x + 12, buttonY + 7, if (MicrophonePreferences.noMicrophone()) GREEN else -10523776)
        }
        if (notice.isNotBlank() && System.currentTimeMillis() < noticeUntil) {
            val nw = min(layout.w - 20, font.width(notice) + 20)
            panel(context, layout.x + (layout.w - nw) / 2, buttonY - 25, nw, 20, -14668992, PURPLE)
            context.centeredText(font, trim(notice, nw - 10), layout.x + layout.w / 2, buttonY - 19, WHITE)
        }
    }

    private fun drawAudio(context: GuiGraphicsExtractor, x: Int, y: Int, w: Int, h: Int, mouseX: Int, mouseY: Int) {
        panel(context, x, y, w, h, PANEL, BORDER)
        context.text(font, "1 · SON", x + 10, y + 9, PURPLE)
        context.text(font, trim(probe.status(), w - 64), x + 52, y + 9, WHITE)
        val meterY = y + 27
        context.fill(x + 10, meterY, x + w - 10, meterY + 7, -14273717)
        val fill = Math.round((w - 20).toFloat() * probe.level())
        context.fillGradient(x + 10, meterY, x + 10 + fill, meterY + 7, PURPLE, if (probe.level() > 0.82f) RED else CYAN)
        if (h < 120) {
            return
        }
        val selectorY = y + 42
        selector(context, "ENTRÉE", MicrophonePreferences.inputDevice(), x + 10, selectorY, w - 20, mouseX, mouseY, PURPLE)
        selector(context, "SORTIE", MicrophonePreferences.outputDevice(), x + 10, selectorY + 24, w - 20, mouseX, mouseY, CYAN)
        val controlsY = selectorY + 50
        val half = (w - 25) / 2
        button(context, x + 10, controlsY, half, 22, "ÉCOUTER LE MICRO", mouseX, mouseY, PURPLE, true)
        button(context, x + 15 + half, controlsY, w - 25 - half, 22, "TEST HAUT-PARLEUR", mouseX, mouseY, CYAN, true)
        if (h >= 153) {
            context.text(font, "GAIN  %.2f×".format(Locale.FRENCH, MicrophonePreferences.inputGain()), x + 10, controlsY + 33, MUTED)
            button(context, x + w - 54, controlsY + 27, 20, 20, "−", mouseX, mouseY, PURPLE, true)
            button(context, x + w - 30, controlsY + 27, 20, 20, "+", mouseX, mouseY, CYAN, true)
        }
    }

    private fun drawLanguages(context: GuiGraphicsExtractor, x: Int, y: Int, w: Int, h: Int, mouseX: Int, mouseY: Int) {
        panel(context, x, y, w, h, PANEL, BORDER)
        context.text(font, if (firstRun) "2 · LANGUES" else "LANGUES DISPONIBLES", x + 10, y + 9, CYAN)
        context.text(font, trim("SMALL ≈300 Mo RAM · NORMAL jusqu’à 16 Go RAM", w - 96), x + 82, y + 9, MUTED)
        val languages = LanguagePackManager.catalogLanguages()
        val top = y + 29
        val bottom = y + h - 7
        val total = languageContentHeight(languages)
        languageScroll = max(0, min(languageScroll, max(0, total - max(1, bottom - top))))
        var rowY = top - languageScroll
        context.enableScissor(x + 2, top, x + w - 2, bottom)
        for (language in languages) {
            drawLanguageHeader(context, language, x + 8, rowY, w - 16, mouseX, mouseY)
            rowY += 34
            if (language.id == expandedLanguage) {
                for (pack in language.variants) {
                    drawVariant(context, pack, x + 14, rowY, w - 28, 72, mouseX, mouseY)
                    rowY += 76
                }
            }
        }
        context.disableScissor()
    }

    private fun drawLanguageHeader(
        context: GuiGraphicsExtractor,
        language: LanguagePackManager.CatalogLanguage,
        x: Int,
        y: Int,
        w: Int,
        mouseX: Int,
        mouseY: Int,
    ) {
        val expanded = language.id == expandedLanguage
        val installed = LanguagePackManager.isInstalled(language.id)
        val primary = language.id == MicrophonePreferences.primaryLanguage() && installed
        val secondary = language.id == MicrophonePreferences.secondaryLanguage() && installed
        val accent = if (primary) GREEN else if (secondary) CYAN else PURPLE
        val hover = inside(mouseX.toDouble(), mouseY.toDouble(), x, y, w, 30)
        panel(context, x, y, w, 30, if (hover) PANEL_HOVER else -15985630, if (expanded) accent else BORDER)
        context.text(font, if (expanded) "▼" else "▶", x + 8, y + 11, accent)
        context.text(font, language.nativeName, x + 23, y + 7, WHITE)
        val installedVariant = if (installed) " · ${LanguagePackManager.installedVariant(language.id).uppercase()}" else ""
        val detail = "${language.id.uppercase()} · ${language.variants.size} choix$installedVariant"
        context.text(font, trim(detail, w / 2), x + 23, y + 18, MUTED)
        val badge = when {
            primary -> "PRINCIPALE"
            secondary -> "SECONDAIRE"
            installed -> "INSTALLÉE"
            else -> "NON INSTALLÉE"
        }
        context.text(font, badge, x + w - font.width(badge) - 8, y + 11, if (installed) accent else MUTED)
    }

    private fun drawVariant(
        context: GuiGraphicsExtractor,
        pack: LanguagePackManager.CatalogPack,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        mouseX: Int,
        mouseY: Int,
    ) {
        val installed = LanguagePackManager.isInstalled(pack.id, pack.variant)
        val anotherVariant = LanguagePackManager.isInstalled(pack.id) && !installed
        val outdated = LanguagePackManager.hasUpdate(pack)
        val primary = pack.id == MicrophonePreferences.primaryLanguage() && installed
        val secondary = pack.id == MicrophonePreferences.secondaryLanguage() && installed
        val state = LanguagePackManager.state(pack.id, pack.variant)
        val accent = if (pack.variant == "small") CYAN else PURPLE
        val hover = inside(mouseX.toDouble(), mouseY.toDouble(), x, y, w, h)
        panel(context, x, y, w, h, if (hover) PANEL_HOVER else -16117475, if (installed) (if (primary) GREEN else accent) else BORDER)
        val title = pack.variantName.uppercase() + if (pack.recommended) " · RECOMMANDÉ" else " · HAUTE PRÉCISION"
        context.text(font, title, x + 9, y + 7, if (installed) GREEN else accent)
        val size = if (pack.archiveSize >= 1073741824L) {
            "%.1f Go".format(Locale.FRENCH, pack.archiveSize.toDouble() / 1073741824.0)
        } else {
            "${Math.round(pack.archiveSize.toDouble() / 1048576.0)} Mo"
        }
        val badge = when {
            outdated -> "MISE À JOUR ${pack.version}"
            installed -> "INSTALLÉ"
            anotherVariant -> "REMPLACE ${LanguagePackManager.installedVariant(pack.id).uppercase()}"
            else -> size
        }
        val badgeText = trim(badge, w / 3)
        context.text(font, badgeText, x + w - font.width(badgeText) - 8, y + 7, if (outdated) accent else if (installed) GREEN else MUTED)
        context.text(font, trim(pack.description, w - 18), x + 9, y + 20, WHITE)
        context.text(font, trim("${pack.hardware} · téléchargement $size", w - 18), x + 9, y + 33, MUTED)
        if (state.busy) {
            val barY = y + h - 9
            context.fill(x + 9, barY, x + w - 9, barY + 4, -14011061)
            context.fillGradient(x + 9, barY, x + 9 + ((w - 18).toDouble() * state.progress).toInt(), barY + 4, PURPLE, CYAN)
            context.text(font, trim(state.message, w - 18), x + 9, y + h - 21, WHITE)
            return
        }
        val by = y + h - 21
        if (!installed || outdated) {
            val action = when {
                outdated -> "METTRE À JOUR VERS ${pack.version}"
                anotherVariant -> "REMPLACER PAR ${pack.variantName.uppercase()}"
                else -> "TÉLÉCHARGER ${pack.variantName.uppercase()}"
            }
            button(context, x + 9, by, w - 18, 16, action, mouseX, mouseY, accent, true)
        } else {
            val half = (w - 23) / 2
            button(context, x + 9, by, half, 16, if (primary) "PRINCIPALE" else "CHOISIR PRINCIPALE", mouseX, mouseY, GREEN, !primary)
            val secondaryLabel = when {
                primary -> "ACTIVE"
                secondary -> "RETIRER SECONDAIRE"
                else -> "AJOUTER SECONDAIRE"
            }
            button(context, x + 14 + half, by, w - 23 - half, 16, secondaryLabel, mouseX, mouseY, CYAN, !primary)
        }
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) {
            return super.mouseClicked(event, doubleClick)
        }
        val mouseX = event.x()
        val mouseY = event.y()
        val layout = layout()
        val buttonY = layout.y + layout.h - 31
        val finishW = min(190, max(110, layout.w / 4))
        if (inside(mouseX, mouseY, layout.x + layout.w - finishW - 10, buttonY, finishW, 22)) {
            finish()
            return true
        }
        val noMicWidth = font.width(if (MicrophonePreferences.noMicrophone()) "Mode sans microphone activé" else "Je n'ai pas de microphone") + 8
        if (firstRun && inside(mouseX, mouseY, layout.x + 8, buttonY, noMicWidth, 22)) {
            MicrophonePreferences.setNoMicrophone(!MicrophonePreferences.noMicrophone())
            notice(if (MicrophonePreferences.noMicrophone()) "Mode sans microphone activé" else "Microphone réactivé")
            return true
        }
        if (!firstRun) {
            return handleLanguageClick(layout.x + 10, layout.contentY, layout.w - 20, layout.contentH, mouseX, mouseY) ||
                super.mouseClicked(event, doubleClick)
        }
        val audioX = layout.audioX
        val audioY = layout.contentY
        val audioH = if (layout.wide) layout.contentH else max(126, layout.contentH * 45 / 100)
        if (handleAudioClick(audioX, audioY, layout.columnW, audioH, mouseX, mouseY)) {
            return true
        }
        val languageY = if (layout.wide) layout.contentY else layout.contentY + audioH + 5
        val languageH = if (layout.wide) layout.contentH else layout.contentH - audioH - 5
        return handleLanguageClick(layout.languageX, languageY, layout.columnW, languageH, mouseX, mouseY) ||
            super.mouseClicked(event, doubleClick)
    }

    private fun handleAudioClick(x: Int, y: Int, w: Int, h: Int, mouseX: Double, mouseY: Double): Boolean {
        if (h < 120) {
            return false
        }
        val selectorY = y + 42
        val labelW = 52
        val bx = x + 10 + labelW
        val bw = w - 20 - labelW
        if (inside(mouseX, mouseY, bx, selectorY, bw, 20)) {
            val selected = cycle(AudioDeviceManager.inputDevices(), MicrophonePreferences.inputDevice(), if (mouseX < bx + bw / 2.0) -1 else 1)
            MicrophonePreferences.setInputDevice(selected)
            probe.restart()
            notice("Entrée · $selected")
            return true
        }
        if (inside(mouseX, mouseY, bx, selectorY + 24, bw, 20)) {
            val selected = cycle(AudioDeviceManager.outputDevices(), MicrophonePreferences.outputDevice(), if (mouseX < bx + bw / 2.0) -1 else 1)
            MicrophonePreferences.setOutputDevice(selected)
            notice("Sortie · $selected")
            return true
        }
        val controlsY = selectorY + 50
        val half = (w - 25) / 2
        when {
            inside(mouseX, mouseY, x + 10, controlsY, half, 22) -> probe.playRecent()
            inside(mouseX, mouseY, x + 15 + half, controlsY, w - 25 - half, 22) -> probe.playTone()
            h >= 153 && inside(mouseX, mouseY, x + w - 54, controlsY + 27, 20, 20) ->
                MicrophonePreferences.setInputGain(MicrophonePreferences.inputGain() - 0.25f)
            h >= 153 && inside(mouseX, mouseY, x + w - 30, controlsY + 27, 20, 20) ->
                MicrophonePreferences.setInputGain(MicrophonePreferences.inputGain() + 0.25f)
            else -> return false
        }
        return true
    }

    private fun handleLanguageClick(x: Int, y: Int, w: Int, h: Int, mouseX: Double, mouseY: Double): Boolean {
        val languages = LanguagePackManager.catalogLanguages()
        val top = y + 29
        val bottom = y + h - 7
        if (mouseY < top.toDouble() || mouseY >= bottom.toDouble()) {
            return false
        }
        var rowY = top - languageScroll
        for (language in languages) {
            val rx = x + 8
            val rw = w - 16
            if (inside(mouseX, mouseY, rx, rowY, rw, 30)) {
                expandedLanguage = if (language.id == expandedLanguage) "" else language.id
                languageScroll = max(0, min(languageScroll, max(0, languageContentHeight(languages) - max(1, bottom - top))))
                return true
            }
            rowY += 34
            if (language.id == expandedLanguage) {
                for (pack in language.variants) {
                    val variantX = x + 14
                    val variantW = w - 28
                    if (inside(mouseX, mouseY, variantX, rowY, variantW, 72)) {
                        return handleVariantClick(pack, variantX, rowY, variantW, mouseX, mouseY)
                    }
                    rowY += 76
                }
            }
        }
        return false
    }

    private fun handleVariantClick(
        pack: LanguagePackManager.CatalogPack,
        x: Int,
        y: Int,
        w: Int,
        mouseX: Double,
        mouseY: Double,
    ): Boolean {
        val state = LanguagePackManager.state(pack.id, pack.variant)
        if (state.busy) {
            return true
        }
        val installed = LanguagePackManager.isInstalled(pack.id, pack.variant)
        val buttonY = y + 51
        if (!installed || LanguagePackManager.hasUpdate(pack)) {
            if (inside(mouseX, mouseY, x + 9, buttonY, w - 18, 16)) {
                notice("Téléchargement de ${pack.nativeName} · ${pack.variantName}")
                LanguagePackManager.install(pack.id, pack.variant) {
                    minecraft.execute {
                        if (LanguagePackManager.isInstalled(pack.id, pack.variant) && LanguagePackManager.activePacks().isEmpty()) {
                            MicrophonePreferences.setPrimaryLanguage(pack.id)
                        }
                        VocaboomClient.reloadLanguageConfiguration()
                    }
                }
            }
            return true
        }
        val half = (w - 23) / 2
        if (inside(mouseX, mouseY, x + 9, buttonY, half, 16)) {
            VocaboomClient.setPrimaryLanguage(pack.id)
            notice("${pack.nativeName} · ${pack.variantName} est la langue principale")
        } else if (inside(mouseX, mouseY, x + 14 + half, buttonY, w - 23 - half, 16) && pack.id != MicrophonePreferences.primaryLanguage()) {
            VocaboomClient.setSecondaryLanguage(if (pack.id == MicrophonePreferences.secondaryLanguage()) "" else pack.id)
            notice(if (pack.id == MicrophonePreferences.secondaryLanguage()) "${pack.nativeName} ajoutée en secondaire" else "Langue secondaire retirée")
        }
        return true
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, horizontalAmount: Double, verticalAmount: Double): Boolean {
        val layout = layout()
        if (!firstRun) {
            val languageX = layout.x + 10
            val languageY = layout.contentY
            val languageW = layout.w - 20
            val languageH = layout.contentH
            if (inside(mouseX, mouseY, languageX, languageY, languageW, languageH)) {
                val viewport = max(1, languageH - 36)
                val maxScroll = max(0, languageContentHeight(LanguagePackManager.catalogLanguages()) - viewport)
                languageScroll = max(0, min(maxScroll, languageScroll - sign(verticalAmount).toInt() * 28))
                return true
            }
            return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount)
        }
        val audioH = if (layout.wide) layout.contentH else max(126, layout.contentH * 45 / 100)
        val languageY = if (layout.wide) layout.contentY else layout.contentY + audioH + 5
        val languageH = if (layout.wide) layout.contentH else layout.contentH - audioH - 5
        if (inside(mouseX, mouseY, layout.languageX, languageY, layout.columnW, languageH)) {
            val viewport = max(1, languageH - 36)
            val maxScroll = max(0, languageContentHeight(LanguagePackManager.catalogLanguages()) - viewport)
            languageScroll = max(0, min(maxScroll, languageScroll - sign(verticalAmount).toInt() * 28))
            return true
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount)
    }

    private fun languageContentHeight(languages: List<LanguagePackManager.CatalogLanguage>): Int {
        var height = 0
        for (language in languages) {
            height += 34
            if (language.id == expandedLanguage) {
                height += language.variants.size * 76
            }
        }
        return max(1, height)
    }

    private fun finish() {
        if (LanguagePackManager.activePacks().isEmpty() && !MicrophonePreferences.noMicrophone()) {
            notice("Installez puis activez au moins une langue")
            return
        }
        MicrophonePreferences.setOnboardingComplete(true)
        VocaboomClient.reloadLanguageConfiguration()
        onClose()
    }

    override fun onClose() {
        probe.close()
        minecraft.gui.setScreen(parent)
    }

    override fun removed() {
        probe.close()
        super.removed()
    }

    private fun layout(): Layout {
        val margin = if (width >= 700 && height >= 430) 12 else 4
        val w = min(max(240, min(1060, width - margin * 2)), width)
        val h = min(max(220, min(620, height - margin * 2)), height)
        val x = (width - w) / 2
        val y = (height - h) / 2
        val wide = w >= 680 && h >= 310
        val contentY = y + 50
        val contentH = h - 88
        val gap = 6
        val columnW = if (wide) (w - 28 - gap) / 2 else w - 20
        val audioX = x + 10
        val languageX = if (wide) audioX + columnW + gap else audioX
        return Layout(x, y, w, h, wide, audioX, languageX, contentY, columnW, contentH)
    }

    private fun selector(
        context: GuiGraphicsExtractor,
        label: String,
        value: String,
        x: Int,
        y: Int,
        w: Int,
        mouseX: Int,
        mouseY: Int,
        accent: Int,
    ) {
        val labelW = 52
        context.text(font, label, x, y + 6, MUTED)
        button(context, x + labelW, y, w - labelW, 20, "‹  ${trim(value, w - labelW - 40)}  ›", mouseX, mouseY, accent, true)
    }

    private fun button(
        context: GuiGraphicsExtractor,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        label: String,
        mouseX: Int,
        mouseY: Int,
        accent: Int,
        enabled: Boolean,
    ) {
        val hover = enabled && inside(mouseX.toDouble(), mouseY.toDouble(), x, y, w, h)
        panel(context, x, y, w, h, if (hover) PANEL_HOVER else -15656406, if (enabled) (if (hover) accent else BORDER) else -14341062)
        context.centeredText(
            font, trim(label, w - 8), x + w / 2, y + max(5, (h - 8) / 2),
            if (enabled) (if (hover) accent else WHITE) else MUTED,
        )
    }

    private fun cycle(values: List<String>, current: String, direction: Int): String {
        if (values.isEmpty()) {
            return "Système par défaut"
        }
        val index = max(0, values.indexOf(current))
        return values[Math.floorMod(index + direction, values.size)]
    }

    private fun notice(message: String) {
        notice = message
        noticeUntil = System.currentTimeMillis() + 3200L
    }

    private fun trim(value: String, maxWidth: Int): String = when {
        maxWidth <= 8 -> ""
        font.width(value) <= maxWidth -> value
        else -> "${font.plainSubstrByWidth(value, max(1, maxWidth - 8))}…"
    }

    private data class Layout(
        val x: Int,
        val y: Int,
        val w: Int,
        val h: Int,
        val wide: Boolean,
        val audioX: Int,
        val languageX: Int,
        val contentY: Int,
        val columnW: Int,
        val contentH: Int,
    )

    companion object {
        private const val BG = -16315886
        private const val PANEL = -15722457
        private const val PANEL_HOVER = -15260614
        private const val BORDER = -13943976
        private const val PURPLE = -5666305
        private const val CYAN = -12001580
        private const val GREEN = -10557284
        private const val RED = -37758
        private const val WHITE = -1051393
        private const val MUTED = -7759693

        private fun inside(mx: Double, my: Double, x: Int, y: Int, w: Int, h: Int): Boolean =
            mx >= x.toDouble() && mx < (x + w).toDouble() && my >= y.toDouble() && my < (y + h).toDouble()

        private fun panel(context: GuiGraphicsExtractor, x: Int, y: Int, w: Int, h: Int, fill: Int, border: Int) {
            if (w > 1 && h > 1) {
                context.fill(x, y, x + w, y + h, border)
                context.fill(x + 1, y + 1, x + w - 1, y + h - 1, fill)
            }
        }
    }
}
