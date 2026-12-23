package com.scrimmy.client.packetlab;

import com.scrimmy.client.mixin.MoveEntityPacketAccessor;
import com.scrimmy.client.mixin.PacketLabAccessors;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Vec3i;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.*;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.resources.Identifier;
import net.minecraft.util.debug.DebugBeeInfo;
import net.minecraft.util.debug.DebugBrainDump;
import net.minecraft.util.debug.DebugBreezeInfo;
import net.minecraft.util.debug.DebugGameEventInfo;
import net.minecraft.util.debug.DebugPathInfo;
import net.minecraft.util.debug.DebugPoiInfo;
import net.minecraft.util.debug.DebugStructureInfo;
import net.minecraft.util.debug.DebugSubscription;
import net.minecraft.util.debug.DebugSubscriptions;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityReference;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Allowlist of spatial metadata. Keep opaque payloads, NBT, items, profiles and text out of the logger. */
final class PacketLabPositions {
    record Reference(String kind, Identifier dimension, Integer entityId, UUID uuid, Boolean loaded,
                     double x, double y, double z, double distance, boolean carriedPosition) {}
    record Observer(Identifier dimension, Vec3 position) {
        static Observer sample(ClientLevel level, LocalPlayer player) {
            return new Observer(level == null ? null : level.dimension().identifier(),
                    level == null || player == null || player.level() != level ? null : player.position());
        }
    }

    private final ClientLevel level;
    private final LocalPlayer player;
    private final Observer observer;
    private List<Reference> references;

    private PacketLabPositions(ClientLevel level, LocalPlayer player, Observer observer) {
        this.level = level;
        this.player = player;
        this.observer = observer;
    }

    static List<Reference> read(Packet<?> packet, ClientLevel level, LocalPlayer player, Observer observer) {
        if (packet == null) return List.of();
        var capture = new PacketLabPositions(level, player, observer);
        capture.extract(packet);
        return capture.references == null ? List.of() : capture.references;
    }

