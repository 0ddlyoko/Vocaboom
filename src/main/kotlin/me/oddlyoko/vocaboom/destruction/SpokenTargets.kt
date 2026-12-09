package me.oddlyoko.vocaboom.destruction

import me.oddlyoko.vocaboom.Vocaboom
import me.oddlyoko.vocaboom.config.VocaboomConfig
import me.oddlyoko.vocaboom.dictionary.ServerFamilies
import me.oddlyoko.vocaboom.network.ManagerSettingsPayload.Companion.ALL_PLAYERS
import me.oddlyoko.vocaboom.network.ManagerSettingsPayload.Companion.BLOCKS
import me.oddlyoko.vocaboom.network.ManagerSettingsPayload.Companion.DROP_CONTENTS
import me.oddlyoko.vocaboom.network.ManagerSettingsPayload.Companion.GROUND_ITEMS
import me.oddlyoko.vocaboom.network.ManagerSettingsPayload.Companion.HOSTILE_ENTITIES
import me.oddlyoko.vocaboom.network.ManagerSettingsPayload.Companion.INVENTORIES
import me.oddlyoko.vocaboom.network.ManagerSettingsPayload.Companion.PASSIVE_ENTITIES
import me.oddlyoko.vocaboom.network.SpokenItemPayload
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerPlayer
import net.minecraft.tags.TagKey
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntitySpawnReason
import net.minecraft.world.entity.EntityTypes
import net.minecraft.world.entity.MobCategory
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.entity.EntityTypeTest

/**
 * Turns a spoken target into removals, honouring the server rules. A `family` target `vocaboom:<name>` is the block tag
 * and item tag `vocaboom:<name>` (see `data/vocaboom/tags`), unless a family of that name was edited in game
 * ([ServerFamilies]), which then wins.
 */
object SpokenTargets {
    /** Hostile mobs within this many blocks of the speaker are removed by their name. */
    const val HOSTILE_TRIGGER_RADIUS = 6

    /** Resolves what the speaker named and removes it according to the server rules. */
    fun handle(player: ServerPlayer, payload: SpokenItemPayload) {
        val id = Identifier.tryParse(payload.targetId) ?: return
        when (payload.targetType) {
            "entity" -> handleSpokenEntity(player, id)
            "potion" -> handleSpokenPotion(player, id)
            else -> {
                val targetItems: Set<Item>
                val targetBlocks: Set<Block>
                if (payload.targetType == "family") {
                    if (id.namespace != Vocaboom.MOD_ID) {
                        return
                    }
                    val edited = ServerFamilies.resolve(id.path)
                    if (edited != null) {
                        targetBlocks = edited.first
                        targetItems = edited.second
                    } else {
                        targetBlocks = BuiltInRegistries.BLOCK.getTagOrEmpty(TagKey.create(Registries.BLOCK, id)).mapTo(LinkedHashSet()) { it.value() }
                        targetItems = VariantFamilies.itemsForBlocks(targetBlocks) +
                            BuiltInRegistries.ITEM.getTagOrEmpty(TagKey.create(Registries.ITEM, id)).map { it.value() }
                    }
                } else if (payload.targetType == "item" && BuiltInRegistries.ITEM.containsKey(id)) {
                    val item = BuiltInRegistries.ITEM.getValue(id)
                    targetItems = VariantFamilies.expand(item)
                    targetBlocks = VariantFamilies.blocksForItems(targetItems)
                } else {
                    if (payload.targetType != "block" || !BuiltInRegistries.BLOCK.containsKey(id)) {
                        return
                    }
                    targetBlocks = VariantFamilies.expand(BuiltInRegistries.BLOCK.getValue(id))
                    targetItems = VariantFamilies.itemsForBlocks(targetBlocks)
                }
                removeInventoriesAndGroundItems(player, targetItems)
                if (targetBlocks.isNotEmpty() && VocaboomConfig.enabled(BLOCKS)) {
                    LoadedChunkPurgeManager.schedule(player.level().server, player, targetBlocks, VocaboomConfig.chunkRadius(), VocaboomConfig.enabled(ALL_PLAYERS), VocaboomConfig.enabled(DROP_CONTENTS))
                }
            }
        }
    }

