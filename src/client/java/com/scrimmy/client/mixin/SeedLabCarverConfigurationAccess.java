package com.scrimmy.client.mixin;

import net.minecraft.core.HolderSet;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.carver.CarverConfiguration;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(CarverConfiguration.class)
public interface SeedLabCarverConfigurationAccess {
    @Mutable
    @Accessor("replaceable")
    void scrimmy$replaceable(HolderSet<Block> blocks);
}
