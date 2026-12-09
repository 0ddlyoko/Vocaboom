package me.oddlyoko.vocaboom.client.screen

import me.oddlyoko.vocaboom.client.ManagerClientState
import me.oddlyoko.vocaboom.client.VocaboomClient
import me.oddlyoko.vocaboom.client.audio.MicrophonePreferences
import me.oddlyoko.vocaboom.client.hud.HudPreferences
import me.oddlyoko.vocaboom.client.language.LanguageItemMatcher
import me.oddlyoko.vocaboom.client.language.LanguagePackManager
import me.oddlyoko.vocaboom.network.DictionaryUpdatePayload
import me.oddlyoko.vocaboom.network.ManagerSettingsPayload
import me.oddlyoko.vocaboom.network.TeamActionPayload
import me.oddlyoko.vocaboom.network.TeamChatPayload
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign

class VoiceManagerScreen : Screen(Component.literal("Gestionnaire Vocaboom")) {
    private var dictionaryEntries: List<Array<String>> = buildDictionaryEntries()
    private var tab = Tab.DASHBOARD
    private var localFlags = ManagerClientState.settings().flags
    private var radiusField: EditBox? = null
    private var spawnField: EditBox? = null
    private var chunkField: EditBox? = null
    private var searchField: EditBox? = null
    private var aliasField: EditBox? = null
    private var targetField: EditBox? = null
    private var teamField: EditBox? = null
    private var teamChatField: EditBox? = null
    private var selectedOnlinePlayer = 0
    private var dictionaryScroll = 0
    private var teamScroll = 0
    private var notice = ""
    private var noticeUntil = 0L
    private var showAccessibility = false
    private var showDictionaryEditor = false
    private var dictionaryOriginalAlias = ""
    private var dictionaryEditAlias = ""
    private var dictionaryEditTarget = "minecraft:stone"
    private var dictionaryEditType = "block"
    private var dictionaryOriginalLanguage = "all"
    private var dictionaryEditLanguage = MicrophonePreferences.primaryLanguage()

    override fun isPauseScreen(): Boolean = false

    override fun init() {
        dictionaryEntries = buildDictionaryEntries()
        val l = layout()
        when (tab) {
            Tab.RULES -> {
                val panelX = l.contentX + 6
                val panelW = l.contentW - 12
                val columnW = panelW / 3
                val fieldW = min(if (compact()) 44 else 58, columnW - 12)
                val fieldY = l.contentY + (if (compact()) 28 else 32)
                radiusField = numberField(panelX + (columnW - fieldW) / 2, fieldY, fieldW, ManagerClientState.settings().entityRadius.toString(), 3, "32")
                    .apply { setEditable(ManagerClientState.canManage()) }
                spawnField = numberField(panelX + columnW + (columnW - fieldW) / 2, fieldY, fieldW, ManagerClientState.settings().hostileSpawnCount.toString(), 2, "5")
                    .apply { setEditable(ManagerClientState.canManage()) }
                chunkField = numberField(panelX + columnW * 2 + (columnW - fieldW) / 2, fieldY, fieldW, ManagerClientState.settings().chunkRadius.toString(), 1, "2")
                    .apply { setEditable(ManagerClientState.canManage()) }
            }

            Tab.DICTIONARY -> {
                val searchW = min(360, l.contentW - (if (ManagerClientState.canManage()) 112 else 12))
                searchField = addRenderableWidget(
                    EditBox(font, l.contentX + 6, l.contentY + 5, searchW, if (compact()) 18 else 22, Component.literal("Rechercher")).apply {
                        setHint(Component.literal("Rechercher un bloc, objet, ID…"))
                        setResponder { dictionaryScroll = 0 }
                    }
                )
                if (showDictionaryEditor && ManagerClientState.canManage()) {
                    val editor = dictionaryEditorLayout(l)
                    aliasField = addRenderableWidget(
                        EditBox(font, editor.x + 12, editor.y + 31, editor.w - 24, 20, Component.literal("Mot ou expression")).apply {
                            setHint(Component.literal("Ex. roche brillante"))
                            setMaxLength(64)
                            value = dictionaryEditAlias
                        }
                    )
                    targetField = addRenderableWidget(
                        EditBox(font, editor.x + 12, editor.y + 68, editor.w - 24, 20, Component.literal("ID Minecraft")).apply {
                            setHint(Component.literal("minecraft:stone"))
                            setMaxLength(80)
                            value = dictionaryEditTarget
                        }
                    )
                }
            }

            Tab.TEAMS -> {
                val teams = teamLayout(l)
                if (ManagerClientState.canManage() && ManagerClientState.invite() == null) {
                    teamField = addRenderableWidget(
                        EditBox(font, teams.x, teams.fieldY, teams.fieldW, 20, Component.literal("Équipe")).apply {
                            setHint(Component.literal("Nom de l'équipe"))
                            setMaxLength(16)
                            if (ManagerClientState.viewerTeam().isNotBlank()) {
                                value = ManagerClientState.viewerTeam()
                            }
                        }
                    )
                }

                selectedOnlinePlayer = min(selectedOnlinePlayer, max(0, ManagerClientState.onlinePlayers().size - 1))
            }

            Tab.TEAM_CHAT -> {
                val x = l.contentX + 6
                val y = l.contentY + l.contentH - 27
                val w = max(80, l.contentW - 104)
                teamChatField = addRenderableWidget(
                    EditBox(font, x, y, w, 22, Component.literal("Message d'équipe")).apply {
                        setHint(Component.literal("Écrire uniquement à votre équipe…"))
                        setMaxLength(240)
                    }
                )
            }

            else -> {}
        }
    }

    private fun numberField(x: Int, y: Int, w: Int, value: String, max: Int, placeholder: String): EditBox {
        val field = EditBox(font, x, y, w, if (compact()) 18 else 21, Component.literal(placeholder))
        field.value = value
        field.setMaxLength(max)
        field.setFilter { text -> text.isEmpty() || text.matches(Regex("\\d+")) }
        field.setHint(Component.literal(placeholder))
        addRenderableWidget(field)
        return field
    }

    override fun render(context: GuiGraphics, mouseX: Int, mouseY: Int, delta: Float) {
        super.render(context, mouseX, mouseY, delta)
        val l = layout()
        context.fill(0, 0, width, height, BG)
        context.fillGradient(0, 0, width, max(1, height / 3), 0xFF12142B.toInt(), BG)
        panel(context, l.x, l.y, l.w, l.h, 0xFF0A0E19.toInt(), BORDER)
        if (compact()) {
            drawCompactChrome(context, l, mouseX, mouseY)
        } else {
            drawWideChrome(context, l, mouseX, mouseY)
        }

        when (tab) {
            Tab.DASHBOARD -> drawDashboard(context, l, mouseX, mouseY)
            Tab.AUDIO -> drawAudioLab(context, l, mouseX, mouseY)
            Tab.HUD -> drawHud(context, l, mouseX, mouseY)
            Tab.RULES -> drawRules(context, l, mouseX, mouseY)
            Tab.DICTIONARY -> drawDictionary(context, l, mouseX, mouseY)
            Tab.TEAMS -> drawTeams(context, l, mouseX, mouseY)
            Tab.TEAM_CHAT -> drawTeamChat(context, l, mouseX, mouseY)
            Tab.HISTORY -> drawHistory(context, l)
        }

        if (notice.isNotEmpty() && System.currentTimeMillis() < noticeUntil) {
            val nw = min(l.contentW - 12, font.width(notice) + 20)
            val nx = l.right() - nw - 8
            val ny = l.bottom() - (if (compact()) 24 else 34)
            panel(context, nx, ny, nw, 20, 0xFF222D43.toInt(), PURPLE)
            context.drawCenteredString(font, trim(notice, nw - 10), nx + nw / 2, ny + 6, WHITE)
        }

        renderInteractiveFields(context, mouseX, mouseY, delta)
    }

    override fun renderBlurredBackground(delta: Float) {}

    private fun renderInteractiveFields(context: GuiGraphics, mouseX: Int, mouseY: Int, delta: Float) {
        when {
            tab == Tab.RULES -> {
                radiusField?.render(context, mouseX, mouseY, delta)
                spawnField?.render(context, mouseX, mouseY, delta)
                chunkField?.render(context, mouseX, mouseY, delta)
            }

            tab == Tab.DICTIONARY && searchField != null -> {
                if (showDictionaryEditor) {
                    aliasField?.render(context, mouseX, mouseY, delta)
                    targetField?.render(context, mouseX, mouseY, delta)
                } else {
                    searchField?.render(context, mouseX, mouseY, delta)
                }
            }

            tab == Tab.TEAMS -> {
                if (ManagerClientState.invite() == null) {
                    teamField?.render(context, mouseX, mouseY, delta)
                }
            }

            tab == Tab.TEAM_CHAT -> teamChatField?.render(context, mouseX, mouseY, delta)
        }
    }

    private fun drawWideChrome(context: GuiGraphics, l: Layout, mouseX: Int, mouseY: Int) {
        context.fill(l.x + 1, l.y + 1, l.x + l.sideW, l.bottom() - 1, 0xFF0D1321.toInt())
        context.fillGradient(l.x + l.sideW, l.y + 1, l.x + l.sideW + 3, l.bottom() - 1, PURPLE, CYAN)
        panel(context, l.x + 16, l.y + 17, 38, 38, 0xFF241F42.toInt(), PURPLE)
        context.drawCenteredString(font, "VB", l.x + 35, l.y + 31, 0xFFDED3FF.toInt())
        context.drawString(font, "VOCA", l.x + 64, l.y + 22, WHITE)
        context.drawString(font, "BOOM", l.x + 64, l.y + 38, PURPLE)
        val navY = l.y + 76

        for ((i, value) in Tab.entries.withIndex()) {
            val y = navY + i * 38
            val selected = tab == value
            val hover = inside(mouseX.toDouble(), mouseY.toDouble(), l.x + 12, y, l.sideW - 25, 29)
            if (selected || hover) {
                panel(context, l.x + 12, y, l.sideW - 25, 29, if (selected) 0xFF211D3C.toInt() else SURFACE, if (selected) PURPLE else BORDER)
            }

            context.drawString(font, value.shortLabel, l.x + 23, y + 10, if (selected) PURPLE else MUTED)
            context.drawString(font, value.label, l.x + 44, y + 10, if (selected) WHITE else MUTED)
        }

        context.drawString(font, tab.title, l.contentX + 9, l.y + 20, WHITE)
        context.drawString(font, tab.subtitle, l.contentX + 9, l.y + 38, MUTED)
        drawMicBadge(context, l.right() - 98, l.y + 21, 88)
        context.drawString(font, "Échap > VOCABOOM · V : voice chat · B : analyse", l.x + 16, l.bottom() - 24, 0xFF59657D.toInt())
    }