    private fun handleSpokenEntity(player: ServerPlayer, id: Identifier) {
        if (!BuiltInRegistries.ENTITY_TYPE.containsKey(id) || BuiltInRegistries.ENTITY_TYPE.getValue(id) == EntityTypes.PLAYER) {
            return
        }
        val type = BuiltInRegistries.ENTITY_TYPE.getValue(id)
        val world = player.level()
        val entityRadius = VocaboomConfig.entityRadius()
        if (type.category == MobCategory.MONSTER) {
            if (VocaboomConfig.enabled(HOSTILE_ENTITIES)) {
                val hostileRadiusSquared = (HOSTILE_TRIGGER_RADIUS * HOSTILE_TRIGGER_RADIUS).toDouble()
                val nearbyHostiles = world.getEntities(EntityTypeTest.forClass(Entity::class.java)) { entity: Entity ->
                    entity.type == type && entity.isAlive && entity.distanceToSqr(player) <= hostileRadiusSquared
                }
                if (nearbyHostiles.isNotEmpty()) {
                    val anchor = nearbyHostiles.minBy { it.distanceToSqr(player) }
                    repeat(VocaboomConfig.hostileSpawnCount()) {
                        val position = anchor.blockPosition().offset(player.random.nextInt(5) - 2, 0, player.random.nextInt(5) - 2)
                        type.spawn(world, position, EntitySpawnReason.TRIGGERED)
                    }
                }
            }
        } else if (VocaboomConfig.enabled(PASSIVE_ENTITIES)) {
            val radiusSquared = (entityRadius * entityRadius).toDouble()
            val entities = world.getEntities(EntityTypeTest.forClass(Entity::class.java)) { entity: Entity ->
                entity.type == type && entity.isAlive && entity.distanceToSqr(player) <= radiusSquared
            }
            for (entity in entities) {
                entity.discard()
            }
        }
    }

    private fun handleSpokenPotion(player: ServerPlayer, requestedId: Identifier) {
        val familyId = VariantFamilies.potionFamilyId(requestedId)
        val potionRegistry = player.level().server.registryAccess().lookupOrThrow(Registries.POTION)
        if (potionRegistry.get(familyId).isEmpty) {
            return
        }
        removeMatchingStacks(player) { stack ->
            val contents = stack.get(DataComponents.POTION_CONTENTS)
            contents != null && contents.potion().isPresent &&
                contents.potion().get().unwrapKey().map { key -> VariantFamilies.potionFamilyId(key.identifier()) == familyId }.orElse(false)
        }
    }

    private fun removeInventoriesAndGroundItems(initiator: ServerPlayer, items: Set<Item>) {
        removeMatchingStacks(initiator) { stack -> stack.item in items }
        if (VocaboomConfig.enabled(INVENTORIES) && Items.ENDER_CHEST in items) {
            for (player in affectedPlayers(initiator)) {
                player.enderChestInventory.clearContent()
            }
        }
    }

    /** The speaker only, or every online player when the "all players" rule is on. */
    private fun affectedPlayers(initiator: ServerPlayer): List<ServerPlayer> =
        if (VocaboomConfig.enabled(ALL_PLAYERS)) initiator.level().server.playerList.players else listOf(initiator)

    /**
     * Clears matching stacks from the affected inventories and discards matching ground items: in every dimension
     * when the "all players" rule is on, otherwise only within the entity radius around the speaker.
     */
    private fun removeMatchingStacks(initiator: ServerPlayer, matches: (ItemStack) -> Boolean) {
        if (VocaboomConfig.enabled(INVENTORIES)) {
            for (player in affectedPlayers(initiator)) {
                var changed = false
                for (slot in 0 until player.inventory.containerSize) {
                    if (matches(player.inventory.getItem(slot))) {
                        player.inventory.setItem(slot, ItemStack.EMPTY)
                        changed = true
                    }
                }
                if (changed) {
                    player.containerMenu.broadcastChanges()
                }
            }
        }
        if (!VocaboomConfig.enabled(GROUND_ITEMS)) {
            return
        }
        if (VocaboomConfig.enabled(ALL_PLAYERS)) {
            for (world in initiator.level().server.allLevels) {
                for (entity in world.getEntities(EntityTypeTest.forClass(ItemEntity::class.java)) { entity: ItemEntity -> matches(entity.item) }) {
                    entity.discard()
                }
            }
        } else {
            val radiusSquared = VocaboomConfig.entityRadius().let { (it * it).toDouble() }
            val nearby = initiator.level().getEntities(EntityTypeTest.forClass(ItemEntity::class.java)) { entity: ItemEntity ->
                matches(entity.item) && entity.distanceToSqr(initiator) <= radiusSquared
            }
            for (entity in nearby) {
                entity.discard()
            }
        }
    }
}
