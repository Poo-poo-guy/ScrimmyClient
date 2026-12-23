package com.scrimmy.client.packetlab;

import com.scrimmy.client.mixin.PacketLabAccessors;
import com.scrimmy.client.util.LocalCsvFiles;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.chunk.status.ChunkStatus;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

/** Client-thread log. Each packet contributes one row with no retained packet or chunk references. */
public final class PacketLabChunkSizeLog {
    private Row first;
    private Row last;
    private int size;

    public void record(ClientLevel level, ClientboundLevelChunkWithLightPacket packet) {
        long time = System.currentTimeMillis();
        int x = packet.getX();
        int z = packet.getZ();
        var data = (PacketLabAccessors.ChunkData) (Object) packet.getChunkData();
        byte[] sectionData = data.packetLab$sectionData();
        var chunk = level.getChunkSource().getChunk(x, z, ChunkStatus.FULL, false);
        int nonEmpty = 0;
        if (chunk != null) {
            for (var section : chunk.getSections()) {
                if (!section.hasOnlyAir()) nonEmpty++;
            }
        } else {
            // The client can discard chunks outside its cache. Count those packets from the payload itself.
            nonEmpty = countPacketSections(sectionData);
        }

        var row = new Row(time, level.dimension().identifier(), x, z, sectionData.length,
                data.packetLab$blockEntities().size(), nonEmpty);
        if (last == null) first = row;
        else last.next = row;
        last = row;
        size++;
    }

    public int size() {
        return size;
    }

    public void clear() {
        first = last = null;
        size = 0;
    }

    public Path export(Path directory) throws IOException {
        LocalCsvFiles.createDirectory(directory);
        Path file = LocalCsvFiles.filename(directory, "chunk-size", System.currentTimeMillis());
        Path temporary = Files.createTempFile(directory, "chunk-size-", ".tmp");
        try {
            try (var writer = Files.newBufferedWriter(temporary)) {
                writer.write("timestamp_utc,dimension,chunk_x,chunk_z,decoded_chunk_data_bytes,block_entities,non_empty_sections");
                writer.newLine();
                for (Row row = first; row != null; row = row.next) {
                    writer.append(Instant.ofEpochMilli(row.time).toString()).append(',')
                            .append(row.dimension.toString()).append(',')
                            .append(Integer.toString(row.x)).append(',')
                            .append(Integer.toString(row.z)).append(',')
                            .append(Integer.toString(row.decodedBytes)).append(',')
                            .append(Integer.toString(row.blockEntities)).append(',');
                    if (row.nonEmptySections >= 0) writer.write(Integer.toString(row.nonEmptySections));
                    writer.newLine();
                }
            }
            return Files.move(temporary, file);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static int countPacketSections(byte[] data) {
        int nonEmpty = 0;
        int offset = 0;
        // Each section starts with a big-endian block count, then its block and biome palettes.
        while (offset < data.length) {
            if (data.length - offset < 2) return -1;
            if (data[offset] != 0 || data[offset + 1] != 0) nonEmpty++;
            offset = skipPalette(data, offset + 2, 4096, 4, 8);
            if (offset < 0) return -1;
            offset = skipPalette(data, offset, 64, 1, 3);
            if (offset < 0) return -1;
        }
        return nonEmpty;
    }

    private static int skipPalette(byte[] data, int offset, int entries, int minIndirectBits, int maxIndirectBits) {
        if (offset >= data.length) return -1;
        int bits = Byte.toUnsignedInt(data[offset++]);
        if (bits == 0) return skipPaletteId(data, offset);
        if (bits > 31) return -1;
        if (bits <= maxIndirectBits) {
            int paletteSize = 0;
            for (int shift = 0; ; shift += 7) {
                if (offset >= data.length || shift > 7) return -1;
                int next = Byte.toUnsignedInt(data[offset++]);
                paletteSize |= (next & 127) << shift;
                if (next < 128) break;
            }
            bits = Math.max(minIndirectBits, bits);
            if (paletteSize == 0 || paletteSize > (1 << bits)) return -1;
            for (int i = 0; i < paletteSize; i++) {
                offset = skipPaletteId(data, offset);
                if (offset < 0) return -1;
            }
        }
        // The serialized long array has an implicit length, and a value cannot span two longs.
        int perLong = Long.SIZE / bits;
        int bytes = Math.ceilDiv(entries, perLong) * Long.BYTES;
        return bytes <= data.length - offset ? offset + bytes : -1;
    }

    private static int skipPaletteId(byte[] data, int offset) {
        for (int remaining = 5; remaining > 0 && offset < data.length; remaining--) {
            if (data[offset++] >= 0) return offset;
        }
        return -1;
    }

    private static final class Row {
        private final long time;
        private final Identifier dimension;
        private final int x;
        private final int z;
        private final int decodedBytes;
        private final int blockEntities;
        private final int nonEmptySections;
        private Row next;

        private Row(long time, Identifier dimension, int x, int z, int decodedBytes, int blockEntities,
                    int nonEmptySections) {
            this.time = time;
            this.dimension = dimension;
            this.x = x;
            this.z = z;
            this.decodedBytes = decodedBytes;
            this.blockEntities = blockEntities;
            this.nonEmptySections = nonEmptySections;
        }
    }
}