    private fun drawCompactChrome(context: GuiGraphics, l: Layout, mouseX: Int, mouseY: Int) {
        context.fill(l.x + 1, l.y + 1, l.right() - 1, l.y + l.headerH, 0xFF0D1321.toInt())
        panel(context, l.x + 6, l.y + 6, 27, 24, 0xFF241F42.toInt(), PURPLE)
        context.drawCenteredString(font, "VB", l.x + 19, l.y + 13, 0xFFDED3FF.toInt())
        context.drawString(font, trim(tab.title, max(60, l.w - 150)), l.x + 40, l.y + 12, WHITE)
        drawMicBadge(context, l.right() - 82, l.y + 7, 74)
        val navY = l.y + l.headerH
        val tabW = max(1, (l.w - 2) / Tab.entries.size)

        for ((i, value) in Tab.entries.withIndex()) {
            val x = l.x + 1 + i * tabW
            val selected = tab == value
            val hover = inside(mouseX.toDouble(), mouseY.toDouble(), x, navY, tabW, l.navH)
            context.fill(x, navY, x + tabW, navY + l.navH, if (selected) 0xFF211D3C.toInt() else if (hover) SURFACE_2 else SURFACE)
            if (selected) {
                context.fill(x, navY + l.navH - 2, x + tabW, navY + l.navH, PURPLE)
            }

            context.drawCenteredString(font, value.compactLabel, x + tabW / 2, navY + max(5, (l.navH - 8) / 2), if (selected) WHITE else MUTED)
        }
    }

    private fun drawMicBadge(context: GuiGraphics, x: Int, y: Int, w: Int) {
        val exempt = VocaboomClient.hasNoMicrophoneExemption()
        val ready = VocaboomClient.isVoiceRunning()
        val active = ready && VocaboomClient.hasRecentMicrophoneAudio()
        val color = when {
            exempt -> MUTED
            active -> GREEN
            ready -> CYAN
            else -> RED
        }
        panel(context, x, y, w, 21, if (exempt) 0xFF202534.toInt() else if (ready) 0xFF102D2A.toInt() else 0xFF351924.toInt(), color)
        context.fill(x + 7, y + 7, x + 13, y + 13, color)
        val text = when {
            exempt -> "SANS MIC"
            active -> "MIC ACTIF"
            ready -> "MIC PRÊT"
            else -> "MIC OFF"
        }
        context.drawString(font, text, x + 18, y + 7, color)
    }

    private fun drawDashboard(context: GuiGraphics, l: Layout, mouseX: Int, mouseY: Int) {
        val x = l.contentX + 6
        val y = l.contentY + 5
        val w = l.contentW - 12
        val gap = if (compact()) 5 else 10
        val cardW = (w - gap) / 2
        val topH = max(50, min(if (compact()) 68 else 108, (l.contentH - gap) / 2))
        val micHover = inside(mouseX.toDouble(), mouseY.toDouble(), x, y, cardW, topH)
        panel(context, x, y, cardW, topH, if (micHover) SURFACE_2 else SURFACE, if (micHover) PURPLE else BORDER)
        label(context, "MICROPHONE", x + 10, y + 9, PURPLE)
        val exempt = VocaboomClient.hasNoMicrophoneExemption()
        val ready = VocaboomClient.isVoiceRunning()
        val active = ready && VocaboomClient.hasRecentMicrophoneAudio()
        val micText = when {
            exempt -> "Mode sans microphone"
            active -> "Audio détecté"
            ready -> "Microphone prêt"
            else -> "Écoute coupée"
        }
        val micColor = when {
            exempt -> MUTED
            active -> GREEN
            ready -> CYAN
            else -> RED
        }
        context.drawString(font, micText, x + 10, y + 25, micColor)
        if (topH >= 75) {
            context.drawString(font, trim(VocaboomClient.captureDescription(), cardW - 20), x + 10, y + 43, MUTED)
        }

        drawMiniMeter(context, x + 10, y + topH - 12, cardW - 20, VocaboomClient.inputLevel())
        val x2 = x + cardW + gap
        panel(context, x2, y, w - cardW - gap, topH, SURFACE, BORDER)
        label(context, "SERVEUR", x2 + 10, y + 9, CYAN)
        val settings = ManagerClientState.settings()
        val summary = "${settings.entityRadius} blocs passifs · 6 hostiles · +${settings.hostileSpawnCount} · rayon chunks ${settings.chunkRadius}"
        context.drawString(font, trim(summary, w - cardW - gap - 20), x2 + 10, y + 27, WHITE)
        if (topH >= 75) {
            context.drawString(font, "Réglages synchronisés", x2 + 10, y + 45, MUTED)
        }

        val by = y + topH + gap
        val bh = l.contentY + l.contentH - by - 5
        if (bh > 15) {
            panel(context, x, by, w, bh, SURFACE, BORDER)
            label(context, "EFFETS ACTIFS", x + 10, by + 8, WHITE)
            val names = arrayOf("Blocs", "Invent.", "Au sol", "Passifs", "Hostiles", "Pièges", "Tous")
            val flags = RULE_FLAGS
            val cellW = max(1, (w - 20) / names.size)

            for (i in names.indices) {
                val on = settings.enabled(flags[i])
                val cx = x + 10 + i * cellW
                context.fill(cx, by + min(bh - 10, 28), cx + 6, by + min(bh - 4, 34), if (on) GREEN else RED)
                context.drawString(font, trim(names[i], max(1, cellW - 11)), cx + 10, by + min(bh - 12, 27), if (on) WHITE else MUTED)
            }
        }
    }

    private fun drawHud(context: GuiGraphics, l: Layout, mouseX: Int, mouseY: Int) {
        val x = l.contentX + 6
        val y = l.contentY + 5
        val w = l.contentW - 12
        val h = l.contentH - 10
        panel(context, x, y, w, h, SURFACE, BORDER)
        label(context, "HUD TACTIQUE TRANSPARENT", x + 10, y + 10, CYAN)
        context.drawString(font, trim("Chaque information possède sa position, sa taille et sa visibilité.", w - 20), x + 10, y + 24, MUTED)
        val gap = 5
        val columns = if (compact()) 1 else 2
        val cardW = (w - 20 - gap * (columns - 1)) / columns
        val cardH = if (compact()) 30 else 44
        val listY = y + (if (compact()) 39 else 47)

        for ((i, element) in HudPreferences.Element.entries.withIndex()) {
            val setting = HudPreferences.get(element)
            val column = i % columns
            val row = i / columns
            val cx = x + 10 + column * (cardW + gap)
            val cy = listY + row * (cardH + gap)
            panel(context, cx, cy, cardW, cardH, SURFACE_2, if (setting.visible) element.color else BORDER)
            context.fill(cx + 7, cy + 8, cx + 10, cy + cardH - 8, if (setting.visible) element.color else MUTED)
            context.drawString(font, trim(element.label.uppercase(Locale.FRENCH), cardW - 24), cx + 16, cy + (if (compact()) 6 else 8), if (setting.visible) WHITE else MUTED)
            val hidden = if (setting.visible) "" else " · MASQUÉ"
            val details = "${Math.round(setting.scale * 100.0f)}% · X ${Math.round(setting.x * 100.0f)}% · Y ${Math.round(setting.y * 100.0f)}%$hidden"
            context.drawString(font, trim(details, cardW - 24), cx + 16, cy + (if (compact()) 17 else 25), MUTED)
        }

        val buttonY = y + h - 31
        val resetW = min(132, max(88, w / 4))
        val editorW = w - resetW - 25
        audioButton(context, x + 10, buttonY, editorW, 22, "OUVRIR L'ÉDITEUR HUD", mouseX, mouseY, CYAN)
        audioButton(context, x + 15 + editorW, buttonY, resetW, 22, "TOUT RÉINITIALISER", mouseX, mouseY, PURPLE)
    }

