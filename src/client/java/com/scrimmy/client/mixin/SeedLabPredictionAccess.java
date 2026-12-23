package com.scrimmy.client.mixin;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.prediction.BlockStatePredictionHandler;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ClientLevel.class)
public interface SeedLabPredictionAccess {
    @Accessor("blockStatePredictionHandler")
    BlockStatePredictionHandler scrimmy$predictions();

    @Mixin(BlockStatePredictionHandler.class)
    interface Handler {
        @Accessor("serverVerifiedStates")
        Long2ObjectOpenHashMap<?> scrimmy$verifiedStates();
    }

    @Mixin(targets = "net.minecraft.client.multiplayer.prediction.BlockStatePredictionHandler$ServerVerifiedState")
    interface VerifiedState {
        @Accessor("blockState")
        BlockState scrimmy$blockState();
    }
}
