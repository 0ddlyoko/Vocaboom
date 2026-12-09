package me.oddlyoko.vocaboom.client.screen

import com.mojang.blaze3d.platform.InputConstants
import me.oddlyoko.vocaboom.client.hud.HudPreferences
import me.oddlyoko.vocaboom.client.hud.TeamBaseHud
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import kotlin.math.max
import kotlin.math.min

internal class HudEditorScreen(private val parent: Screen) : Screen(Component.literal("Éditeur du HUD")) {
    private var selected = HudPreferences.Element.RALLY
    private var dragging: HudPreferences.Element? = null
    private var dragOffsetX = 0.0
    private var dragOffsetY = 0.0
    private var grid = true

    override fun isPauseScreen(): Boolean = false

    override fun extractBlurredBackground(context: GuiGraphicsExtractor) {}

    override fun extractRenderState(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        super.extractRenderState(context, mouseX, mouseY, delta)
        if (grid) {
            drawGrid(context)
        }
        for (element in HudPreferences.Element.entries) {
            TeamBaseHud.renderEditorPreview(context, element, element == selected)
        }
        drawTopBar(context, mouseX, mouseY)
        drawBottomBar(context, mouseX, mouseY)
    }

    private fun drawGrid(context: GuiGraphicsExtractor) {
        val gridColor = 406801767
        val strongColor = 809454951
        val bottom = height - bottomHeight()
        for (x in width / 2 until width step 20) {
            context.fill(x, 34, x + 1, bottom, if (x == width / 2) strongColor else gridColor)
        }
        for (x in width / 2 - 20 downTo 1 step 20) {
            context.fill(x, 34, x + 1, bottom, gridColor)
        }
        for (y in height / 2 until bottom step 20) {
            context.fill(0, y, width, y + 1, if (y == height / 2) strongColor else gridColor)
        }
        for (y in height / 2 - 20 downTo 35 step 20) {
            context.fill(0, y, width, y + 1, gridColor)
        }
    }

    private fun drawTopBar(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        context.fill(0, 0, width, 34, BAR)
        context.fill(0, 33, width, 34, PURPLE)
        context.text(font, "ÉDITEUR HUD", 10, 7, WHITE)
        context.text(font, "Glissez un élément · molette = taille · clic droit = afficher/masquer", 10, 20, MUTED)
        drawButton(context, max(6, width - 166), 7, 76, 20, if (grid) "GRILLE ON" else "GRILLE OFF", mouseX, mouseY, CYAN)
        drawButton(context, max(86, width - 84), 7, 76, 20, "TERMINÉ", mouseX, mouseY, PURPLE)
    }

    private fun drawBottomBar(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val layout = bottomLayout()
        context.fill(0, layout.y, width, height, BAR)
        context.fill(0, layout.y, width, layout.y + 1, PURPLE)
        var x = layout.moduleX
        val gap = 3
        for (element in HudPreferences.Element.entries) {
            val active = element == selected
            drawButton(context, x, layout.moduleY, layout.moduleW, 22, element.label, mouseX, mouseY, if (active) element.color else BORDER)
            x += layout.moduleW + gap
        }
        val setting = HudPreferences.get(selected)
        val controlsX = layout.controlsX
        val controlsY = layout.controlsY
        drawButton(context, controlsX, controlsY, 42, 22, "−", mouseX, mouseY, CYAN)
        context.centeredText(font, "${Math.round(setting.scale * 100.0f)}%", controlsX + 69, controlsY + 7, WHITE)
        drawButton(context, controlsX + 96, controlsY, 42, 22, "+", mouseX, mouseY, CYAN)
        drawButton(
            context, controlsX + 143, controlsY, 76, 22, if (setting.visible) "VISIBLE" else "MASQUÉ",
            mouseX, mouseY, if (setting.visible) selected.color else MUTED,
        )
        drawButton(context, controlsX + 224, controlsY, 69, 22, "RESET", mouseX, mouseY, PURPLE)
    }

    private fun drawButton(context: GuiGraphicsExtractor, x: Int, y: Int, w: Int, h: Int, label: String, mouseX: Int, mouseY: Int, accent: Int) {
        val hover = inside(mouseX.toDouble(), mouseY.toDouble(), x, y, w, h)
        context.fill(x, y, x + w, y + h, if (hover) SURFACE else -1206905050)
        context.fill(x, y + h - 1, x + w, y + h, if (hover) accent else BORDER)
        context.centeredText(font, trim(label, w - 6), x + w / 2, y + max(6, (h - 8) / 2), if (hover) accent else WHITE)
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        val mouseX = event.x()
        val mouseY = event.y()
        val button = event.button()
        if (inside(mouseX, mouseY, max(6, width - 166), 7, 76, 20)) {
            if (button == InputConstants.MOUSE_BUTTON_LEFT) {
                grid = !grid
            }
            return true
        }
        if (inside(mouseX, mouseY, max(86, width - 84), 7, 76, 20)) {
            if (button == InputConstants.MOUSE_BUTTON_LEFT) {
                onClose()
            }
            return true
        }
        val layout = bottomLayout()
        var x = layout.moduleX
        val gap = 3
        for (element in HudPreferences.Element.entries) {
            if (inside(mouseX, mouseY, x, layout.moduleY, layout.moduleW, 22)) {
                if (button == InputConstants.MOUSE_BUTTON_LEFT) {
                    selected = element
                }
                return true
            }
            x += layout.moduleW + gap
        }
        val controlsX = layout.controlsX
        val controlsY = layout.controlsY
        if (inside(mouseX, mouseY, controlsX, controlsY, 42, 22)) {
            if (button == InputConstants.MOUSE_BUTTON_LEFT) {
                adjustScale(-0.05f)
            }
            return true
        }
        if (inside(mouseX, mouseY, controlsX + 96, controlsY, 42, 22)) {
            if (button == InputConstants.MOUSE_BUTTON_LEFT) {
                adjustScale(0.05f)
            }
            return true
        }
        if (inside(mouseX, mouseY, controlsX + 143, controlsY, 76, 22)) {
            if (button == InputConstants.MOUSE_BUTTON_LEFT) {
                toggleSelected()
            }
            return true
        }
        if (inside(mouseX, mouseY, controlsX + 224, controlsY, 69, 22)) {
            if (button == InputConstants.MOUSE_BUTTON_LEFT) {
                HudPreferences.reset(selected)
            }
            return true
        }
        for (element in HudPreferences.Element.entries.reversed()) {
            val bounds = TeamBaseHud.editorBounds(element)
            if (bounds.contains(mouseX, mouseY)) {
                selected = element
                if (button == InputConstants.MOUSE_BUTTON_RIGHT) {
                    toggleSelected()
                } else if (button == InputConstants.MOUSE_BUTTON_LEFT) {
                    dragging = element
                    dragOffsetX = mouseX - bounds.centerX
                    dragOffsetY = mouseY - bounds.centerY
                }
                return true
            }
        }
        return super.mouseClicked(event, doubleClick)
    }