    private fun drawAudioLab(context: GuiGraphics, l: Layout, mouseX: Int, mouseY: Int) {
        val a = audioLayout(l)
        panel(context, a.x, a.y, a.w, a.waveH, SURFACE, BORDER)
        label(context, "SIGNAL MICRO EN DIRECT", a.x + 10, a.y + 8, PURPLE)
        drawWaveform(context, a.x + 9, a.y + 21, a.w - 18, a.waveH - 30)
        val percent = Math.round(VocaboomClient.inputLevel() * 100.0f)
        context.drawString(font, "$percent%", a.x + a.w - 35, a.y + 8, if (percent > 80) RED else CYAN)
        audioButton(context, a.x, a.buttonY, a.buttonW, a.buttonH, "ÉCOUTER LE MICRO", mouseX, mouseY, PURPLE)
        audioButton(context, a.x + a.buttonW + a.gap, a.buttonY, a.buttonW, a.buttonH, "TEST HAUT-PARLEUR", mouseX, mouseY, CYAN)
        val analysis = if (VocaboomClient.isRecognitionRunning()) "COUPER L'ANALYSE" else "ACTIVER L'ANALYSE"
        audioButton(context, a.x + (a.buttonW + a.gap) * 2, a.buttonY, a.w - (a.buttonW + a.gap) * 2, a.buttonH, analysis, mouseX, mouseY, GREEN)
        if (a.infoH > 18) {
            panel(context, a.x, a.infoY, a.w, a.infoH, SURFACE, BORDER)
            if (a.inputY - a.infoY >= 18) {
                context.drawString(font, "Format", a.x + 10, a.infoY + 8, MUTED)
                context.drawString(font, trim(VocaboomClient.captureDescription(), a.w / 2 - 30), a.x + 55, a.infoY + 8, WHITE)
            }

            if (a.inputY - a.infoY >= 38) {
                context.drawString(font, "Dernier", a.x + 10, a.infoY + 24, MUTED)
                context.drawString(font, trim("« ${VocaboomClient.lastTranscript()} »", a.w - 70), a.x + 55, a.infoY + 24, WHITE)
            }

            if (a.inputY - a.infoY >= 54) {
                context.drawString(font, "État", a.x + 10, a.infoY + 40, MUTED)
                context.drawString(font, trim(VocaboomClient.audioTestStatus(), a.w - 70), a.x + 55, a.infoY + 40, CYAN)
            }

            drawDeviceSelector(context, "ENTRÉE", VocaboomClient.inputDevice(), a.x + 9, a.inputY, a.w - 18, mouseX, mouseY, PURPLE)
            drawDeviceSelector(context, "SORTIE", VocaboomClient.outputDevice(), a.x + 9, a.outputY, a.w - 18, mouseX, mouseY, CYAN)
            val engine = if (VocaboomClient.usesSimpleVoiceChat()) "Périphériques synchronisés en direct avec Simple Voice Chat" else "Capture Java Sound autonome"
            val languageW = min(174, max(126, a.w / 3))
            context.drawString(font, trim(engine, a.w - languageW - 30), a.x + 10, a.languageY + 5, MUTED)
            audioButton(context, a.x + a.w - languageW - 9, a.languageY, languageW, 22, "LANGUES & INSTALLATION", mouseX, mouseY, PURPLE)
            val access = "Accessibilité…"
            context.drawString(font, access, a.x + a.w - font.width(access) - 9, a.infoY + 8, 0xFF68738A.toInt())
            drawGainControl(context, a.x + 9, a.gainY, a.w - 18, mouseX, mouseY)
            if (showAccessibility) {
                drawAccessibilityPanel(context, l, mouseX, mouseY)
            }
        }
    }

    private fun drawDeviceSelector(context: GuiGraphics, label: String, device: String, x: Int, y: Int, w: Int, mouseX: Int, mouseY: Int, accent: Int) {
        val labelW = if (compact()) 48 else 62
        context.drawString(font, label, x, y + 6, MUTED)
        val bx = x + labelW
        val bw = max(80, w - labelW)
        val hover = inside(mouseX.toDouble(), mouseY.toDouble(), bx, y, bw, 20)
        panel(context, bx, y, bw, 20, if (hover) SURFACE_2 else 0xFF0D1422.toInt(), if (hover) accent else BORDER)
        context.drawCenteredString(font, "‹", bx + 10, y + 6, accent)
        context.drawCenteredString(font, trim(device, bw - 46), bx + bw / 2, y + 6, WHITE)
        context.drawCenteredString(font, "›", bx + bw - 10, y + 6, accent)
    }

    private fun drawGainControl(context: GuiGraphics, x: Int, y: Int, w: Int, mouseX: Int, mouseY: Int) {
        val gain = VocaboomClient.inputGain()
        context.drawString(font, "GAIN MICRO", x, y + 5, MUTED)
        context.drawString(font, "%.2f×".format(Locale.FRENCH, gain), x + 66, y + 5, CYAN)
        val minusX = x + max(110, w - 174)
        val plusX = x + w - 18
        val minusHover = inside(mouseX.toDouble(), mouseY.toDouble(), minusX, y, 18, 18)
        val plusHover = inside(mouseX.toDouble(), mouseY.toDouble(), plusX, y, 18, 18)
        panel(context, minusX, y, 18, 18, if (minusHover) SURFACE_2 else SURFACE, if (minusHover) PURPLE else BORDER)
        panel(context, plusX, y, 18, 18, if (plusHover) SURFACE_2 else SURFACE, if (plusHover) CYAN else BORDER)
        context.drawCenteredString(font, "−", minusX + 9, y + 5, WHITE)
        context.drawCenteredString(font, "+", plusX + 9, y + 5, WHITE)
        val barX = minusX + 23
        val barW = max(1, plusX - barX - 5)
        context.fill(barX, y + 7, barX + barW, y + 11, 0xFF263149.toInt())
        val filled = Math.round(barW * ((gain - 0.5f) / 3.5f))
        context.fillGradient(barX, y + 7, barX + max(1, filled), y + 11, PURPLE, CYAN)
    }

    private fun drawAccessibilityPanel(context: GuiGraphics, l: Layout, mouseX: Int, mouseY: Int) {
        val a = accessLayout(l)
        context.fill(l.contentX, l.contentY, l.contentX + l.contentW, l.contentY + l.contentH, 0x99070A12.toInt())
        panel(context, a.x, a.y, a.w, a.h, 0xFF111827.toInt(), PURPLE)
        context.drawString(font, "ACCESSIBILITÉ", a.x + 11, a.y + 10, PURPLE)
        context.drawString(font, "Aucun microphone disponible ?", a.x + 11, a.y + 27, WHITE)
        if (a.h >= 88) {
            context.drawString(font, "Cette exemption désarme totalement les pièges.", a.x + 11, a.y + 42, MUTED)
        }

        val enabled = VocaboomClient.hasNoMicrophoneExemption()
        val hover = inside(mouseX.toDouble(), mouseY.toDouble(), a.buttonX, a.buttonY, a.buttonW, a.buttonH)
        panel(context, a.buttonX, a.buttonY, a.buttonW, a.buttonH, if (hover) 0xFF28213F.toInt() else SURFACE_2, if (enabled) GREEN else if (hover) PURPLE else BORDER)
        context.drawCenteredString(
            font,
            if (enabled) "MODE SANS MICRO : ACTIVÉ" else "JE N'AI PAS DE MICROPHONE",
            a.buttonX + a.buttonW / 2,
            a.buttonY + max(6, (a.buttonH - 8) / 2),
            if (enabled) GREEN else WHITE,
        )
    }

    private fun drawWaveform(context: GuiGraphics, x: Int, y: Int, w: Int, h: Int) {
        if (h > 2 && w > 2) {
            context.fill(x, y + h / 2, x + w, y + h / 2 + 1, 0xFF2B3850.toInt())
            val history = VocaboomClient.levelHistory()
            val barW = max(1, w / history.size)

            for (i in history.indices) {
                val amplitude = max(1, Math.round(history[i] * (h / 2.0f)))
                val bx = x + i * w / history.size
                val color = when {
                    history[i] > 0.8f -> RED
                    history[i] > 0.45f -> PURPLE
                    else -> CYAN
                }
                context.fill(bx, y + h / 2 - amplitude, bx + barW, y + h / 2 + amplitude, color)
            }
        }
    }

    private fun drawRules(context: GuiGraphics, l: Layout, mouseX: Int, mouseY: Int) {
        val x = l.contentX + 6
        val y = l.contentY + 5
        val w = l.contentW - 12
        val h = l.contentH - 10
        val numericH = if (compact()) 52 else 58
        panel(context, x, y, w, numericH, SURFACE, BORDER)
        val numericColumnW = w / 3
        val numericLabels = if (compact()) {
            arrayOf("Passifs", "Hostiles +", "Chunks")
        } else {
            arrayOf("Passifs · 4–128", "Hostiles + · 1–20", "Rayon chunks · 0–6")
        }

        for (i in numericLabels.indices) {
            val centerX = x + i * numericColumnW + numericColumnW / 2
            context.drawCenteredString(font, trim(numericLabels[i], numericColumnW - 8), centerX, y + 9, if (i == 2) CYAN else WHITE)
            if (i > 0) {
                context.fill(x + i * numericColumnW, y + 7, x + i * numericColumnW + 1, y + numericH - 7, BORDER)
            }
        }

        val applyH = if (compact()) 21 else 27
        val applyY = y + h - applyH
        val togglesY = y + numericH + 4
        val available = max(1, applyY - togglesY - 4)
        val labels = if (compact()) {
            arrayOf("Blocs", "Inventaires", "Objets au sol", "Passifs", "Hostiles", "Pièges micro", "Tous joueurs")
        } else {
            arrayOf("Purge des blocs", "Inventaires", "Objets au sol", "Entités non hostiles", "Entités hostiles", "Pièges si micro coupé", "Tous les joueurs")
        }
        val details = arrayOf(
            "Rayon réglable · plafond 256",
            "Celui qui parle, ou tout le monde",
            "Autour de celui qui parle, ou partout",
            "Mort dans le rayon",
            "Type prononcé à 6 blocs",
            "Temporaires et non mortels",
            "Blocs, inventaires et sol de tous les joueurs",
        )
        val flags = RULE_FLAGS
        val columns = if (compact()) 2 else 1
        val rows = (flags.size + columns - 1) / columns
        val rowH = max(18, min(34, available / rows))
        val cellW = w / columns

        for (i in flags.indices) {
            val column = i % columns
            val row = i / columns
            drawToggle(context, x + column * cellW, togglesY + row * rowH, cellW - (if (column + 1 < columns) 2 else 0), rowH - 2, labels[i], details[i], flags[i], mouseX, mouseY)
        }

        val applyW = min(174, max(110, w / 2))
        val canManage = ManagerClientState.canManage()
        val hover = canManage && inside(mouseX.toDouble(), mouseY.toDouble(), x + w - applyW, applyY, applyW, applyH)
        panel(context, x + w - applyW, applyY, applyW, applyH, if (canManage) (if (hover) 0xFF765DE0.toInt() else 0xFF5945AD.toInt()) else 0xFF242A37.toInt(), if (canManage) PURPLE else 0xFF3B4352.toInt())
        val applyText = if (canManage) (if (compact()) "APPLIQUER" else "APPLIQUER AU SERVEUR") else "VERROUILLÉ · OP REQUIS"
        context.drawCenteredString(font, applyText, x + w - applyW / 2, applyY + max(6, (applyH - 8) / 2), if (canManage) WHITE else MUTED)
        if (!compact()) {
            val permission = if (canManage) "Autorisation opérateur confirmée" else "Lecture seule · opérateur niveau 2 requis"
            context.drawString(font, permission, x, applyY + 9, if (canManage) GREEN else MUTED)
        }
    }