    private void extract(Packet<?> packet) {
        switch (packet) {
            case ClientboundAddEntityPacket p -> entityPosition("spawn", p.getId(), p.getUUID(), p.getX(), p.getY(), p.getZ());
            case ClientboundAnimatePacket p -> entity(p.getId());
            case ClientboundBlockDestructionPacket p -> {
                point("block", p.getPos());
                entity(p.getId());
            }
            case ClientboundBlockEntityDataPacket p -> point("block", p.getPos());
            case ClientboundBlockEventPacket p -> point("block", p.getPos());
            case ClientboundBlockUpdatePacket p -> point("block", p.getPos());
            case ClientboundChunksBiomesPacket p -> {
                for (var data : p.chunkBiomeData()) chunk("chunk_center", data.pos());
            }
            case ClientboundCustomPayloadPacket p -> channel(p.payload().type().id());
            case ClientboundDamageEventPacket p -> {
                entity(p.entityId());
                if (p.sourceCauseId() != -1) entity(p.sourceCauseId());
                if (p.sourceDirectId() != -1 && p.sourceDirectId() != p.sourceCauseId()) entity(p.sourceDirectId());
                p.sourcePosition().ifPresent(pos -> point("damage_source", pos));
            }
            case ClientboundDebugBlockValuePacket p -> {
                point("debug_block", p.blockPos());
                debugValue(p.update());
            }
            case ClientboundDebugChunkValuePacket p -> {
                chunk("debug_chunk_center", p.chunkPos());
                debugValue(p.update());
            }
            case ClientboundDebugEntityValuePacket p -> {
                entity(p.entityId());
                debugValue(p.update());
            }
            case ClientboundDebugEventPacket p -> {
                if (p.event().value() instanceof DebugGameEventInfo event) point("debug_game_event", event.pos());
                else if (p.event().subscription() == DebugSubscriptions.NEIGHBOR_UPDATES
                        && p.event().value() instanceof Vec3i pos) point("debug_neighbor", pos);
            }
            case ClientboundEntityEventPacket p -> entity(((PacketLabAccessors.EntityEvent) p).packetLab$entityId());
            case ClientboundEntityPositionSyncPacket p -> entityPosition("entity_sync", p.id(), p.values().position());
            case ClientboundExplodePacket p -> point("explosion", p.center());
            case ClientboundForgetLevelChunkPacket p -> chunk("chunk_center", p.pos());
            case ClientboundGameTestHighlightPosPacket p -> point("test_block", p.absolutePos());
            case ClientboundHurtAnimationPacket p -> entity(p.id());
            case ClientboundInitializeBorderPacket p -> horizontal("border_center", p.getNewCenterX(), p.getNewCenterZ());
            case ClientboundLevelChunkWithLightPacket p -> {
                chunk("chunk_center", p.getX(), p.getZ());
                p.getChunkData().getBlockEntitiesTagsConsumer(p.getX(), p.getZ())
                        .accept((pos, type, tag) -> point("chunk_block_entity", pos));
            }
            case ClientboundLevelEventPacket p -> point("level_event", p.getPos());
            case ClientboundLevelParticlesPacket p -> point("particles", p.getX(), p.getY(), p.getZ());
            case ClientboundLightUpdatePacket p -> chunk("chunk_center", p.getX(), p.getZ());
            case ClientboundMountScreenOpenPacket p -> entity(p.getEntityId());
            case ClientboundMoveEntityPacket p -> {
                int id = ((MoveEntityPacketAccessor) p).scrimmy$entityId();
                Entity entity = lookup(id);
                if (p.hasPosition() && entity != null) {
                    var position = entity.getPositionCodec().decode(p.getXa(), p.getYa(), p.getZa());
                    reference("entity_delta", observer.dimension(), id, null, true, position.x, position.y, position.z, true);
                } else {
                    entity(id, entity);
                }
            }
            case ClientboundMoveMinecartPacket p -> {
                if (p.lerpSteps().isEmpty()) entity(p.entityId());
                for (var step : p.lerpSteps()) entityPosition("minecart_step", p.entityId(), step.position());
            }
            case ClientboundMoveVehiclePacket p -> {
                Entity vehicle = player == null ? null : player.getRootVehicle();
                if (vehicle == null || vehicle == player) point("vehicle", p.position());
                else entityPosition("vehicle", vehicle.getId(), p.position());
            }
            case ClientboundOpenSignEditorPacket p -> point("sign", p.getPos());
            case ClientboundPlayerCombatKillPacket p -> entity(p.playerId());
            case ClientboundPlayerInfoRemovePacket p -> {
                for (UUID id : p.profileIds()) entityUuid("player", id);
            }
            case ClientboundPlayerInfoUpdatePacket p -> {
                for (var entry : p.entries()) entityUuid("player", entry.profileId());
            }
            case ClientboundPlayerLookAtPacket p -> {
                var target = (PacketLabAccessors.LookAt) p;
                // The fallback triplet is included even for entity look-at packets.
                if (target.packetLab$atEntity()) entity(target.packetLab$entityId());
                point("look_at", target.packetLab$x(), target.packetLab$y(), target.packetLab$z());
            }
            case ClientboundPlayerPositionPacket p -> {
                Vec3 absolute = absolute(p.change().position(), p.relatives(), observer.position());
                if (absolute != null) point("player_position", absolute);
            }
            case ClientboundProjectilePowerPacket p -> entity(p.getId());
            case ClientboundRemoveEntitiesPacket p -> {
                var ids = p.getEntityIds().iterator();
                while (ids.hasNext()) entity(ids.nextInt());
            }
            case ClientboundRemoveMobEffectPacket p -> entity(p.entityId());
            case ClientboundRespawnPacket p -> p.commonPlayerSpawnInfo().lastDeathLocation().ifPresent(pos -> global("last_death", pos));
            case ClientboundRotateHeadPacket p -> entity(((PacketLabAccessors.RotateHead) p).packetLab$entityId());
            case ClientboundSectionBlocksUpdatePacket p -> p.runUpdates((pos, state) -> point("section_block", pos));
            case ClientboundSetBorderCenterPacket p -> horizontal("border_center", p.getNewCenterX(), p.getNewCenterZ());
            case ClientboundSetCameraPacket p -> entity(((PacketLabAccessors.Camera) p).packetLab$cameraId());
            case ClientboundSetChunkCacheCenterPacket p -> chunk("chunk_center", p.getX(), p.getZ());
            case ClientboundSetDefaultSpawnPositionPacket p -> global("world_spawn", p.respawnData().globalPos());
            case ClientboundSetEntityDataPacket p -> entityData(p);
            case ClientboundSetEntityLinkPacket p -> {
                entity(p.getSourceId());
                if (p.getDestId() != 0) entity(p.getDestId());
            }
            case ClientboundSetEntityMotionPacket p -> entity(p.getId());
            case ClientboundSetEquipmentPacket p -> entity(p.getEntity());
            case ClientboundSetPassengersPacket p -> {
                entity(p.getVehicle());
                for (int id : p.getPassengers()) entity(id);
            }
            case ClientboundSoundEntityPacket p -> entity(p.getId());
            case ClientboundSoundPacket p -> point("sound", p.getX(), p.getY(), p.getZ());
            case ClientboundTakeItemEntityPacket p -> {
                entity(p.getItemId());
                entity(p.getPlayerId());
            }
            case ClientboundTeleportEntityPacket p -> {
                Entity entity = lookup(p.id());
                Vec3 absolute = absolute(p.change().position(), p.relatives(), entity == null ? null : entity.position());
                if (absolute == null) entity(p.id(), entity);
                else entityPosition("entity_teleport", p.id(), absolute);
            }
            case ClientboundTrackedWaypointPacket p -> waypoint(p);
            case ClientboundUpdateAttributesPacket p -> entity(p.getEntityId());
            case ClientboundUpdateMobEffectPacket p -> entity(p.getEntityId());
            default -> { /* Metadata only. */ }
        }
    }