    override fun mouseDragged(event: MouseButtonEvent, deltaX: Double, deltaY: Double): Boolean {
        val element = dragging
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && element != null) {
            val x = ((event.x() - dragOffsetX) / max(1.0, width.toDouble())).toFloat()
            val y = ((event.y() - dragOffsetY) / max(1.0, height.toDouble())).toFloat()
            HudPreferences.setPosition(element, x, y)
            return true
        }
        return super.mouseDragged(event, deltaX, deltaY)
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && dragging != null) {
            dragging = null
            HudPreferences.save()
            return true
        }
        return super.mouseReleased(event)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, horizontalAmount: Double, verticalAmount: Double): Boolean {
        if (verticalAmount != 0.0) {
            adjustScale(if (verticalAmount > 0.0) 0.05f else -0.05f)
            return true
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount)
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        val keyCode = event.key()
        if (keyCode == InputConstants.KEY_R) {
            HudPreferences.reset(selected)
            return true
        }
        if (keyCode == InputConstants.KEY_V) {
            toggleSelected()
            return true
        }
        val step = if (event.hasShiftDown()) 0.001f else 0.005f
        val setting = HudPreferences.get(selected)
        if (keyCode != InputConstants.KEY_LEFT && keyCode != InputConstants.KEY_RIGHT && keyCode != InputConstants.KEY_UP && keyCode != InputConstants.KEY_DOWN) {
            return super.keyPressed(event)
        }
        val x = setting.x + when (keyCode) {
            InputConstants.KEY_LEFT -> -step
            InputConstants.KEY_RIGHT -> step
            else -> 0.0f
        }
        val y = setting.y + when (keyCode) {
            InputConstants.KEY_UP -> -step
            InputConstants.KEY_DOWN -> step
            else -> 0.0f
        }
        HudPreferences.setPosition(selected, x, y)
        HudPreferences.save()
        return true
    }

    override fun onClose() {
        HudPreferences.save()
        minecraft.gui.setScreen(parent)
    }

    private fun adjustScale(amount: Float) {
        HudPreferences.setScale(selected, HudPreferences.get(selected).scale + amount)
    }

    private fun toggleSelected() {
        val setting = HudPreferences.get(selected)
        HudPreferences.setVisible(selected, !setting.visible)
    }

    private fun bottomHeight(): Int = if (width < 600) 66 else 38

    private fun bottomLayout(): BottomLayout {
        val y = height - bottomHeight()
        val gap = 3
        val count = HudPreferences.Element.entries.size
        if (width < 600) {
            val moduleX = 7
            val moduleW = max(42, (width - 14 - gap * (count - 1)) / count)
            val controlsX = max(3, (width - 293) / 2)
            return BottomLayout(y, moduleX, y + 7, moduleW, controlsX, y + 36)
        }
        val moduleX = 7
        val available = width - 312
        val moduleW = max(42, min(112, (available - gap * (count - 1)) / count))
        val modulesRight = moduleX + count * moduleW + gap * (count - 1)
        val controlsX = max(modulesRight + 4, width - 300)
        return BottomLayout(y, moduleX, y + 8, moduleW, controlsX, y + 8)
    }

    private fun trim(text: String, maxWidth: Int): String =
        if (font.width(text) <= maxWidth) text else "${font.plainSubstrByWidth(text, max(1, maxWidth - 8))}…"

    private data class BottomLayout(val y: Int, val moduleX: Int, val moduleY: Int, val moduleW: Int, val controlsX: Int, val controlsY: Int)

    companion object {
        private const val BAR = -402191854
        private const val SURFACE = -401268942
        private const val BORDER = -13352097
        private const val PURPLE = -6126081
        private const val CYAN = -11936301
        private const val WHITE = -1117185
        private const val MUTED = -7760209

        private fun inside(mouseX: Double, mouseY: Double, x: Int, y: Int, w: Int, h: Int): Boolean =
            mouseX >= x.toDouble() && mouseX < (x + w).toDouble() && mouseY >= y.toDouble() && mouseY < (y + h).toDouble()
    }
}