    private fun drawToggle(context: GuiGraphics, x: Int, y: Int, w: Int, h: Int, label: String, detail: String, flag: Int, mouseX: Int, mouseY: Int) {
        val hover = inside(mouseX.toDouble(), mouseY.toDouble(), x, y, w, h)
        if (hover) {
            context.fill(x, y, x + w, y + h, SURFACE_2)
        }

        val on = (localFlags and flag) != 0
        val tw = if (compact()) 30 else 38
        val tx = x + w - tw - 8
        val ty = y + max(3, (h - 16) / 2)
        val visibleLabel = trim(label, max(1, tx - x - 15))
        context.drawString(font, visibleLabel, x + 9, y + max(5, (h - 8) / 2), if (on) WHITE else MUTED)
        if (!compact() && w > 480) {
            context.drawString(font, detail, x + 225, y + max(5, (h - 8) / 2), MUTED)
        }

        context.fill(tx, ty, tx + tw, ty + 16, if (on) 0xFF28574E.toInt() else 0xFF3B252F.toInt())
        context.fill(if (on) tx + tw - 13 else tx + 3, ty + 3, if (on) tx + tw - 3 else tx + 13, ty + 13, if (on) CYAN else RED)
    }

    private fun drawDictionary(context: GuiGraphics, l: Layout, mouseX: Int, mouseY: Int) {
        if (showDictionaryEditor) {
            drawDictionaryEditor(context, l, mouseX, mouseY)
            return
        }

        val x = l.contentX + 6
        val topY = l.contentY + 5
        val topH = if (compact()) 18 else 22
        val y = l.contentY + (if (compact()) 28 else 34)
        val w = l.contentW - 12
        val addW = min(108, max(82, w / 5))
        val addX = x + w - addW
        val canManage = ManagerClientState.canManage()
        val addHover = inside(mouseX.toDouble(), mouseY.toDouble(), addX, topY, addW, topH)
        panel(context, addX, topY, addW, topH, if (addHover && canManage) SURFACE_2 else SURFACE, if (canManage) (if (addHover) GREEN else BORDER) else 0xFF303746.toInt())
        context.drawCenteredString(font, if (canManage) "+ AJOUTER" else "LECTURE SEULE", addX + addW / 2, topY + max(5, (topH - 8) / 2), if (canManage) GREEN else MUTED)
        val bottom = l.contentY + l.contentH - 5
        val rowH = if (compact()) 22 else 31
        val filtered = filteredDictionary()
        val visible = max(1, (bottom - y) / rowH)
        dictionaryScroll = min(dictionaryScroll, max(0, filtered.size - visible))

        for (i in 0 until min(visible, filtered.size - dictionaryScroll)) {
            val entry = filtered[i + dictionaryScroll]
            val ry = y + i * rowH
            val hover = inside(mouseX.toDouble(), mouseY.toDouble(), x, ry, w, rowH - 2)
            panel(context, x, ry, w, rowH - 2, if (hover) SURFACE_2 else SURFACE, if (hover) CYAN else BORDER)
            val custom = entry.size >= 4
            val marker = when {
                custom -> GREEN
                entry[1].startsWith("Famille") -> PURPLE
                else -> CYAN
            }
            context.fill(x + 7, ry + rowH / 2 - 2, x + 12, ry + rowH / 2 + 3, marker)
            context.drawString(font, trim(entry[0], if (compact()) w / 2 - 20 else 210), x + 18, ry + max(5, (rowH - 10) / 2), WHITE)
            context.drawString(font, trim(entry[1], if (compact()) w / 2 - 10 else w - 245), x + (if (compact()) w / 2 else 235), ry + max(5, (rowH - 10) / 2), MUTED)
            if (custom && canManage && !compact()) {
                context.drawString(font, "ÉDITER", x + w - 48, ry + max(5, (rowH - 10) / 2), GREEN)
            }
        }

        if (filtered.isEmpty()) {
            context.drawCenteredString(font, "Aucun résultat", x + w / 2, y + 30, MUTED)
        }
    }

    private fun drawDictionaryEditor(context: GuiGraphics, l: Layout, mouseX: Int, mouseY: Int) {
        val e = dictionaryEditorLayout(l)
        context.fill(l.contentX, l.contentY, l.contentX + l.contentW, l.contentY + l.contentH, BG)
        panel(context, e.x, e.y, e.w, e.h, 0xFF111827.toInt(), PURPLE)
        context.drawString(font, if (dictionaryOriginalAlias.isBlank()) "NOUVEL ALIAS" else "MODIFIER L'ALIAS", e.x + 12, e.y + 10, PURPLE)
        context.drawString(font, "Expression reconnue", e.x + 12, e.y + 22, MUTED)
        context.drawString(font, "Cible Minecraft", e.x + 12, e.y + 59, MUTED)
        val selectorW = (e.w - 29) / 2
        val typeHover = inside(mouseX.toDouble(), mouseY.toDouble(), e.x + 12, e.typeY, selectorW, 20)
        panel(context, e.x + 12, e.typeY, selectorW, 20, if (typeHover) SURFACE_2 else SURFACE, if (typeHover) CYAN else BORDER)
        context.drawCenteredString(font, "TYPE · ${dictionaryTypeLabel()}", e.x + 12 + selectorW / 2, e.typeY + 6, CYAN)
        val languageX = e.x + 17 + selectorW
        val languageHover = inside(mouseX.toDouble(), mouseY.toDouble(), languageX, e.typeY, selectorW, 20)
        panel(context, languageX, e.typeY, selectorW, 20, if (languageHover) SURFACE_2 else SURFACE, if (languageHover) PURPLE else BORDER)
        context.drawCenteredString(font, "LANGUE · ${dictionaryEditLanguage.uppercase(Locale.ROOT)}", languageX + selectorW / 2, e.typeY + 6, PURPLE)
        val gap = 5
        val buttons = if (dictionaryOriginalAlias.isBlank()) 2 else 3
        val buttonW = (e.w - 24 - gap * (buttons - 1)) / buttons
        var bx = e.x + 12
        editorButton(context, bx, e.buttonY, buttonW, 22, "ENREGISTRER", mouseX, mouseY, GREEN)
        bx += buttonW + gap
        if (dictionaryOriginalAlias.isNotBlank()) {
            editorButton(context, bx, e.buttonY, buttonW, 22, "SUPPRIMER", mouseX, mouseY, RED)
            bx += buttonW + gap
        }

        editorButton(context, bx, e.buttonY, buttonW, 22, "ANNULER", mouseX, mouseY, MUTED)
    }

    private fun editorButton(context: GuiGraphics, x: Int, y: Int, w: Int, h: Int, text: String, mouseX: Int, mouseY: Int, accent: Int) {
        val hover = inside(mouseX.toDouble(), mouseY.toDouble(), x, y, w, h)
        panel(context, x, y, w, h, if (hover) SURFACE_2 else SURFACE, if (hover) accent else BORDER)
        context.drawCenteredString(font, text, x + w / 2, y + 7, if (hover) accent else WHITE)
    }

    private fun drawHistory(context: GuiGraphics, l: Layout) {
        val x = l.contentX + 6
        val y = l.contentY + 5
        val w = l.contentW - 12
        val rowH = if (compact()) 24 else 33
        val visible = max(1, (l.contentH - 10) / rowH)
        val entries = ManagerClientState.history()
        if (entries.isEmpty()) {
            panel(context, x, y, w, min(70, l.contentH - 10), SURFACE, BORDER)
            context.drawCenteredString(font, "Aucune phrase reconnue pendant cette session", x + w / 2, y + 25, MUTED)
        } else {
            for (i in 0 until min(visible, entries.size)) {
                val entry = entries[i]
                val ry = y + i * rowH
                panel(context, x, ry, w, rowH - 3, SURFACE, BORDER)
                context.drawString(font, entry.time, x + 8, ry + max(5, (rowH - 11) / 2), CYAN)
                context.drawString(font, trim("« ${entry.heard} »", if (compact()) w / 2 else 180), x + 65, ry + max(5, (rowH - 11) / 2), WHITE)
                if (w > 320) {
                    val targetX = x + (if (compact()) w / 2 + 65 else 255)
                    context.drawString(font, trim(entry.target, w - (if (compact()) w / 2 + 78 else 265)), targetX, ry + max(5, (rowH - 11) / 2), MUTED)
                }
            }
        }
    }

    private fun drawTeamChat(context: GuiGraphics, l: Layout, mouseX: Int, mouseY: Int) {
        val x = l.contentX + 6
        val y = l.contentY + 5
        val w = l.contentW - 12
        val inputY = l.contentY + l.contentH - 27
        panel(context, x, y, w, max(30, inputY - y - 5), SURFACE, BORDER)
        val teamName = ManagerClientState.viewerTeam()
        val header = if (teamName.isBlank()) "CHAT D'ÉQUIPE · AUCUNE ÉQUIPE" else "CHAT PRIVÉ · $teamName"
        context.drawString(font, header, x + 9, y + 8, if (teamName.isBlank()) MUTED else CYAN)
        context.drawString(font, "Visible uniquement par les membres connectés", x + 9, y + 21, MUTED)
        val labels = arrayOf("DANGER", "ENNEMI", "RESSOURCE")
        val gap = 4
        val pingY = y + 36
        val pingW = max(1, (w - gap * 2) / 3)

        for (i in labels.indices) {
            val bx = x + i * (pingW + gap)
            val bw = if (i == labels.size - 1) w - i * (pingW + gap) else pingW
            val accent = when (i) {
                0 -> RED
                1 -> 0xFFFF963F.toInt()
                else -> GREEN
            }
            audioButton(context, bx, pingY, bw, 20, "PING ${labels[i]}", mouseX, mouseY, accent)
        }

        context.drawString(font, trim("Commande : /ping <danger|ennemi|ressource|rally> [cible]", w - 18), x + 9, pingY + 25, PURPLE)
        val messagesTop = pingY + 39
        val messagesBottom = inputY - 5
        val rowH = if (compact()) 14 else 18
        val messages = ManagerClientState.teamMessages()
        val visible = max(1, (messagesBottom - messagesTop) / rowH)
        val first = max(0, messages.size - visible)
        var row = 0

        for (i in first until messages.size) {
            val message = messages[i]
            val ry = messagesTop + row++ * rowH
            context.drawString(font, message.time, x + 9, ry + 3, MUTED)
            val color = if (message.sender.equals(ManagerClientState.viewerName(), ignoreCase = true)) CYAN else WHITE
            context.drawString(font, trim("<${message.sender}> ${message.message}", w - 64), x + 58, ry + 3, color)
        }

        if (messages.isEmpty()) {
            val empty = if (teamName.isBlank()) "Rejoignez une équipe pour discuter" else "Aucun message pendant cette session"
            context.drawCenteredString(font, empty, x + w / 2, messagesTop + 18, MUTED)
        }

        val sendX = x + w - 92
        audioButton(context, sendX, inputY, 92, 22, "ENVOYER", mouseX, mouseY, CYAN)
    }

