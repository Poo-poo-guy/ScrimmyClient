package com.scrimmy.client.basefinding;

import com.scrimmy.client.module.basefinding.ActivityInspector;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.*;

class NaturalUpdateFilterTest {
    private static final BlockPos POS = new BlockPos(0, -20, 0);

    @BeforeAll static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static boolean ignored(BlockState before, BlockState after) {
        return NaturalUpdateFilter.ignores(before, after, POS, EmptyBlockGetter.INSTANCE);
    }

    @Test void skipsFluidsAndWaterloggingInBothDirections() {
        var air = Blocks.AIR.defaultBlockState();
        assertTrue(ignored(air, Blocks.WATER.defaultBlockState()));
        assertTrue(ignored(Blocks.LAVA.defaultBlockState(), air));
        assertTrue(ignored(Blocks.BUBBLE_COLUMN.defaultBlockState(), air));
        var fence = Blocks.OAK_FENCE.defaultBlockState();
        var wet = fence.setValue(BlockStateProperties.WATERLOGGED, true);
        assertTrue(ignored(wet, fence));
        assertTrue(ignored(fence, wet));
    }

    @Test void skipsNaturalStateChangesWithoutSkippingOrdinaryEdits() {
        var air = Blocks.AIR.defaultBlockState();
        var crop = Blocks.WHEAT.defaultBlockState();
        var fence = Blocks.OAK_FENCE.defaultBlockState();
        var leaves = Blocks.OAK_LEAVES.defaultBlockState().setValue(BlockStateProperties.DISTANCE, 7);
        var farmland = Blocks.FARMLAND.defaultBlockState();
        assertTrue(ignored(crop, crop.setValue(BlockStateProperties.AGE_7, 2)));
        assertTrue(ignored(leaves, air));
        assertTrue(ignored(farmland, farmland.setValue(BlockStateProperties.MOISTURE, 4)));
        assertTrue(ignored(Blocks.CAULDRON.defaultBlockState(), Blocks.WATER_CAULDRON.defaultBlockState()));
        assertTrue(ignored(fence, fence.setValue(BlockStateProperties.NORTH, true)));
        assertTrue(ignored(Blocks.DIRT.defaultBlockState(), Blocks.GRASS_BLOCK.defaultBlockState()));
        assertFalse(ignored(air, fence));
        assertFalse(ignored(fence, air));
        assertFalse(ignored(air, crop));
        assertFalse(ignored(leaves.setValue(BlockStateProperties.PERSISTENT, true), air));
    }

    @Test void genuineRedstoneStillQualifiesInEveryMode() {
        var wire = Blocks.REDSTONE_WIRE.defaultBlockState();
        var powered = wire.setValue(BlockStateProperties.POWER, 10);
        var flags = new ActivityFlags();
        for (int x = 0; x < 3; x++) {
            assertFalse(ignored(wire, powered));
            var kind = ActivityInspector.classify(wire, powered);
            assertEquals(ActivityFlags.Kind.REDSTONE, kind);
            flags.record(POS.offset(x, 0, 0), kind, x);
        }
        for (var mode : ActivityFlags.Mode.values())
            assertEquals("3 flags - redstone", flags.summarize(mode, 3).getFirst().label());

        var piston = Blocks.PISTON.defaultBlockState();
        assertFalse(ignored(piston, piston.setValue(BlockStateProperties.EXTENDED, true)));
        var door = Blocks.OAK_DOOR.defaultBlockState();
        assertFalse(ignored(door, door.setValue(BlockStateProperties.OPEN, true)));
    }

    @Test void gravityBlocksWithoutFallingEvidenceAreStillCounted() {
        var air = Blocks.AIR.defaultBlockState();
        var gravel = Blocks.GRAVEL.defaultBlockState();
        var context = new NaturalUpdateContext();
        assertTrue(NaturalUpdateContext.needsContext(air, gravel));
        assertTrue(NaturalUpdateContext.needsContext(gravel, air));
        context.record(POS, air, gravel);
        context.record(POS.above(), gravel, air);
        var accepted = new ArrayList<NaturalUpdateContext.Change>();
        assertEquals(0, context.flush(accepted::add));
        assertEquals(2, accepted.size());
    }

    @Test void logsNearAGrowingSaplingAreSkippedWithoutDroppingDistantPlacement() {
        var air = Blocks.AIR.defaultBlockState();
        var log = Blocks.OAK_LOG.defaultBlockState();
        var context = new NaturalUpdateContext();
        context.treeRoot(POS, log);
        context.record(POS.above(3), air, log);
        context.record(POS.east(20), air, log);
        var accepted = new ArrayList<NaturalUpdateContext.Change>();
        assertEquals(1, context.flush(accepted::add));
        assertEquals(POS.east(20), accepted.getFirst().pos());
    }

    @Test void fallingEvidenceRemovesTheSourceGapAndLandingBeforeAnyFlagsAreRecorded() {
        var air = Blocks.AIR.defaultBlockState();
        var gravel = Blocks.GRAVEL.defaultBlockState();
        var context = new NaturalUpdateContext();
        context.record(POS, gravel, air);
        context.observeStart(POS, Blocks.GRAVEL);
        context.observeLanding(POS.below(3), Blocks.GRAVEL);
        assertEquals(1, context.flush(change -> fail("Falling source gap was counted")));
        context.record(POS.below(3), air, gravel);
        context.record(POS.east(), air, gravel);
        var accepted = new ArrayList<NaturalUpdateContext.Change>();
        assertEquals(1, context.flush(accepted::add));
        assertEquals(1, accepted.size());
        assertEquals(POS.east(), accepted.getFirst().pos());
    }
}
