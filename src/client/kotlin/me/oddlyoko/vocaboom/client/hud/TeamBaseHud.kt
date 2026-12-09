package me.oddlyoko.vocaboom.client.hud

import me.oddlyoko.vocaboom.client.ManagerClientState
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.util.Mth
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.sqrt

internal object TeamBaseHud {
    private const val WHITE = -722945
    private const val MUTED = -5655352
    private const val TEAMMATE = -10311425
    private const val DANGER = -45721
    private const val ENEMY = -27073
    private const val RESOURCE = -11149174
    private const val RALLY = -49290
    private const val INTRUSION = -11702

    internal fun render(context: GuiGraphicsExtractor) {
        val client = Minecraft.getInstance()
        val player = client.player
        val level = client.level
        if (player == null || level == null || client.gui.hud.isHidden()) {
            return
        }
        val team = ManagerClientState.teamForPlayer(player.gameProfile.name) ?: return
        val dimension = level.dimension().identifier().toString()
        val pings = ManagerClientState.activePings()
        val rally = pings.lastOrNull { it.persistent }
        val currentPing = pings.lastOrNull { !it.persistent }
        if (rally != null) {
            val author = if (rally.sender.isBlank()) "ÉQUIPE" else rally.sender
            renderTarget(
                context, client, HudPreferences.Element.RALLY,
                Target("RALLIEMENT · $author", rally.dimension, rally.x.toDouble(), rally.y.toDouble(), rally.z.toDouble(), RALLY),
                dimension,
            )
        }
        val base = team.base
        if (base != null) {
            renderTarget(
                context, client, HudPreferences.Element.BASE,
                Target(
                    "BASE · ${team.name}", base.dimension, base.x.toDouble(), base.y.toDouble(), base.z.toDouble(),
                    HudPreferences.Element.BASE.color,
                ),
                dimension,
            )
        }
        if (currentPing != null) {
            renderTarget(
                context, client, HudPreferences.Element.PING,
                Target(
                    "PING ${currentPing.type}", currentPing.dimension,
                    currentPing.x.toDouble(), currentPing.y.toDouble(), currentPing.z.toDouble(),
                    pingColor(currentPing.type),
                ),
                dimension,
            )
        }
        closestTeammate(client, team)?.let { member ->
            renderTarget(
                context, client, HudPreferences.Element.TEAMMATE,
                Target(
                    "${member.name} · ${max(0, Math.round(member.health))}♥", member.dimension,
                    member.x, member.y, member.z, TEAMMATE,
                ),
                dimension,
            )
        }
    }

    internal fun renderEditorPreview(context: GuiGraphicsExtractor, element: HudPreferences.Element, selected: Boolean): HudBounds {
        val client = Minecraft.getInstance()
        val setting = HudPreferences.get(element)
        val text = when (element) {
            HudPreferences.Element.RALLY -> "RALLIEMENT · Alex · 128 m · ↑ 6 m"
            HudPreferences.Element.BASE -> "BASE · ÉQUIPE · 477 m"
            HudPreferences.Element.PING -> "PING RESSOURCE · 42 m"
            HudPreferences.Element.TEAMMATE -> "Steve · 18♥ · 24 m"
        }
        val color = if (setting.visible) element.color else withAlpha(element.color, 114)
        val bounds = bounds(client, setting, client.font.width(text) + 17, 11)
        if (selected) {
            drawSelection(context, bounds, element.color)
        }
        drawLine(context, client, bounds.centerX, bounds.centerY, setting.scale, text, color, if (setting.visible) "▲" else "◇")
        return bounds
    }

    internal fun editorBounds(element: HudPreferences.Element): HudBounds {
        val client = Minecraft.getInstance()
        val text = when (element) {
            HudPreferences.Element.RALLY -> "RALLIEMENT · Alex · 128 m · ↑ 6 m"
            HudPreferences.Element.BASE -> "BASE · ÉQUIPE · 477 m"
            HudPreferences.Element.PING -> "PING RESSOURCE · 42 m"
            HudPreferences.Element.TEAMMATE -> "Steve · 18♥ · 24 m"
        }
        return bounds(client, HudPreferences.get(element), client.font.width(text) + 17, 11)
    }

    private fun renderTarget(
        context: GuiGraphicsExtractor,
        client: Minecraft,
        element: HudPreferences.Element,
        target: Target,
        currentDimension: String,
    ) {
        val setting = HudPreferences.get(element)
        if (!setting.visible) {
            return
        }
        val sameDimension = currentDimension == target.dimension
        val text = if (sameDimension) {
            val player = client.player!!
            val dx = target.x + 0.5 - player.x
            val dz = target.z + 0.5 - player.z
            val distance = Math.round(sqrt(dx * dx + dz * dz)).toInt()
            val vertical = Math.round(target.y - player.y).toInt()
            val height = when {
                vertical == 0 -> ""
                vertical > 0 -> " · ↑ $vertical m"
                else -> " · ↓ ${-vertical} m"
            }
            "${target.label} · $distance m$height"
        } else {
            "${target.label} · AUTRE DIMENSION"
        }
        val logicalWidth = client.font.width(text) + 17
        val bounds = bounds(client, setting, logicalWidth, 11)
        if (sameDimension) {
            drawTargetLine(context, client, bounds.centerX, bounds.centerY, setting.scale, text, target.color, target.x, target.z)
        } else {
            drawLine(context, client, bounds.centerX, bounds.centerY, setting.scale, text, MUTED, "◇")
        }
    }