    private fun drawTeams(context: GuiGraphics, l: Layout, mouseX: Int, mouseY: Int) {
        val t = teamLayout(l)
        val canManage = ManagerClientState.canManage()
        panel(context, t.x, t.y, t.w, t.headerH, SURFACE, BORDER)
        context.drawString(font, "ÉQUIPES · RÔLES · VOIX · BASES", t.x + 9, t.y + 8, if (canManage) PURPLE else CYAN)
        val viewerTeam = ManagerClientState.viewerTeam().ifBlank { "aucune" }
        val status = "Votre équipe : $viewerTeam · rôle ${ManagerClientState.viewerRole()}${if (canManage) " · administration OP" else ""}"
        context.drawString(font, trim(status, t.w - 18), t.x + 9, t.y + 22, MUTED)
        val invite = ManagerClientState.invite()
        if (invite != null) {
            val half = (t.fieldW - 3) / 2
            audioButton(context, t.x, t.fieldY, half, 20, "ACCEPTER · ${invite.team}", mouseX, mouseY, GREEN)
            audioButton(context, t.x + half + 3, t.fieldY, t.fieldW - half - 3, 20, "REFUSER", mouseX, mouseY, RED)
        } else if (!canManage) {
            panel(context, t.x, t.fieldY, t.fieldW, 20, 0xFF0B101C.toInt(), BORDER)
            val ownTeam = if (ManagerClientState.viewerTeam().isBlank()) {
                "AUCUNE ÉQUIPE"
            } else {
                "${ManagerClientState.viewerTeam()} · ${ManagerClientState.viewerRole()}"
            }
            context.drawCenteredString(font, ownTeam, t.x + t.fieldW / 2, t.fieldY + 6, WHITE)
        }

        val online = ManagerClientState.onlinePlayers()
        val selected = selectedPlayerName()
        val selectorHover = inside(mouseX.toDouble(), mouseY.toDouble(), t.playerX, t.fieldY, t.fieldW, 20)
        panel(context, t.playerX, t.fieldY, t.fieldW, 20, if (selectorHover) SURFACE_2 else 0xFF0B101C.toInt(), if (selectorHover) CYAN else BORDER)
        context.drawString(font, "‹", t.playerX + 7, t.fieldY + 6, if (online.isEmpty()) MUTED else CYAN)
        context.drawCenteredString(font, if (online.isEmpty()) "AUCUN JOUEUR CONNECTÉ" else "$selected · CONNECTÉ", t.playerX + t.fieldW / 2, t.fieldY + 6, if (online.isEmpty()) MUTED else WHITE)
        context.drawString(font, "›", t.playerX + t.fieldW - 13, t.fieldY + 6, if (online.isEmpty()) MUTED else CYAN)
        var teamActionY = t.buttonY
        if (canManage) {
            val labels = arrayOf("CRÉER + CHEF", "SUPPRIMER", "AJOUTER", "RETIRER", "NOMMER CHEF")
            drawActionRow(context, t.x, t.buttonY, t.w, labels, mouseX, mouseY)
            teamActionY += 27
        }

        val teamLabels = arrayOf("INVITER", "OFFICIER", "AMÉLIORER", if (canManage) "MODE VOCAL" else "VOCAL · OP")
        drawActionRow(context, t.x, teamActionY, t.w, teamLabels, mouseX, mouseY)
        if (!compact()) {
            context.drawString(font, "Claims ennemis inviolables · la voix ne détruit que les claims de sa propre équipe", t.x + 9, teamActionY + 28, MUTED)
        }

        val teams = ManagerClientState.teams()
        val listY = t.y + t.headerH + 5
        val bottom = l.contentY + l.contentH - 5
        val rowH = if (compact()) 38 else 52
        val visible = max(1, (bottom - listY) / rowH)
        teamScroll = min(teamScroll, max(0, teams.size - visible))
        if (teams.isEmpty()) {
            panel(context, t.x, listY, t.w, min(64, bottom - listY), SURFACE, BORDER)
            context.drawCenteredString(font, "Aucune équipe · créez-en une avec un compte opérateur", t.x + t.w / 2, listY + 23, MUTED)
        } else {
            for (i in 0 until min(visible, teams.size - teamScroll)) {
                val team = teams[i + teamScroll]
                val ry = listY + i * rowH
                val hover = inside(mouseX.toDouble(), mouseY.toDouble(), t.x, ry, t.w, rowH - 3)
                panel(context, t.x, ry, t.w, rowH - 3, if (hover) SURFACE_2 else SURFACE, if (hover) PURPLE else BORDER)
                context.fill(t.x + 8, ry + 8, t.x + 13, ry + rowH - 11, PURPLE)
                context.drawString(font, team.name, t.x + 20, ry + 7, WHITE)
                val members = if (team.members.isEmpty()) "Aucun joueur" else team.members.joinToString(", ")
                context.drawString(font, trim("Membres : $members", t.w - 145), t.x + 20, ry + 20, MUTED)
                val leader = if (team.leader.isBlank()) "Chef non défini" else "Chef : ${team.leader}"
                val teamBase = team.base
                val base = if (teamBase == null) " · base à placer" else " · base ${teamBase.x}, ${teamBase.z} · ${teamBase.chunks} chunks"
                if (!compact()) {
                    context.drawString(font, trim("$leader$base", t.w - 145), t.x + 20, ry + 32, if (teamBase == null) MUTED else GREEN)
                }

                val badge = "${team.voiceMode} · ${if (teamBase == null) "SANS BASE" else "NIV. ${teamBase.radius}"}"
                context.drawString(font, badge, t.x + t.w - font.width(badge) - 8, ry + 7, if (teamBase == null) MUTED else GREEN)
                if (!compact() && team.officers.isNotEmpty()) {
                    context.drawString(font, trim("Officiers : ${team.officers.joinToString(", ")}", t.w / 3), t.x + t.w * 2 / 3, ry + 32, PURPLE)
                }
            }
        }
    }

    private fun drawActionRow(context: GuiGraphics, x: Int, y: Int, w: Int, labels: Array<String>, mouseX: Int, mouseY: Int) {
        val gap = 4
        val bw = max(1, (w - gap * (labels.size - 1)) / labels.size)

        for (i in labels.indices) {
            val bx = x + i * (bw + gap)
            val accent = when {
                labels[i].contains("SUPPRIMER") -> RED
                labels[i].contains("AMÉLIORER") -> GREEN
                labels[i].contains("VOCAL") -> PURPLE
                else -> CYAN
            }
            audioButton(context, bx, y, if (i == labels.size - 1) w - i * (bw + gap) else bw, 22, labels[i], mouseX, mouseY, accent)
        }
    }

    private fun audioButton(context: GuiGraphics, x: Int, y: Int, w: Int, h: Int, text: String, mouseX: Int, mouseY: Int, accent: Int) {
        val hover = inside(mouseX.toDouble(), mouseY.toDouble(), x, y, w, h)
        panel(context, x, y, w, h, if (hover) SURFACE_2 else SURFACE, if (hover) accent else BORDER)
        context.drawCenteredString(font, trim(text, w - 8), x + w / 2, y + max(6, (h - 8) / 2), if (hover) accent else WHITE)
    }

    private fun drawMiniMeter(context: GuiGraphics, x: Int, y: Int, w: Int, level: Float) {
        context.fill(x, y, x + w, y + 4, 0xFF263149.toInt())
        val filled = Math.round(w * min(1.0f, level))
        context.fillGradient(x, y, x + filled, y + 4, CYAN, if (level > 0.8f) RED else PURPLE)
    }

    private fun label(context: GuiGraphics, text: String, x: Int, y: Int, color: Int) {
        context.drawString(font, text, x, y, color)
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (button == 0) {
            val l = layout()
            if (handleTabClick(l, mouseX, mouseY)) {
                return true
            }

            val handled = when (tab) {
                Tab.DASHBOARD -> {
                    val w = l.contentW - 12
                    val cardW = (w - (if (compact()) 5 else 10)) / 2
                    val topH = max(50, min(if (compact()) 68 else 108, (l.contentH - 5) / 2))
                    if (inside(mouseX, mouseY, l.contentX + 6, l.contentY + 5, cardW, topH)) {
                        VocaboomClient.toggleVoiceFromManager()
                        true
                    } else {
                        false
                    }
                }

                Tab.AUDIO -> handleAudioClick(l, mouseX, mouseY)
                Tab.HUD -> handleHudClick(l, mouseX, mouseY)
                Tab.RULES -> handleRulesClick(l, mouseX, mouseY)
                Tab.DICTIONARY -> handleDictionaryClick(l, mouseX, mouseY)
                Tab.TEAMS -> handleTeamsClick(l, mouseX, mouseY)
                Tab.TEAM_CHAT -> handleTeamChatClick(l, mouseX, mouseY)
                Tab.HISTORY -> false
            }
            if (handled) {
                return true
            }
        }

        return super.mouseClicked(mouseX, mouseY, button)
    }

