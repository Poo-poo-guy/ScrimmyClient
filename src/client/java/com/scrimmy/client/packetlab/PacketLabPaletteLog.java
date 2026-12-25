package com.scrimmy.client.packetlab;

import com.scrimmy.client.util.LocalCsvFiles;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.status.ChunkStatus;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;

/** Client-thread log of which blocks each received chunk section lists, and which of them it really uses. */
public final class PacketLabPaletteLog {
    private static final int MAX_ROWS = 200_000;
    private final List<String> rows = new ArrayList<>();

    /** Blocks listed in the palette, split by whether any position in the section uses them. */
    public record Listing(boolean global, String unused, String used) {}

    public static Listing read(PalettedContainer<BlockState> states) {
        Map<Block, Integer> listed = new LinkedHashMap<>();
        // Only a global palette matches without consulting the predicate; it has no per-section list.
        if (states.maybeHas(state -> {
            listed.put(state.getBlock(), 0);
            return false;
        })) return new Listing(true, "", "");
        states.count((state, count) -> listed.merge(state.getBlock(), count, Integer::sum));
        var unused = new StringJoiner(";");
        var used = new StringJoiner(";");
        listed.forEach((block, count) -> {
            String name = BuiltInRegistries.BLOCK.getKey(block).getPath();
            if (count == 0) unused.add(name);
            else used.add(name + ":" + count);
        });
        return new Listing(false, unused.toString(), used.toString());
    }

    public void record(ClientLevel level, int x, int z) {
        var chunk = level.getChunkSource().getChunk(x, z, ChunkStatus.FULL, false);
        if (chunk == null) return;
        String prefix = Instant.now() + "," + level.dimension().identifier() + "," + x + "," + z + ",";
        var sections = chunk.getSections();
        for (int i = 0; i < sections.length && rows.size() < MAX_ROWS; i++) {
            var listing = read(sections[i].getStates());
            // A section made of one block, such as plain air or stone, says nothing.
            if (!listing.global && listing.unused.isEmpty() && listing.used.indexOf(';') < 0) continue;
            rows.add(prefix + (level.getMinSectionY() + i) + "," + listing.global + ","
                    + listing.unused + "," + listing.used);
        }
    }

    public int size() {
        return rows.size();
    }

    public boolean full() {
        return rows.size() >= MAX_ROWS;
    }

    public void clear() {
        rows.clear();
    }

    public Path export(Path directory) throws IOException {
        LocalCsvFiles.createDirectory(directory);
        Path file = LocalCsvFiles.filename(directory, "palette", System.currentTimeMillis());
        Path temporary = Files.createTempFile(directory, "palette-", ".tmp");
        try {
            try (var writer = Files.newBufferedWriter(temporary)) {
                writer.write("timestamp_utc,dimension,chunk_x,chunk_z,section_y,global_palette,listed_unused,listed_used");
                writer.newLine();
                for (String row : rows) {
                    writer.write(row);
                    writer.newLine();
                }
            }
            return Files.move(temporary, file);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
