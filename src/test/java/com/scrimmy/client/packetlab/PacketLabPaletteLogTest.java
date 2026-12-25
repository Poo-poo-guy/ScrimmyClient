package com.scrimmy.client.packetlab;

import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.Strategy;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PacketLabPaletteLogTest {
    @BeforeAll static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static PalettedContainer<BlockState> stone() {
        return new PalettedContainer<>(Blocks.STONE.defaultBlockState(),
                Strategy.createForBlockStates(Block.BLOCK_STATE_REGISTRY));
    }

    @Test void findsAListedBlockThatNoPositionUsesAfterTheNetworkRoundTrip() {
        var sent = stone();
        sent.set(1, 2, 3, Blocks.CHEST.defaultBlockState());
        sent.set(1, 2, 3, Blocks.STONE.defaultBlockState());
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        sent.write(buffer);
        var received = stone();
        received.read(buffer);

        var listing = PacketLabPaletteLog.read(received);

        assertFalse(listing.global());
        assertEquals("chest", listing.unused());
        assertEquals("stone:4096", listing.used());
    }

    @Test void flagsSectionsTooVariedToHaveAList() {
        var states = stone();
        int i = 0;
        for (BlockState state : Block.BLOCK_STATE_REGISTRY) {
            if (i == 400) break;
            states.set(i & 15, i >> 8, i >> 4 & 15, state);
            i++;
        }

        assertTrue(PacketLabPaletteLog.read(states).global());
    }
}
