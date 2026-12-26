package com.scrimmy.client.mixin;

import io.netty.channel.Channel;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.core.Vec3i;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.network.protocol.game.ClientboundPlayerLookAtPacket;
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;
import net.minecraft.network.protocol.game.ClientboundSetCameraPacket;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

public final class PacketLabAccessors {
    private PacketLabAccessors() {}

    @Mixin(Connection.class)
    public interface ClientConnection {
        @Accessor("channel") Channel packetLab$channel();
    }

    @Mixin(ClientboundLevelChunkPacketData.class)
    public interface ChunkData {
        @Accessor("buffer") byte[] packetLab$sectionData();
        @Accessor("blockEntitiesData") List<?> packetLab$blockEntities();
    }

    @Mixin(ClientboundEntityEventPacket.class)
    public interface EntityEvent {
        @Accessor("entityId") int packetLab$entityId();
    }

    @Mixin(ClientboundRotateHeadPacket.class)
    public interface RotateHead {
        @Accessor("entityId") int packetLab$entityId();
    }

    @Mixin(LevelChunkSection.class)
    public interface SectionCount {
        @Accessor("nonEmptyBlockCount") short packetLab$nonEmptyBlockCount();
    }

    @Mixin(ClientboundSetCameraPacket.class)
    public interface Camera {
        @Accessor("cameraId") int packetLab$cameraId();
    }

    @Mixin(ClientboundPlayerLookAtPacket.class)
    public interface LookAt {
        @Accessor("atEntity") boolean packetLab$atEntity();
        @Accessor("entity") int packetLab$entityId();
        @Accessor("x") double packetLab$x();
        @Accessor("y") double packetLab$y();
        @Accessor("z") double packetLab$z();
    }

    @Mixin(targets = "net.minecraft.world.waypoints.TrackedWaypoint$Vec3iWaypoint")
    public interface VectorWaypoint {
        @Accessor("vector") Vec3i packetLab$vector();
    }

    @Mixin(targets = "net.minecraft.world.waypoints.TrackedWaypoint$ChunkWaypoint")
    public interface ChunkWaypoint {
        @Accessor("chunkPos") ChunkPos packetLab$chunk();
    }
}