    private fun handleHudClick(l: Layout, mouseX: Double, mouseY: Double): Boolean {
        val x = l.contentX + 6
        val y = l.contentY + 5
        val w = l.contentW - 12
        val h = l.contentH - 10
        val buttonY = y + h - 31
        val resetW = min(132, max(88, w / 4))
        val editorW = w - resetW - 25
        if (inside(mouseX, mouseY, x + 10, buttonY, editorW, 22)) {
            minecraft?.setScreen(HudEditorScreen(this))
            return true
        }
        if (inside(mouseX, mouseY, x + 15 + editorW, buttonY, resetW, 22)) {
            HudPreferences.resetAll()
            notice("HUD réinitialisé")
            return true
        }
        return false
    }

    private fun handleTabClick(l: Layout, mouseX: Double, mouseY: Double): Boolean {
        if (compact()) {
            val tabW = max(1, (l.w - 2) / Tab.entries.size)
            for ((i, value) in Tab.entries.withIndex()) {
                if (inside(mouseX, mouseY, l.x + 1 + i * tabW, l.y + l.headerH, tabW, l.navH)) {
                    switchTab(value)
                    return true
                }
            }
        } else {
            for ((i, value) in Tab.entries.withIndex()) {
                if (inside(mouseX, mouseY, l.x + 12, l.y + 76 + i * 38, l.sideW - 25, 29)) {
                    switchTab(value)
                    return true
                }
            }
        }

        return false
    }

    private fun switchTab(value: Tab) {
        tab = value
        rebuildWidgets()
    }

    private fun handleAudioClick(l: Layout, mouseX: Double, mouseY: Double): Boolean {
        val a = audioLayout(l)
        if (showAccessibility) {
            val access = accessLayout(l)
            if (inside(mouseX, mouseY, access.buttonX, access.buttonY, access.buttonW, access.buttonH)) {
                val enabled = !VocaboomClient.hasNoMicrophoneExemption()
                VocaboomClient.setNoMicrophoneExemption(enabled)
                notice(if (enabled) "Exemption sans microphone activée" else "Exemption retirée · micro activé")
            }
            showAccessibility = false
            return true
        }

        val labelW = if (compact()) 48 else 62
        val selectorX = a.x + 9 + labelW
        val selectorW = max(80, a.w - 18 - labelW)
        if (inside(mouseX, mouseY, selectorX, a.inputY, selectorW, 20)) {
            val direction = if (mouseX < selectorX + selectorW / 2.0) -1 else 1
            val selected = VocaboomClient.cycleInputDevice(direction)
            notice("Entrée : $selected${if (VocaboomClient.usesSimpleVoiceChat()) " · redémarrage requis" else ""}")
            return true
        }
        if (inside(mouseX, mouseY, selectorX, a.outputY, selectorW, 20)) {
            val direction = if (mouseX < selectorX + selectorW / 2.0) -1 else 1
            val selected = VocaboomClient.cycleOutputDevice(direction)
            notice("Sortie : $selected${if (VocaboomClient.usesSimpleVoiceChat()) " · redémarrage requis" else ""}")
            return true
        }

        val languageW = min(174, max(126, a.w / 3))
        if (inside(mouseX, mouseY, a.x + a.w - languageW - 9, a.languageY, languageW, 22)) {
            VocaboomClient.openLanguageSetup(this)
            return true
        }

        val access = "Accessibilité…"
        val accessW = font.width(access)
        if (inside(mouseX, mouseY, a.x + a.w - accessW - 11, a.infoY + 5, accessW + 5, 15)) {
            showAccessibility = true
            return true
        }

        val gainX = a.x + 9
        val gainW = a.w - 18
        val minusX = gainX + max(110, gainW - 174)
        val plusX = gainX + gainW - 18
        if (inside(mouseX, mouseY, minusX, a.gainY, 18, 18)) {
            VocaboomClient.adjustInputGain(-0.25f)
            notice("Gain micro : %.2f×".format(Locale.FRENCH, VocaboomClient.inputGain()))
            return true
        }
        if (inside(mouseX, mouseY, plusX, a.gainY, 18, 18)) {
            VocaboomClient.adjustInputGain(0.25f)
            notice("Gain micro : %.2f×".format(Locale.FRENCH, VocaboomClient.inputGain()))
            return true
        }
        if (inside(mouseX, mouseY, a.x, a.buttonY, a.buttonW, a.buttonH)) {
            VocaboomClient.playRecentAudio()
            notice("Lecture des 3 dernières secondes")
            return true
        }
        if (inside(mouseX, mouseY, a.x + a.buttonW + a.gap, a.buttonY, a.buttonW, a.buttonH)) {
            VocaboomClient.playTestTone()
            notice("Test des haut-parleurs")
            return true
        }
        if (inside(mouseX, mouseY, a.x + (a.buttonW + a.gap) * 2, a.buttonY, a.w - (a.buttonW + a.gap) * 2, a.buttonH)) {
            VocaboomClient.toggleVoiceFromManager()
            return true
        }
        return false
    }

    private fun handleRulesClick(l: Layout, mouseX: Double, mouseY: Double): Boolean {
        if (!ManagerClientState.canManage()) {
            notice("Droits opérateur requis")
            return true
        }

        val x = l.contentX + 6
        val y = l.contentY + 5
        val w = l.contentW - 12
        val h = l.contentH - 10
        val numericH = if (compact()) 52 else 58
        val applyH = if (compact()) 21 else 27
        val applyY = y + h - applyH
        val togglesY = y + numericH + 4
        val available = max(1, applyY - togglesY - 4)
        val flags = RULE_FLAGS
        val columns = if (compact()) 2 else 1
        val rows = (flags.size + columns - 1) / columns
        val rowH = max(18, min(34, available / rows))
        val cellW = w / columns

        for (i in flags.indices) {
            val column = i % columns
            val row = i / columns
            val cellX = x + column * cellW
            val clickW = cellW - (if (column + 1 < columns) 2 else 0)
            if (inside(mouseX, mouseY, cellX, togglesY + row * rowH, clickW, rowH - 2)) {
                localFlags = localFlags xor flags[i]
                return true
            }
        }

        val applyW = min(174, max(110, w / 2))
        if (inside(mouseX, mouseY, x + w - applyW, applyY, applyW, applyH)) {
            applySettings()
            return true
        }
        return false
    }

    private fun handleDictionaryClick(l: Layout, mouseX: Double, mouseY: Double): Boolean {
        if (showDictionaryEditor) {
            return handleDictionaryEditorClick(l, mouseX, mouseY)
        }

        val x = l.contentX + 6
        val w = l.contentW - 12
        val topY = l.contentY + 5
        val topH = if (compact()) 18 else 22
        val addW = min(108, max(82, w / 5))
        if (inside(mouseX, mouseY, x + w - addW, topY, addW, topH)) {
            if (!ManagerClientState.canManage()) {
                notice("Seul un opérateur peut modifier le dictionnaire")
                return true
            }

            dictionaryOriginalAlias = ""
            dictionaryEditAlias = ""
            dictionaryEditTarget = "minecraft:stone"
            dictionaryEditType = "block"
            dictionaryOriginalLanguage = MicrophonePreferences.primaryLanguage()
            dictionaryEditLanguage = MicrophonePreferences.primaryLanguage()
            showDictionaryEditor = true
            rebuildWidgets()
            return true
        }
        if (!ManagerClientState.canManage()) {
            return false
        }

        val y = l.contentY + (if (compact()) 28 else 34)
        val bottom = l.contentY + l.contentH - 5
        val rowH = if (compact()) 22 else 31
        val visible = max(1, (bottom - y) / rowH)
        val filtered = filteredDictionary()

        for (i in 0 until min(visible, filtered.size - dictionaryScroll)) {
            if (inside(mouseX, mouseY, x, y + i * rowH, w, rowH - 2)) {
                val entry = filtered[i + dictionaryScroll]
                if (entry.size < 4) {
                    return false
                }

                dictionaryOriginalAlias = entry[3]
                dictionaryEditAlias = entry[3]
                dictionaryEditType = entry[2]
                dictionaryEditTarget = entry[4]
                dictionaryOriginalLanguage = if (entry.size >= 6) entry[5] else "all"
                dictionaryEditLanguage = dictionaryOriginalLanguage
                showDictionaryEditor = true
                rebuildWidgets()
                return true
            }
        }

        return false
    }

    private fun handleDictionaryEditorClick(l: Layout, mouseX: Double, mouseY: Double): Boolean {
        val e = dictionaryEditorLayout(l)
        val selectorW = (e.w - 29) / 2
        if (inside(mouseX, mouseY, e.x + 12, e.typeY, selectorW, 20)) {
            val types = arrayOf("block", "item", "entity", "potion")
            val index = types.indexOf(dictionaryEditType)
            dictionaryEditType = types[(index + 1) % types.size]
            return true
        }

        val languageX = e.x + 17 + selectorW
        if (inside(mouseX, mouseY, languageX, e.typeY, selectorW, 20)) {
            val languages = listOf("all") + LanguagePackManager.activePacks().map { it.id }
            val index = languages.indexOf(dictionaryEditLanguage)
            dictionaryEditLanguage = languages[Math.floorMod(index + 1, languages.size)]
            return true
        }

        val gap = 5
        val buttons = if (dictionaryOriginalAlias.isBlank()) 2 else 3
        val buttonW = (e.w - 24 - gap * (buttons - 1)) / buttons
        var bx = e.x + 12
        if (inside(mouseX, mouseY, bx, e.buttonY, buttonW, 22)) {
            saveDictionaryEntry()
            return true
        }

        bx += buttonW + gap
        if (dictionaryOriginalAlias.isNotBlank()) {
            if (inside(mouseX, mouseY, bx, e.buttonY, buttonW, 22)) {
                sendDictionaryJson(ManagerClientState.dictionaryJsonWithout(dictionaryOriginalAlias, dictionaryOriginalLanguage), "Suppression envoyée")
                closeDictionaryEditor()
                return true
            }

            bx += buttonW + gap
        }

        if (!inside(mouseX, mouseY, bx, e.buttonY, buttonW, 22) && inside(mouseX, mouseY, e.x, e.y, e.w, e.h)) {
            return false
        }
        closeDictionaryEditor()
        return true
    }