    private void channel(Identifier id) {
        reference("channel:" + id, observer.dimension(), null, null, null,
                Double.NaN, Double.NaN, Double.NaN, false);
    }

    private void debugValue(DebugSubscription.Update<?> update) {
        switch (update.value().orElse(null)) {
            case DebugBeeInfo bee -> {
                bee.hivePos().ifPresent(pos -> point("debug_bee_hive", pos));
                bee.flowerPos().ifPresent(pos -> point("debug_bee_flower", pos));
                for (var pos : bee.blacklistedHives()) point("debug_bee_hive", pos);
            }
            case DebugBrainDump brain -> {
                for (var pos : brain.pois()) point("debug_poi", pos);
                for (var pos : brain.potentialPois()) point("debug_poi", pos);
            }
            case DebugBreezeInfo breeze -> {
                breeze.attackTarget().ifPresent(this::entity);
                breeze.jumpTarget().ifPresent(pos -> point("debug_breeze_jump", pos));
            }
            case DebugPathInfo pathInfo -> {
                var path = pathInfo.path();
                point("debug_path_target", path.getTarget());
                for (int i = 0; i < path.getNodeCount(); i++) point("debug_path_node", path.getNodePos(i));
            }
            case DebugPoiInfo poi -> point("debug_poi", poi.pos());
            case List<?> positions when update.subscription() == DebugSubscriptions.RAIDS -> {
                for (Object value : positions) if (value instanceof Vec3i pos) point("debug_raid", pos);
            }
            case List<?> structures when update.subscription() == DebugSubscriptions.STRUCTURES -> {
                for (Object value : structures) {
                    if (value instanceof DebugStructureInfo structure) {
                        debugBounds(structure.boundingBox());
                        for (var piece : structure.pieces()) debugBounds(piece.boundingBox());
                    }
                }
            }
            case null, default -> { }
        }
    }

    private void debugBounds(BoundingBox box) {
        point("debug_bounds_min", box.minX(), box.minY(), box.minZ());
        point("debug_bounds_max", box.maxX(), box.maxY(), box.maxZ());
    }

    private void waypoint(ClientboundTrackedWaypointPacket packet) {
        var waypoint = packet.waypoint();
        UUID uuid = waypoint.id().left().orElse(null);
        Entity entity = uuid == null ? null : lookup(uuid);
        Boolean loaded = uuid == null ? null : entity != null;
        Integer id = entity == null ? null : entity.getId();
        if (waypoint instanceof PacketLabAccessors.VectorWaypoint vectorWaypoint) {
            Vec3i pos = vectorWaypoint.packetLab$vector();
            reference("waypoint", observer.dimension(), id, uuid, loaded, pos.getX(), pos.getY(), pos.getZ(), true);
        } else if (waypoint instanceof PacketLabAccessors.ChunkWaypoint chunkWaypoint) {
            ChunkPos pos = chunkWaypoint.packetLab$chunk();
            reference("waypoint_chunk_center", observer.dimension(), id, uuid, loaded,
                    pos.getMiddleBlockX(), Double.NaN, pos.getMiddleBlockZ(), true);
        } else if (uuid != null) {
            entityUuid("waypoint_id", uuid);
        }
    }

