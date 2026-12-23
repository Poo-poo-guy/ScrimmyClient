package com.scrimmy.client.basefinding;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

public final class NaturalUpdateFilter {
    private static final Direction[] DIRECTIONS = Direction.values();

    private NaturalUpdateFilter() {}

    public static boolean ignores(BlockState before, BlockState after, BlockPos pos, BlockGetter level) {
        Block oldBlock = before.getBlock(), newBlock = after.getBlock();
        if (before == after || oldBlock instanceof LiquidBlock || newBlock instanceof LiquidBlock
                || before.is(Blocks.BUBBLE_COLUMN) || after.is(Blocks.BUBBLE_COLUMN)
                || before.getFluidState() != after.getFluidState()) return true;

        if (oldBlock instanceof BaseFireBlock && (after.isAir() || newBlock instanceof BaseFireBlock)
                || before.isAir() && newBlock instanceof BaseFireBlock) return true;
        if (oldBlock instanceof AbstractCauldronBlock && newBlock instanceof AbstractCauldronBlock) return true;
        if (oldBlock == newBlock) {
            if (plant(before) || oldBlock instanceof LeavesBlock || before.is(BlockTags.SAPLINGS)
                    || snowOrIce(before) || before.is(Blocks.FARMLAND) || before.is(Blocks.SCULK_VEIN)
                    || before.is(Blocks.SCULK_CATALYST) || before.hasProperty(BlockStateProperties.SNOWY)) return true;
            if (oldBlock instanceof StairBlock)
                return before.setValue(StairBlock.SHAPE, after.getValue(StairBlock.SHAPE)) == after;
            if (oldBlock instanceof FenceGateBlock)
                return before.setValue(FenceGateBlock.IN_WALL, after.getValue(FenceGateBlock.IN_WALL)) == after;
            if (oldBlock instanceof CrossCollisionBlock || oldBlock instanceof WallBlock) {
                for (var entry : before.getValues().entrySet()) {
                    if (entry.getValue().equals(after.getValues().get(entry.getKey()))) continue;
                    switch (entry.getKey().getName()) {
                        case "north", "south", "east", "west", "up" -> { }
                        default -> { return false; }
                    }
                }
                return true;
            }
            return false;
        }

        if (before.is(BlockTags.SAPLINGS) && (after.is(BlockTags.LOGS) || newBlock instanceof LeavesBlock)) return true;
        if (after.isAir() && oldBlock instanceof LeavesBlock)
            return before.hasProperty(BlockStateProperties.PERSISTENT) && !before.getValue(BlockStateProperties.PERSISTENT)
                    && before.hasProperty(BlockStateProperties.DISTANCE) && before.getValue(BlockStateProperties.DISTANCE) == 7;
        if (after.isAir() && snowOrIce(before)) return true;
        if (before.isAir() && (after.is(Blocks.SNOW) || after.is(Blocks.FROSTED_ICE))) return true;
        if (before.is(Blocks.DIRT) && (after.is(Blocks.GRASS_BLOCK) || after.is(Blocks.MYCELIUM))) return true;
        if (after.is(Blocks.DIRT) && (before.is(Blocks.GRASS_BLOCK) || before.is(Blocks.MYCELIUM)
                || before.is(Blocks.FARMLAND))) return true;
        if ((!before.isAir() && after.is(Blocks.SCULK)) || after.is(Blocks.SCULK_VEIN)
                || ((after.is(Blocks.SCULK_SENSOR) || after.is(Blocks.SCULK_SHRIEKER)) && before.isAir()
                    && level.getBlockState(pos.below()).is(Blocks.SCULK))) return true;
        if ((oldBlock instanceof GrowingPlantBlock && newBlock instanceof GrowingPlantBlock)
                || (before.is(Blocks.BAMBOO_SAPLING) && after.is(Blocks.BAMBOO))
                || (before.is(Blocks.CHORUS_FLOWER) && after.is(Blocks.CHORUS_PLANT))) return true;
        if (after.isAir() && plant(before) && level instanceof net.minecraft.world.level.LevelReader world)
            return !before.canSurvive(world, pos);
        if (!before.isAir()) return false;
        if (newBlock instanceof LeavesBlock && after.hasProperty(BlockStateProperties.PERSISTENT))
            return !after.getValue(BlockStateProperties.PERSISTENT);
        if (!plant(after) || crop(after) || after.is(Blocks.BAMBOO_SAPLING)) return false;
        for (Direction direction : DIRECTIONS) {
            BlockState neighbor = level.getBlockState(pos.relative(direction));
            if (neighbor.is(newBlock)
                    || newBlock instanceof GrowingPlantBlock && neighbor.getBlock() instanceof GrowingPlantBlock
                    || after.is(Blocks.CHORUS_FLOWER) && neighbor.is(Blocks.CHORUS_PLANT)
                    || after.is(Blocks.CACTUS_FLOWER) && neighbor.is(Blocks.CACTUS)) return true;
        }
        return false;
    }

    private static boolean plant(BlockState state) {
        Block block = state.getBlock();
        return block instanceof GrowingPlantBlock || block instanceof VineBlock || crop(state)
                || block instanceof ChorusPlantBlock || block instanceof ChorusFlowerBlock
                || state.is(Blocks.BAMBOO) || state.is(Blocks.BAMBOO_SAPLING) || state.is(Blocks.SUGAR_CANE)
                || state.is(Blocks.CACTUS) || state.is(Blocks.CACTUS_FLOWER);
    }

    private static boolean crop(BlockState state) {
        return state.getBlock() instanceof CropBlock || state.is(BlockTags.CROPS)
                || state.is(Blocks.NETHER_WART) || state.is(Blocks.COCOA) || state.is(Blocks.SWEET_BERRY_BUSH);
    }

    private static boolean snowOrIce(BlockState state) {
        return state.is(Blocks.SNOW) || state.is(Blocks.ICE) || state.is(Blocks.FROSTED_ICE);
    }

    public static boolean gravity(BlockState state) {
        return state.getBlock() instanceof FallingBlock || state.is(Blocks.SCAFFOLDING) || state.is(Blocks.POINTED_DRIPSTONE);
    }
}