    private fun saveDictionaryEntry() {
        val alias = aliasField?.value?.trim() ?: ""
        val target = targetField?.value?.trim() ?: ""
        if (alias.length < 3) {
            notice("Le mot doit contenir au moins 3 caractères")
        } else if (ResourceLocation.tryParse(target) == null) {
            notice("ID Minecraft invalide")
        } else {
            val json = ManagerClientState.dictionaryJsonWithUpsert(dictionaryOriginalAlias, dictionaryOriginalLanguage, alias, dictionaryEditLanguage, dictionaryEditType, target)
            sendDictionaryJson(json, "Alias envoyé au serveur")
            closeDictionaryEditor()
        }
    }

    private fun sendDictionaryJson(json: String, successNotice: String) {
        if (ClientPlayNetworking.canSend(DictionaryUpdatePayload.ID)) {
            ClientPlayNetworking.send(DictionaryUpdatePayload(json))
            notice(successNotice)
        } else {
            notice("Serveur incompatible avec l'éditeur")
        }
    }

    private fun closeDictionaryEditor() {
        showDictionaryEditor = false
        rebuildWidgets()
    }

    private fun handleTeamChatClick(l: Layout, mouseX: Double, mouseY: Double): Boolean {
        val x = l.contentX + 6
        val y = l.contentY + 5
        val w = l.contentW - 12
        val inputY = l.contentY + l.contentH - 27
        if (inside(mouseX, mouseY, x + w - 92, inputY, 92, 22)) {
            sendTeamChat()
            return true
        }

        val pingY = y + 36
        val gap = 4
        val pingW = max(1, (w - gap * 2) / 3)
        val types = arrayOf("DANGER", "ENNEMI", "RESSOURCE")

        for (i in types.indices) {
            val bx = x + i * (pingW + gap)
            val bw = if (i == types.size - 1) w - i * (pingW + gap) else pingW
            if (inside(mouseX, mouseY, bx, pingY, bw, 20)) {
                sendTeamAction("ping", "", types[i])
                notice("Ping ${types[i].lowercase(Locale.FRENCH)} envoyé")
                return true
            }
        }

        return false
    }

    private fun sendTeamChat() {
        val message = teamChatField?.value?.trim() ?: ""
        if (message.isEmpty()) {
            return
        }

        if (ManagerClientState.viewerTeam().isBlank()) {
            notice("Vous n'appartenez à aucune équipe")
        } else if (ClientPlayNetworking.canSend(TeamChatPayload.ID)) {
            ClientPlayNetworking.send(TeamChatPayload("", message))
            teamChatField?.value = ""
        } else {
            notice("Serveur incompatible avec le chat d'équipe")
        }
    }

    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        if (tab == Tab.TEAM_CHAT && teamChatField?.isFocused == true && (keyCode == 257 || keyCode == 335)) {
            sendTeamChat()
            return true
        }