    private fun bounds(client: Minecraft, setting: HudPreferences.Setting, logicalWidth: Int, logicalHeight: Int): HudBounds {
        val screenWidth = client.window.guiScaledWidth
        val screenHeight = client.window.guiScaledHeight
        val width = max(1, Math.round(logicalWidth.toFloat() * setting.scale))
        val height = max(1, Math.round(logicalHeight.toFloat() * setting.scale))
        val wantedX = Math.round(screenWidth.toFloat() * setting.x)
        val wantedY = Math.round(screenHeight.toFloat() * setting.y)
        val centerX = Mth.clamp(wantedX, width / 2 + 2, max(width / 2 + 2, screenWidth - width / 2 - 2))
        val centerY = Mth.clamp(wantedY, height / 2 + 2, max(height / 2 + 2, screenHeight - height / 2 - 2))
        return HudBounds(centerX - width / 2, centerY - height / 2, width, height, centerX, centerY)
    }

    private fun drawTargetLine(
        context: GuiGraphicsExtractor,
        client: Minecraft,
        centerX: Int,
        centerY: Int,
        scale: Float,
        text: String,
        color: Int,
        targetX: Double,
        targetZ: Double,
    ) {
        val logicalWidth = client.font.width(text) + 17
        context.pose().pushMatrix()
        context.pose().translate(centerX.toFloat(), centerY.toFloat())
        context.pose().scale(scale, scale)
        val left = -logicalWidth / 2
        context.fill(left, -5, left + 2, 6, color)
        drawArrow(context, client, left + 9, 0, targetX, targetZ, color)
        context.text(client.font, text, left + 16, -4, WHITE)
        context.pose().popMatrix()
    }

    private fun drawLine(
        context: GuiGraphicsExtractor,
        client: Minecraft,
        centerX: Int,
        centerY: Int,
        scale: Float,
        text: String,
        color: Int,
        icon: String,
    ) {
        val logicalWidth = client.font.width(text) + 17
        context.pose().pushMatrix()
        context.pose().translate(centerX.toFloat(), centerY.toFloat())
        context.pose().scale(scale, scale)
        val left = -logicalWidth / 2
        context.fill(left, -5, left + 2, 6, color)
        context.centeredText(client.font, icon, left + 9, -4, color)
        context.text(client.font, text, left + 16, -4, if (color == MUTED) MUTED else WHITE)
        context.pose().popMatrix()
    }

    private fun drawSelection(context: GuiGraphicsExtractor, bounds: HudBounds, color: Int) {
        val x = bounds.x - 4
        val y = bounds.y - 4
        val right = bounds.x + bounds.w + 4
        val bottom = bounds.y + bounds.h + 4
        context.fill(x, y, right, y + 1, color)
        context.fill(x, bottom - 1, right, bottom, color)
        context.fill(x, y, x + 1, bottom, color)
        context.fill(right - 1, y, right, bottom, color)
        context.fill(x + 1, y + 1, right - 1, bottom - 1, 370153508)
    }

    private fun closestTeammate(client: Minecraft, team: ManagerClientState.TeamEntry): ManagerClientState.OnlineMember? {
        val self = client.player!!.gameProfile.name
        return team.onlineMembers
            .filter { !it.name.equals(self, ignoreCase = true) }
            .minByOrNull { distanceSquared(client, it) }
    }

    private fun distanceSquared(client: Minecraft, member: ManagerClientState.OnlineMember): Double {
        if (client.level!!.dimension().identifier().toString() != member.dimension) {
            return Double.MAX_VALUE
        }
        val player = client.player!!
        val dx = member.x - player.x
        val dz = member.z - player.z
        return dx * dx + dz * dz
    }

    private fun drawArrow(context: GuiGraphicsExtractor, client: Minecraft, x: Int, y: Int, targetX: Double, targetZ: Double, color: Int) {
        val player = client.player!!
        val dx = targetX + 0.5 - player.x
        val dz = targetZ + 0.5 - player.z
        val targetYaw = Math.toDegrees(atan2(-dx, dz)).toFloat()
        val relativeYaw = Mth.wrapDegrees(targetYaw - player.yRot)
        context.pose().pushMatrix()
        context.pose().translate(x.toFloat(), y.toFloat())
        context.pose().rotate(relativeYaw * Mth.DEG_TO_RAD)
        context.centeredText(client.font, "▲", 0, -4, color)
        context.pose().popMatrix()
    }

    private fun pingColor(type: String): Int = when (type) {
        "DANGER" -> DANGER
        "ENNEMI" -> ENEMY
        "RESSOURCE" -> RESOURCE
        "INTRUSION" -> INTRUSION
        "RASSEMBLEMENT" -> RALLY
        else -> WHITE
    }

    private fun withAlpha(color: Int, alpha: Int): Int = (color and 0xFFFFFF) or (alpha shl 24)

    internal data class HudBounds(val x: Int, val y: Int, val w: Int, val h: Int, val centerX: Int, val centerY: Int) {
        internal fun contains(mouseX: Double, mouseY: Double): Boolean =
            mouseX >= (x - 5).toDouble() && mouseX <= (x + w + 5).toDouble() &&
                mouseY >= (y - 5).toDouble() && mouseY <= (y + h + 5).toDouble()
    }

    private data class Target(val label: String, val dimension: String, val x: Double, val y: Double, val z: Double, val color: Int)
}