    private void entityData(ClientboundSetEntityDataPacket packet) {
        entity(packet.id());
        for (var entry : packet.packedItems()) {
            var serializer = entry.serializer();
            if (serializer == EntityDataSerializers.BLOCK_POS && entry.value() instanceof Vec3i pos) {
                point("entity_data_block", pos);
            } else if ((serializer == EntityDataSerializers.OPTIONAL_BLOCK_POS
                    || serializer == EntityDataSerializers.OPTIONAL_GLOBAL_POS
                    || serializer == EntityDataSerializers.OPTIONAL_LIVING_ENTITY_REFERENCE)
                    && entry.value() instanceof Optional<?> optional) {
                switch (optional.orElse(null)) {
                    case Vec3i pos -> point("entity_data_block", pos);
                    case GlobalPos pos -> global("entity_data_global", pos);
                    case EntityReference<?> entity -> entityUuid("entity_data_uuid", entity.getUUID());
                    case null, default -> { }
                }
            }
        }
    }

    static Vec3 absolute(Vec3 change, Set<Relative> relatives, Vec3 base) {
        boolean x = relatives.contains(Relative.X), y = relatives.contains(Relative.Y), z = relatives.contains(Relative.Z);
        if (!x && !y && !z) return change;
        if (base == null) return null;
        return new Vec3(change.x + (x ? base.x : 0), change.y + (y ? base.y : 0), change.z + (z ? base.z : 0));
    }

    private Entity lookup(int id) {
        return level == null ? null : level.getEntity(id);
    }

    private Entity lookup(UUID uuid) {
        return level == null ? null : level.getEntityInAnyDimension(uuid);
    }

    private void entity(int id) {
        entity(id, lookup(id));
    }

    private void entity(int id, Entity entity) {
        entityReference("entity_id", id, null, entity);
    }

    private void entityUuid(String kind, UUID uuid) {
        Entity entity = lookup(uuid);
        entityReference(kind, entity == null ? null : entity.getId(), uuid, entity);
    }

    private void entityReference(String kind, Integer id, UUID uuid, Entity entity) {
        var pos = entity == null ? Vec3.ZERO : entity.position();
        reference(kind, observer.dimension(), id, uuid, entity != null, entity != null ? pos.x : Double.NaN,
                entity != null ? pos.y : Double.NaN, entity != null ? pos.z : Double.NaN, false);
    }

    private void entityPosition(String kind, int id, Vec3 pos) {
        entityPosition(kind, id, null, pos.x, pos.y, pos.z);
    }

    private void entityPosition(String kind, int id, UUID uuid, double x, double y, double z) {
        reference(kind, observer.dimension(), id, uuid, lookup(id) != null, x, y, z, true);
    }

    private void chunk(String kind, ChunkPos pos) {
        horizontal(kind, pos.getMiddleBlockX(), pos.getMiddleBlockZ());
    }

    private void chunk(String kind, int x, int z) {
        horizontal(kind, x * 16.0 + 8, z * 16.0 + 8);
    }

    private void horizontal(String kind, double x, double z) {
        point(kind, x, Double.NaN, z);
    }

    private void point(String kind, Vec3i pos) {
        point(kind, pos.getX(), pos.getY(), pos.getZ());
    }

    private void point(String kind, Vec3 pos) {
        point(kind, pos.x, pos.y, pos.z);
    }

    private void point(String kind, double x, double y, double z) {
        reference(kind, observer.dimension(), null, null, null, x, y, z, true);
    }

    private void global(String kind, GlobalPos pos) {
        reference(kind, pos.dimension().identifier(), null, null, null,
                pos.pos().getX(), pos.pos().getY(), pos.pos().getZ(), true);
    }

    private void reference(String kind, Identifier dimension, Integer id, UUID uuid, Boolean loaded,
                           double x, double y, double z, boolean carriedPosition) {
        double distance = Double.NaN;
        Vec3 own = observer.position();
        if (own != null && dimension != null && dimension.equals(observer.dimension()) && Double.isFinite(x) && Double.isFinite(z)) {
            double dx = x - own.x, dy = Double.isFinite(y) ? y - own.y : 0, dz = z - own.z;
            distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
        }
        if (references == null) references = new ArrayList<>();
        if (references.size() >= 8192) throw new IllegalStateException("PacketLab spatial reference limit");
        references.add(new Reference(kind, dimension, id, uuid, loaded, x, y, z, distance, carriedPosition));
    }
}