        return super.keyPressed(keyCode, scanCode, modifiers)
    }

    private fun handleTeamsClick(l: Layout, mouseX: Double, mouseY: Double): Boolean {
        val t = teamLayout(l)
        val invite = ManagerClientState.invite()
        if (invite != null && inside(mouseX, mouseY, t.x, t.fieldY, t.fieldW, 20)) {
            val half = (t.fieldW - 3) / 2
            sendTeamAction(if (mouseX < t.x + half) "accept" else "decline", "", "")
            notice(if (mouseX < t.x + half) "Invitation acceptée" else "Invitation refusée")
            return true
        }

        if (inside(mouseX, mouseY, t.playerX, t.fieldY, t.fieldW, 20)) {
            val online = ManagerClientState.onlinePlayers()
            if (online.isEmpty()) {
                notice("Aucun joueur connecté")
            } else {
                val direction = if (mouseX < t.playerX + t.fieldW / 2.0) -1 else 1
                selectedOnlinePlayer = Math.floorMod(selectedOnlinePlayer + direction, online.size)
                notice("Joueur sélectionné : ${selectedPlayerName()}")
            }
            return true
        }

        val op = ManagerClientState.canManage()
        var teamActionY = t.buttonY
        if (op && handleActionRowClick(t, mouseX, mouseY, t.buttonY, arrayOf("create", "delete", "join", "leave", "leader"))) {
            return true
        }
        if (op) {
            teamActionY += 27
        }

        val teamActions = arrayOf("invite", "officer", "upgrade", "voice_mode")
        val actionIndex = actionRowIndex(t, mouseX, mouseY, teamActionY, teamActions.size)
        if (actionIndex >= 0) {
            val team = selectedTeamName()
            val value = when (teamActions[actionIndex]) {
                "invite", "officer" -> selectedPlayerName()
                "voice_mode" -> nextVoiceMode(team)
                else -> ""
            }
            sendTeamAction(teamActions[actionIndex], team, value)
            notice(if (teamActions[actionIndex] == "voice_mode" && !op) "Le mode vocal est réservé aux opérateurs" else "Action d'équipe envoyée")
            return true
        }

        val listY = t.y + t.headerH + 5
        val rowH = if (compact()) 38 else 52
        val visible = max(1, (l.contentY + l.contentH - 5 - listY) / rowH)
        val teams = ManagerClientState.teams()

        for (i in 0 until min(visible, teams.size - teamScroll)) {
            if (inside(mouseX, mouseY, t.x, listY + i * rowH, t.w, rowH - 3)) {
                val selectedTeam = teams[i + teamScroll]
                teamField?.value = selectedTeam.name
                val online = ManagerClientState.onlinePlayers()
                val preferred = if (selectedTeam.leader.isNotBlank()) {
                    selectedTeam.leader
                } else {
                    selectedTeam.members.firstOrNull { it in online } ?: ""
                }
                val index = online.indexOf(preferred)
                if (index >= 0) {
                    selectedOnlinePlayer = index
                }
                return true
            }
        }

        return false
    }

    private fun handleActionRowClick(t: TeamLayout, mouseX: Double, mouseY: Double, y: Int, actions: Array<String>): Boolean {
        val index = actionRowIndex(t, mouseX, mouseY, y, actions.size)
        if (index < 0) {
            return false
        }

        sendTeamAction(actions[index], selectedTeamName(), selectedPlayerName())
        notice("Action d'équipe envoyée")
        return true
    }

    private fun actionRowIndex(t: TeamLayout, mouseX: Double, mouseY: Double, y: Int, count: Int): Int {
        if (!inside(mouseX, mouseY, t.x, y, t.w, 22)) {
            return -1
        }

        val gap = 4
        val bw = max(1, (t.w - gap * (count - 1)) / count)

        for (i in 0 until count) {
            val bx = t.x + i * (bw + gap)
            val clickW = if (i == count - 1) t.w - i * (bw + gap) else bw
            if (inside(mouseX, mouseY, bx, y, clickW, 22)) {
                return i
            }
        }

        return -1
    }

    private fun selectedTeamName(): String {
        val field = teamField
        return if (field != null && field.value.isNotBlank()) field.value.trim() else ManagerClientState.viewerTeam()
    }

    private fun nextVoiceMode(teamName: String): String =
        when (ManagerClientState.teams().firstOrNull { it.name == teamName }?.voiceMode ?: "OPEN") {
            "OPEN" -> "ISOLATED"
            "ISOLATED" -> "PROXIMITY"
            else -> "OPEN"
        }

    private fun sendTeamAction(action: String, team: String, value: String) {
        if (ClientPlayNetworking.canSend(TeamActionPayload.ID)) {
            ClientPlayNetworking.send(TeamActionPayload(action, team, value))
        } else {
            notice("Serveur incompatible avec les équipes")
        }
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, horizontalAmount: Double, verticalAmount: Double): Boolean {
        if (tab == Tab.DICTIONARY) {
            if (showDictionaryEditor) {
                return true
            }

            val l = layout()
            val y = l.contentY + (if (compact()) 28 else 34)
            val rowH = if (compact()) 22 else 31
            val visible = max(1, (l.contentY + l.contentH - 5 - y) / rowH)
            val maxScroll = max(0, filteredDictionary().size - visible)
            dictionaryScroll = max(0, min(maxScroll, dictionaryScroll - sign(verticalAmount).toInt()))
            return true
        }

        if (tab == Tab.TEAMS) {
            val l = layout()
            val t = teamLayout(l)
            val listY = t.y + t.headerH + 5
            val rowH = if (compact()) 38 else 52
            val visible = max(1, (l.contentY + l.contentH - 5 - listY) / rowH)
            val maxScroll = max(0, ManagerClientState.teams().size - visible)
            teamScroll = max(0, min(maxScroll, teamScroll - sign(verticalAmount).toInt()))
            return true
        }

        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount)
    }

    private fun applySettings() {
        if (!ManagerClientState.canManage()) {
            notice("Droits opérateur requis")
            return
        }

        try {
            val radius = max(4, min(128, radiusField!!.value.toInt()))
            val spawns = max(1, min(20, spawnField!!.value.toInt()))
            val chunks = max(0, min(6, chunkField!!.value.toInt()))
            if (ClientPlayNetworking.canSend(ManagerSettingsPayload.ID)) {
                ClientPlayNetworking.send(ManagerSettingsPayload(radius, spawns, chunks, localFlags))
                notice("Réglages envoyés au serveur")
            } else {
                notice("Serveur incompatible avec le gestionnaire")
            }
        } catch (ignored: NumberFormatException) {
            notice("Valeurs numériques invalides")
        }
    }

    private fun filteredDictionary(): List<Array<String>> {
        val query = searchField?.value?.lowercase(Locale.FRENCH)?.trim() ?: ""
        val rows = dictionaryRows()
        if (query.isEmpty()) {
            return rows
        }

        return rows.filter { entry -> "${entry[0]} ${entry[1]}".lowercase(Locale.FRENCH).contains(query) }
    }

    private fun dictionaryRows(): List<Array<String>> {
        val rows = ArrayList(dictionaryEntries)
        val activeLanguages = LanguagePackManager.activePacks().mapTo(HashSet()) { it.id }

        for (entry in ManagerClientState.dictionaryEntries()) {
            if (entry.language == "all" || entry.language in activeLanguages) {
                val description = "Personnalisé [${entry.language.uppercase(Locale.ROOT)}] · ${entry.type}:${entry.id}"
                rows.add(arrayOf(entry.alias, description, entry.type, entry.alias, entry.id, entry.language))
            }
        }

        return rows
    }

    private fun layout(): Layout {
        val compact = compact()
        val margin = if (compact) 2 else 10
        val w = max(1, min(if (compact) width - margin * 2 else 1040, width - margin * 2))
        val h = max(1, min(if (compact) height - margin * 2 else 580, height - margin * 2))
        val x = (width - w) / 2
        val y = (height - h) / 2
        val side = if (compact) 0 else min(174, max(150, w / 6))
        val header = if (compact) 36 else 64
        val nav = if (compact) 26 else 0
        val contentX = x + side + (if (compact) 0 else 3)
        val contentY = y + header + nav
        val contentW = w - side - (if (compact) 0 else 3)
        val footer = if (compact) 0 else 30
        val contentH = h - header - nav - footer
        return Layout(x, y, w, h, side, header, nav, contentX, contentY, contentW, contentH)
    }

    private fun audioLayout(l: Layout): AudioLayout {
        val x = l.contentX + 6
        val y = l.contentY + 5
        val w = l.contentW - 12
        val h = l.contentH - 10
        val buttonH = if (compact()) 22 else 28
        val gap = 5
        val minimumInfoH = if (compact()) 126 else 142
        val maximumWaveH = if (compact()) 58 else 100
        val availableWaveH = h - buttonH - gap * 2 - minimumInfoH
        val waveH = max(30, min(maximumWaveH, availableWaveH))
        val buttonY = y + waveH + gap
        val buttonW = max(1, (w - gap * 2) / 3)
        val infoY = buttonY + buttonH + gap
        val infoH = max(1, y + h - infoY)
        val inputOffset = max(8, min(if (compact()) 55 else 59, infoH - 94))
        val inputY = infoY + inputOffset
        val outputY = inputY + 23
        val languageY = inputY + 44
        val gainY = infoY + max(0, infoH - 21)
        return AudioLayout(x, y, w, waveH, buttonY, buttonH, gap, buttonW, infoY, infoH, inputY, outputY, languageY, gainY)
    }

    private fun accessLayout(l: Layout): AccessLayout {
        val w = min(330, max(180, l.contentW - 24))
        val h = min(98, max(76, l.contentH - 18))
        val x = l.contentX + (l.contentW - w) / 2
        val y = l.contentY + (l.contentH - h) / 2
        val buttonH = 23
        return AccessLayout(x, y, w, h, x + 10, y + h - buttonH - 9, w - 20, buttonH)
    }

    private fun dictionaryEditorLayout(l: Layout): DictionaryEditorLayout {
        val w = min(430, max(230, l.contentW - 24))
        val h = 164
        val x = l.contentX + (l.contentW - w) / 2
        val y = l.contentY + max(4, (l.contentH - h) / 2)
        return DictionaryEditorLayout(x, y, w, h, y + 96, y + h - 30)
    }

    private fun teamLayout(l: Layout): TeamLayout {
        val x = l.contentX + 6
        val y = l.contentY + 5
        val w = l.contentW - 12
        val gap = 5
        val fieldW = (w - gap) / 2
        val headerH = if (ManagerClientState.canManage()) 133 else 106
        return TeamLayout(x, y, w, headerH, fieldW, x + fieldW + gap, y + 38, y + 64)
    }

    private fun selectedPlayerName(): String {
        val online = ManagerClientState.onlinePlayers()
        if (online.isEmpty()) {
            return ""
        }

        selectedOnlinePlayer = Math.floorMod(selectedOnlinePlayer, online.size)
        return online[selectedOnlinePlayer]
    }

    private fun dictionaryTypeLabel(): String = when (dictionaryEditType) {
        "item" -> "OBJET / INVENTAIRE"
        "entity" -> "ENTITÉ"
        "potion" -> "POTION"
        else -> "BLOC"
    }

    private fun compact(): Boolean = width < 720 || height < 420

    private fun notice(message: String) {
        notice = message
        noticeUntil = System.currentTimeMillis() + 2800L
    }

    private fun trim(text: String, maxWidth: Int): String = when {
        maxWidth <= 8 -> ""
        font.width(text) <= maxWidth -> text
        else -> "${font.plainSubstrByWidth(text, max(1, maxWidth - 8))}…"
    }

    private enum class Tab(val shortLabel: String, val label: String, val compactLabel: String, val title: String, val subtitle: String) {
        DASHBOARD("D", "Accueil", "ACCUEIL", "TABLEAU DE BORD", "Vue d'ensemble du système vocal"),
        AUDIO("S", "Audio", "SON", "LABORATOIRE AUDIO", "Teste le micro, le signal et les haut-parleurs"),
        HUD("U", "HUD", "HUD", "HUD TACTIQUE", "Place et redimensionne chaque ping directement à l'écran"),
        RULES("R", "Règles", "RÈGLES", "RÈGLES DU SERVEUR", "Configure tous les effets de la voix"),
        DICTIONARY("A", "Dico", "DICO", "DICTIONNAIRE", "Tous les blocs, objets, familles et entités"),
        TEAMS("E", "Équipes", "TEAM", "ÉQUIPES & VOIX", "Équipes Minecraft reliées au chat vocal de proximité"),
        TEAM_CHAT("C", "Chat équipe", "CHAT", "CHAT D'ÉQUIPE", "Messages privés, pings et appels de ralliement"),
        HISTORY("H", "Historique", "HIST.", "HISTORIQUE", "Dernières phrases reconnues"),
    }

    private data class Layout(
        val x: Int,
        val y: Int,
        val w: Int,
        val h: Int,
        val sideW: Int,
        val headerH: Int,
        val navH: Int,
        val contentX: Int,
        val contentY: Int,
        val contentW: Int,
        val contentH: Int,
    ) {
        fun right(): Int = x + w

        fun bottom(): Int = y + h
    }

    private data class AccessLayout(
        val x: Int,
        val y: Int,
        val w: Int,
        val h: Int,
        val buttonX: Int,
        val buttonY: Int,
        val buttonW: Int,
        val buttonH: Int,
    )

    private data class AudioLayout(
        val x: Int,
        val y: Int,
        val w: Int,
        val waveH: Int,
        val buttonY: Int,
        val buttonH: Int,
        val gap: Int,
        val buttonW: Int,
        val infoY: Int,
        val infoH: Int,
        val inputY: Int,
        val outputY: Int,
        val languageY: Int,
        val gainY: Int,
    )

    private data class DictionaryEditorLayout(val x: Int, val y: Int, val w: Int, val h: Int, val typeY: Int, val buttonY: Int)

    private data class TeamLayout(
        val x: Int,
        val y: Int,
        val w: Int,
        val headerH: Int,
        val fieldW: Int,
        val playerX: Int,
        val fieldY: Int,
        val buttonY: Int,
    )

    companion object {
        /** Server rules shown as toggles, in display order. */
        private val RULE_FLAGS = intArrayOf(
            ManagerSettingsPayload.BLOCKS,
            ManagerSettingsPayload.INVENTORIES,
            ManagerSettingsPayload.GROUND_ITEMS,
            ManagerSettingsPayload.PASSIVE_ENTITIES,
            ManagerSettingsPayload.HOSTILE_ENTITIES,
            ManagerSettingsPayload.MICROPHONE_ENFORCEMENT,
            ManagerSettingsPayload.ALL_PLAYERS,
        )
        private const val BG = 0xFF070A12.toInt()
        private const val SURFACE = 0xFF101726.toInt()
        private const val SURFACE_2 = 0xFF151F32.toInt()
        private const val BORDER = 0xFF2A3852.toInt()
        private const val PURPLE = 0xFFA285FF.toInt()
        private const val CYAN = 0xFF49DDD3.toInt()
        private const val GREEN = 0xFF5CE69A.toInt()
        private const val RED = 0xFFFF687F.toInt()
        private const val WHITE = 0xFFEEF3FF.toInt()
        private const val MUTED = 0xFF8996AF.toInt()

        private fun buildDictionaryEntries(): List<Array<String>> {
            val result = ArrayList(LanguageItemMatcher.activeDictionaryRows())
            val registry = ArrayList<Array<String>>()
            val seen = HashSet<String>()
            for (block in BuiltInRegistries.BLOCK) {
                val id = BuiltInRegistries.BLOCK.getKey(block)
                if (seen.add("b:$id")) {
                    registry.add(arrayOf(block.name.string, "Bloc · $id"))
                }
            }
            for (item in BuiltInRegistries.ITEM) {
                val id = BuiltInRegistries.ITEM.getKey(item)
                if (seen.add("i:$id")) {
                    registry.add(arrayOf(item.description.string, "Objet · $id"))
                }
            }
            registry.addAll(LanguageItemMatcher.potionDictionaryEntries(Minecraft.getInstance()))
            for (type in BuiltInRegistries.ENTITY_TYPE) {
                val id = BuiltInRegistries.ENTITY_TYPE.getKey(type)
                if (id != ResourceLocation.fromNamespaceAndPath("minecraft", "player")) {
                    registry.add(arrayOf(type.description.string, "Entité · $id"))
                }
            }
            registry.sortBy { it[0].lowercase(Locale.FRENCH) }
            result.addAll(registry)
            return result
        }

        private fun inside(mx: Double, my: Double, x: Int, y: Int, w: Int, h: Int): Boolean =
            mx >= x && mx < x + w && my >= y && my < y + h

        private fun panel(context: GuiGraphics, x: Int, y: Int, w: Int, h: Int, fill: Int, border: Int) {
            if (w > 1 && h > 1) {
                context.fill(x, y, x + w, y + h, border)
                context.fill(x + 1, y + 1, x + w - 1, y + h - 1, fill)
            }
        }
    }
}
