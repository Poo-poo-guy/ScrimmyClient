package com.scrimmy.client.rtp;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonPrimitive;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class RtpMapData {
    public static final int GRID_SIZE = 9;
    public static final int DEFAULT_HALF_EXTENT = 225000;
    public static final int REGION_COUNT = GRID_SIZE * GRID_SIZE;
    private static final Logger LOG = LoggerFactory.getLogger("ScrimmyClient/RtpMapper");
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Group[] REGIONS = regions();

    public enum Group {
        OCEANIA("Oceania", 0xffc9605a), NA_WEST("NA West", 0xffdda42e), NA_EAST("NA East", 0xffd95b21),
        ASIA("Asia", 0xff7447d6), EU_WEST("EU West", 0xff3fa84f), EU_CENTRAL("EU Central", 0xff3478d6);

        public final String label;
        public final int color;

        Group(String label, int color) {
            this.label = label;
            this.color = color;
        }
    }

    // Every saved entry belongs to the Overworld. Time is Unix epoch milliseconds.
    public record Landing(double x, double z, long time, int region, String command) {
        public double distanceFromCenter() { return Math.hypot(x, z); }
    }

    private final Path file;
    private final List<Landing> landings = new ArrayList<>();
    private final List<Landing> view = Collections.unmodifiableList(landings);
    private int revision;
    private int halfExtent;
    private boolean dirty;

    public RtpMapData(Path file, int halfExtent) {
        this.file = file;
        this.halfExtent = halfExtent;
    }

    public List<Landing> landings() { return view; }
    public int revision() { return revision; }

    public void load() {
        if (!Files.isRegularFile(file)) return;
        List<Landing> loaded = new ArrayList<>();
        boolean migrated = false;
        try (JsonReader reader = JSON.newJsonReader(Files.newBufferedReader(file))) {
            reader.beginArray();
            while (reader.hasNext()) {
                JsonObject entry = JSON.fromJson(reader, JsonObject.class);
                if (entry == null || !entry.has("x") || !entry.has("z") || !entry.has("time")) continue;
                double x = entry.get("x").getAsDouble(), z = entry.get("z").getAsDouble();
                long time = entry.get("time").getAsLong();
                if (!Double.isFinite(x) || !Double.isFinite(z) || time <= 0) continue;
                var storedCommand = entry.get("command");
                String command = storedCommand instanceof JsonPrimitive value && value.isString() && !value.getAsString().isBlank()
                        ? value.getAsString() : RtpCommand.DEFAULT.text();
                Landing landing = landingAt(x, z, time, command);
                loaded.add(landing);
                migrated |= !new JsonPrimitive(landing.region()).equals(entry.get("region"))
                        || !new JsonPrimitive(command).equals(storedCommand);
            }
            reader.endArray();
        } catch (IOException | JsonParseException | IllegalStateException | IllegalArgumentException | UnsupportedOperationException e) {
            LOG.warn("Could not load {}", file, e);
            return;
        }
        landings.clear();
        landings.addAll(loaded);
        dirty = migrated;
        revision++;
        save();
    }

    private Landing landingAt(double x, double z, long time, String command) {
        return new Landing(x, z, time, region(x, z, halfExtent), command);
    }

    public Landing add(double x, double z, long time, String command) {
        Landing landing = landingAt(x, z, time, command);
        landings.add(landing);
        revision++;
        dirty = true;
        save();
        return landing;
    }

    public void setHalfExtent(int halfExtent) {
        if (this.halfExtent == halfExtent) return;
        this.halfExtent = halfExtent;
        landings.replaceAll(landing -> landingAt(landing.x(), landing.z(), landing.time(), landing.command()));
        revision++;
        dirty |= !landings.isEmpty();
        save();
    }

    public boolean clear() {
        if (!write(List.of())) return false;
        landings.clear();
        revision++;
        dirty = false;
        return true;
    }

    public void save() {
        if (dirty && write(landings)) dirty = false;
    }

    private boolean write(List<Landing> entries) {
        try {
            Files.createDirectories(file.getParent());
            Path temp = Files.createTempFile(file.getParent(), "rtp-map-", ".tmp");
            try {
                try (JsonWriter writer = JSON.newJsonWriter(Files.newBufferedWriter(temp))) {
                    writer.beginArray();
                    for (int i = 0; i < entries.size(); i++) JSON.toJson(entries.get(i), Landing.class, writer);
                    writer.endArray();
                }
                try {
                    Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temp);
            }
            return true;
        } catch (IOException | JsonParseException e) {
            LOG.warn("Could not save {}", file, e);
            return false;
        }
    }

    public static double fraction(double coordinate, int halfExtent) {
        return (coordinate + halfExtent) / (2.0 * halfExtent);
    }

    public static int region(double x, double z, int halfExtent) {
        double cellWidth = 2.0 * halfExtent / GRID_SIZE;
        int column = Math.clamp((int) Math.floor((x + halfExtent) / cellWidth), 0, GRID_SIZE - 1);
        int row = Math.clamp((int) Math.floor((z + halfExtent) / cellWidth), 0, GRID_SIZE - 1);
        return row * GRID_SIZE + column + 1;
    }

    public static void verifyRegionMapping() {
        checkRegion(0, 0, 41);
        checkRegion(-224000, -224000, 1);
        checkRegion(224000, -224000, 9);
        checkRegion(-224000, 224000, 73);
        checkRegion(224000, 224000, 81);
        checkRegion(100000, 100000, 61);
        checkRegion(125000, 100000, 62);
    }

    private static void checkRegion(int x, int z, int expected) {
        int actual = region(x, z, DEFAULT_HALF_EXTENT);
        if (actual != expected) LOG.error("RTP region check failed at ({}, {}): expected {}, got {}", x, z, expected, actual);
    }

    public static Group group(int region) { return REGIONS[region - 1]; }

    private static Group[] regions() {
        Group[] regions = new Group[REGION_COUNT];
        assign(regions, Group.OCEANIA, 1, 1, 10, 10, 19, 19, 28, 30);
        assign(regions, Group.NA_WEST, 2, 4, 11, 13, 20, 22, 31, 31);
        assign(regions, Group.NA_EAST, 5, 9, 14, 18, 23, 27, 32, 36, 41, 45, 54, 54, 63, 63);
        assign(regions, Group.ASIA, 37, 40, 46, 46, 55, 55);
        assign(regions, Group.EU_WEST, 47, 48, 56, 57, 65, 65, 74, 79);
        assign(regions, Group.EU_CENTRAL, 49, 53, 58, 62, 64, 64, 66, 73, 80, 81);
        return regions;
    }

    private static void assign(Group[] regions, Group group, int... ranges) {
        for (int i = 0; i < ranges.length; i += 2) {
            for (int region = ranges[i]; region <= ranges[i + 1]; region++) regions[region - 1] = group;
        }
    }
}
