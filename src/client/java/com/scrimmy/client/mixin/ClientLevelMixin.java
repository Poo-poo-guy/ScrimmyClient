package com.scrimmy.client.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.scrimmy.client.ScrimmyClient;
import com.scrimmy.client.module.basefinding.ActivityInspector;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(ClientLevel.class)
abstract class ClientLevelMixin {
    // Both block update packet types reach this method. Read the resulting state after vanilla handles prediction.
    @WrapMethod(method = "setServerVerifiedBlockState")
    private void scrimmy$observeBlockChange(BlockPos pos, BlockState state, int flags, Operation<Void> original) {
        ClientLevel level = (ClientLevel) (Object) this;
        ActivityInspector inspector = pos.getY() < 0 ? ScrimmyClient.MODULES.find(ActivityInspector.class) : null;
        if (inspector == null || !inspector.enabled() || level.isOutsideBuildHeight(pos)
                || !level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) {
            original.call(pos, state, flags);
            return;
        }
        BlockState before = level.getBlockState(pos);
        original.call(pos, state, flags);
        inspector.changed(level, pos, before, level.getBlockState(pos));
    }
}
