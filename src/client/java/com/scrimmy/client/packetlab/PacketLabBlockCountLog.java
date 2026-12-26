package com.scrimmy.client.packetlab;

import com.scrimmy.client.mixin.PacketLabAccessors;
import com.scrimmy.client.util.LocalCsvFiles;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.status.ChunkStatus;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Client-thread log of chunk sections whose sent block count disagrees with the blocks received. */
public final class PacketLabBlockCountLog {
    private static final int MAX_ROWS = 200_000;
    private final List<String> rows = new ArrayList<>();
    private int chunks;

    /** Blocks that are not air, and how many of the positions hold a fluid. */
    public record Shown(int blocks, int fluids) {
        /**
         * How far the sent count falls outside what these blocks allow: positive when it is too low,
         * negative when it is too high. The game counts a fluid twice for a section loaded from disk
         * and once for one built block by block, so anything between the two is honest.
         */
        public int mismatch(int sent) {
            if (sent < blocks) return blocks - sent;
            return Math.min(0, blocks + fluids - sent);
        }
    }

    public static Shown shown(PalettedContainer<BlockState> states) {
        int[] total = new int[2];
        states.count((state, count) -> {
            if (!state.isAir()) total[0] += count;
            if (!state.getFluidState().isEmpty()) total[1] += count;
        });
        return new Shown(total[0], total[1]);
    }

    /** Must run right after the chunk packet is applied, before any block update changes the count. */
    public void record(ClientLevel level, int x, int z) {
        var chunk = level.getChunkSource().getChunk(x, z, ChunkStatus.FULL, false);
        if (chunk == null) return;
        chunks++;
        String prefix = Instant.now() + "," + level.dimension().identifier() + "," + x + "," + z + ",";
        var sections = chunk.getSections();
        for (int i = 0; i < sections.length && rows.size() < MAX_ROWS; i++) {
            int sent = ((PacketLabAccessors.SectionCount) sections[i]).packetLab$nonEmptyBlockCount();
            var shown = shown(sections[i].getStates());
            int mismatch = shown.mismatch(sent);
            if (mismatch != 0) {
                rows.add(prefix + (level.getMinSectionY() + i) + "," + sent + "," + shown.blocks + ","
                        + shown.fluids + "," + mismatch);
            }
        }
    }

    public int size() {
        return rows.size();
    }

    public int chunks() {
        return chunks;
    }

    public void clear() {
        rows.clear();
        chunks = 0;
    }

    public Path export(Path directory) throws IOException {
        LocalCsvFiles.createDirectory(directory);
        Path file = LocalCsvFiles.filename(directory, "blockcount", System.currentTimeMillis());
        Path temporary = Files.createTempFile(directory, "blockcount-", ".tmp");
        try {
            try (var writer = Files.newBufferedWriter(temporary)) {
                writer.write("# chunks_checked=" + chunks + " mismatched_sections=" + rows.size());
                writer.newLine();
                writer.write("timestamp_utc,dimension,chunk_x,chunk_z,section_y,sent_count,shown_blocks,shown_fluids,hidden_estimate");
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
