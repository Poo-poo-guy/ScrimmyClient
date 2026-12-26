package com.scrimmy.client.packetlab;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.Strategy;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PacketLabBlockCountLogTest {
    @BeforeAll static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test void countsEveryBlockThatIsNotAir() {
        var states = new PalettedContainer<>(Blocks.STONE.defaultBlockState(),
                Strategy.createForBlockStates(Block.BLOCK_STATE_REGISTRY));
        states.set(0, 0, 0, Blocks.AIR.defaultBlockState());
        states.set(1, 0, 0, Blocks.CAVE_AIR.defaultBlockState());
        states.set(2, 0, 0, Blocks.WATER.defaultBlockState());

        var shown = PacketLabBlockCountLog.shown(states);

        assertEquals(4094, shown.blocks());
        assertEquals(1, shown.fluids());
    }

    @Test void allowsFluidsToBeCountedOnceOrTwice() {
        var shown = new PacketLabBlockCountLog.Shown(3840, 3840);

        assertEquals(0, shown.mismatch(3840));
        assertEquals(0, shown.mismatch(7680));
        assertEquals(300, shown.mismatch(3540));
        assertEquals(-20, shown.mismatch(7700));
    }
}
