package com.scrimmy.client.mixin;

import net.minecraft.util.Util;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.net.URI;

@Mixin(Util.OS.class)
public interface PlatformOpenPathAccess {
    @Invoker("getOpenUriArguments")
    String[] scrimmy$openUriArguments(URI uri);
}
