package me.oddlyoko.vocaboom.content

import com.mojang.serialization.MapCodec
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.HorizontalDirectionalBlock
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.IntegerProperty
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape

class ClaimStandardBlock(settings: BlockBehaviour.Properties) : HorizontalDirectionalBlock(settings) {
    init {
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(TIER, 1))
    }

    override fun codec(): MapCodec<out HorizontalDirectionalBlock> = CODEC

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState? =
        if (!context.level.getBlockState(context.clickedPos.above()).canBeReplaced()) {
            null
        } else {
            defaultBlockState().setValue(FACING, context.horizontalDirection.opposite).setValue(TIER, 1)
        }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(FACING, TIER)
    }

    override fun getShape(state: BlockState, world: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape =
        if (state.getValue(FACING).axis == Direction.Axis.X) OUTLINE_EAST_WEST else OUTLINE_NORTH_SOUTH

    override fun getCollisionShape(state: BlockState, world: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape =
        COLLISION_SHAPE

    companion object {
        val CODEC: MapCodec<ClaimStandardBlock> = simpleCodec(::ClaimStandardBlock)
        val TIER: IntegerProperty = IntegerProperty.create("tier", 1, 3)
        private val COLLISION_SHAPE: VoxelShape = Shapes.or(
            Block.box(1.0, 0.0, 1.0, 15.0, 3.0, 15.0),
            Block.box(3.0, 3.0, 3.0, 13.0, 5.0, 13.0),
            Block.box(7.0, 5.0, 7.0, 9.0, 16.0, 9.0),
        )
        private val OUTLINE_NORTH_SOUTH: VoxelShape = Shapes.or(
            COLLISION_SHAPE,
            Block.box(7.0, 16.0, 7.0, 9.0, 32.0, 9.0),
            Block.box(-5.0, 25.0, 7.0, 21.0, 29.0, 9.0),
        )
        private val OUTLINE_EAST_WEST: VoxelShape = Shapes.or(
            COLLISION_SHAPE,
            Block.box(7.0, 16.0, 7.0, 9.0, 32.0, 9.0),
            Block.box(7.0, 25.0, -5.0, 9.0, 29.0, 21.0),
        )
    }
}
