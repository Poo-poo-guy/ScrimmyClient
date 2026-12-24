package com.scrimmy.client.packetlab;

import com.scrimmy.client.packetlab.SideChannelAnalysis.Lcg;
import com.scrimmy.client.packetlab.SideChannelAnalysis.Regression;
import com.scrimmy.client.packetlab.SideChannelAnalysis.Trend;
import com.scrimmy.client.packetlab.SideChannelScanner.GlobalEvent;
import com.scrimmy.client.packetlab.SideChannelScanner.Kind;
import com.scrimmy.client.packetlab.SideChannelScanner.Layout;
import com.scrimmy.client.packetlab.SideChannelScanner.Position;
import com.scrimmy.client.packetlab.SideChannelScanner.Sample;
import com.scrimmy.client.packetlab.SideChannelScanner.Sound;
import com.scrimmy.client.packetlab.SideChannelScanner.Spawn;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static java.nio.file.StandardOpenOption.APPEND;
import static java.nio.file.StandardOpenOption.CREATE;

final class SideChannelReport implements AutoCloseable {
    private static final int HISTORY = 2048;
    private static final int MIN_SAMPLES = 12;
    private static final int EVENT_HISTORY = 40;

    @FunctionalInterface
    interface EventDrain { void run() throws IOException; }

    private record Timed<T>(T value, long time) {}
    private record Flag(String name, int count, double score, Trend trend, Lcg lcg) {}
    private record UuidMatch(int bit, int width, double correlation) {
        String describe() {
            return width == 0 ? "no variation" : format("bits %d..%d r=%+.3f", bit, bit + width - 1, correlation);
        }
    }

    private final Path folder;
    private final Map<Layout, FieldSeries[]> series = new LinkedHashMap<>();
    private final ArrayDeque<Timed<Sound>> sounds = new ArrayDeque<>();
    private final ArrayDeque<Timed<Spawn>> spawns = new ArrayDeque<>();
    private final Map<String, ArrayDeque<Integer>> entityIds = new LinkedHashMap<>();
    private final ArrayDeque<GlobalEvent> events = new ArrayDeque<>();
    private BufferedWriter raw;
    private final BufferedWriter global;

    SideChannelReport(Path folder) throws IOException {
        this.folder = folder;
        global = Files.newBufferedWriter(folder.resolve("globalevents.txt"), CREATE, APPEND, NOFOLLOW_LINKS);
    }

    void openRaw() throws IOException {
        if (raw != null) return;
        Path file = folder.resolve("raw.csv");
        boolean header = !Files.exists(file, NOFOLLOW_LINKS) || Files.size(file) == 0;
        raw = Files.newBufferedWriter(file, CREATE, APPEND, NOFOLLOW_LINKS);
        if (header) raw.write("packet,field,value,nanoTime\n");
    }

    void sample(Sample sample) throws IOException {
        var layout = sample.layout();
        var histories = series.computeIfAbsent(layout, key -> {
            FieldSeries[] fields = new FieldSeries[key.fields().length];
            for (int i = 0; i < fields.length; i++) fields[i] = new FieldSeries(key.fields()[i].kind());
            return fields;
        });
        String packet = layout.packet();
        for (int i = 0; i < histories.length; i++) {
            var field = layout.fields()[i];
            long bits = sample.values()[i];
            histories[i].add(bits, sample.time());
            if (sample.raw()) raw(packet, field.field().getName(), field.kind().asText(bits), sample.time());
        }
        switch (sample.detail()) {
            case Sound sound -> {
                retain(sounds, new Timed<>(sound, sample.time()), HISTORY);
                if (sample.raw()) {
                    raw(packet, "soundId", sound.id(), sample.time());
                    raw(packet, "soundSeed", Long.toString(sound.seed()), sample.time());
                    if (sound.position() != null) rawPosition(packet, sound.position(), sample.time());
                    else raw(packet, "soundEntityId", Integer.toString(sound.entityId()), sample.time());
                }
            }
            case Spawn spawn -> {
                retain(spawns, new Timed<>(spawn, sample.time()), HISTORY);
                retain(entityIds.computeIfAbsent(spawn.type(), type -> new ArrayDeque<>()), spawn.id(), HISTORY);
                if (sample.raw()) {
                    raw(packet, "entityType", spawn.type(), sample.time());
                    raw(packet, "entityId", Integer.toString(spawn.id()), sample.time());
                    raw(packet, "uuidHigh", Long.toString(spawn.uuidHigh()), sample.time());
                    raw(packet, "uuidLow", Long.toString(spawn.uuidLow()), sample.time());
                    rawPosition(packet, spawn.position(), sample.time());
                }
            }
            case null -> {}
        }
    }

    void event(GlobalEvent event) throws IOException {
        global.write(event.line());
        global.newLine();
        global.flush();
        retain(events, event, EVENT_HISTORY);
        if (event.raw()) {
            raw(event.layout().packet(), "globalEvent", "true", event.time());
            rawPosition(event.layout().packet(), new Position(event.x(), event.y(), event.z()), event.time());
        }
    }

    void write(long droppedSamples, long droppedEvents, long captureErrors, EventDrain drainEvents) throws IOException {
        var lines = new ArrayList<String>(120);
        lines.add("PacketLab side channels");
        lines.add(format("Dropped packets %d, dropped global events %d, capture errors %d",
                droppedSamples, droppedEvents, captureErrors));
        lines.add("Top flagged fields (clock slope in units/ns, delta/time r is Pearson correlation)");
        addFields(lines, drainEvents);
        lines.add("");
        lines.add("Sound-seed LCG (both sound packet types, in receipt order)");
        long[] values = new long[sounds.size()];
        long[] times = new long[sounds.size()];
        int index = 0;
        for (var sound : sounds) {
            values[index] = sound.value().seed();
            times[index++] = sound.time();
        }
        lines.add(lcgText(SideChannelAnalysis.lcg(values, times)));
        lines.add("");
        lines.add("Entity IDs by type (up to " + HISTORY + " spawns per type)");
        addEntities(lines);
        lines.add("");
        lines.add("UUIDs (bits numbered from the least significant bit)");
        addUuids(lines, drainEvents);
        drainEvents.run();
        lines.add("");
        lines.add("Global level events (latest " + EVENT_HISTORY + ", receipt nanoTime)");
        if (events.isEmpty()) lines.add("No global events observed.");
        for (var event : events) lines.add(event.line());

        if (raw != null) raw.flush();
        Path temp = Files.createTempFile(folder, "summary-", ".tmp");
        try {
            Files.write(temp, lines);
            Path summary = folder.resolve("summary.txt");
            try {
                Files.move(temp, summary, ATOMIC_MOVE, REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException error) {
                Files.move(temp, summary, REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private void addFields(List<String> lines, EventDrain drainEvents) throws IOException {
        var flags = new ArrayList<Flag>();
        for (var entry : series.entrySet()) {
            var layout = entry.getKey();
            var fields = entry.getValue();
            for (int i = 0; i < fields.length; i++) {
                drainEvents.run();
                String name = layout.packet() + "." + layout.fields()[i].field().getName();
                Flag flag = fields[i].analyze(name);
                if (flag != null) flags.add(flag);
            }
        }
        if (flags.isEmpty()) lines.add("No fields met the thresholds (12 samples and score of at least 0.90).");
        flags.stream().sorted(Comparator.comparingDouble(Flag::score).reversed()
                        .thenComparing(Comparator.comparingInt(Flag::count).reversed())
                        .thenComparing(Flag::name)).limit(20)
                .forEach(flag -> {
                    var t = flag.trend();
                    String row = format("%s n=%d score=%.3f up=%.1f%% delta med=%.5g max=%.5g delta/time r=%+.3f clock R²=%.3f slope=%+.5g",
                            flag.name(), flag.count(), flag.score(), 100 * t.increasing(), t.medianDelta(),
                            t.maxDelta(), t.deltaTimeCorrelation(), t.clock().rSquared(), t.clock().slope());
                    if (flag.lcg() != null) row += " | " + lcgText(flag.lcg());
                    lines.add(row);
                });
    }

    private static String lcgText(Lcg lcg) {
        if (lcg.pairs() == 0) return "No consecutive pairs observed.";
        String text = format("LCG reachable=%d/%d (%.1f%%)", lcg.reachable(), lcg.pairs(), 100 * lcg.fraction());
        if (lcg.reachable() == 0) return text;
        text += format(" skipped med=%.1f p90=%d max=%d rate=%.2f/s",
                lcg.median(), lcg.p90(), lcg.max(), lcg.skippedPerSecond());
        if (lcg.mixedPairs() > 0) text += " generator used for other calls too (" + lcg.mixedPairs() + " pairs)";
        return text;
    }

    private void addEntities(List<String> lines) {
        if (entityIds.isEmpty()) {
            lines.add("No spawns observed.");
            return;
        }
        var rows = entityIds.entrySet().stream()
                .sorted(Comparator.<Map.Entry<String, ArrayDeque<Integer>>>comparingInt(e -> e.getValue().size())
                        .reversed().thenComparing(Map.Entry::getKey))
                .map(entry -> entityRow(entry.getKey(), entry.getValue())).toList();
        int perLine = Math.ceilDiv(rows.size(), 45);
        for (int start = 0; start < rows.size(); start += perLine) {
            lines.add(String.join(" | ", rows.subList(start, Math.min(start + perLine, rows.size()))));
        }
    }

    private static String entityRow(String type, ArrayDeque<Integer> ids) {
        if (ids.size() == 1) return type + " n=1 (no pair)";
        double[] gaps = new double[ids.size() - 1];
        var iter = ids.iterator();
        int previous = iter.next(), up = 0;
        for (int i = 0; i < gaps.length; i++) {
            int id = iter.next();
            gaps[i] = (long) id - previous;
            if (gaps[i] > 0) up++;
            previous = id;
        }
        Arrays.sort(gaps);
        return format("%s n=%d up=%.1f%% gap min=%.0f med=%.1f max=%.0f", type,
                ids.size(), 100.0 * up / gaps.length, gaps[0], SideChannelAnalysis.median(gaps), gaps[gaps.length - 1]);
    }

    private void addUuids(List<String> lines, EventDrain drainEvents) throws IOException {
        int[] versions = new int[16];
        for (var spawn : spawns) versions[(int) (spawn.value().uuidHigh() >>> 12) & 15]++;
        var counts = new ArrayList<String>();
        for (int i = 0; i < versions.length; i++) {
            if (versions[i] > 0) counts.add(format("%x=%d", i, versions[i]));
        }
        lines.add("Version nibble counts " + (counts.isEmpty() ? "(no UUIDs observed)" : String.join(", ", counts)));
        if (spawns.size() < MIN_SAMPLES) return;

        int count = Math.min(512, spawns.size());
        var recent = spawns.stream().skip(spawns.size() - count).toList();
        var bestTime = new UuidMatch(0, 0, 0);
        var bestOrder = bestTime;
        var bestId = bestTime;
        long start = recent.getFirst().time();
        for (int bit = 0; bit < 128; bit++) {
            drainEvents.run();
            for (int width = 1; width <= Math.min(64, 128 - bit); width++) {
                var byTime = new Regression();
                var byOrder = new Regression();
                var byId = new Regression();
                for (int i = 0; i < count; i++) {
                    var item = recent.get(i);
                    var spawn = item.value();
                    double value = uuidBits(spawn, bit, width);
                    byTime.add(item.time() - start, value);
                    byOrder.add(i, value);
                    byId.add(spawn.id(), value);
                }
                bestTime = better(bestTime, bit, width, byTime.fit().correlation());
                bestOrder = better(bestOrder, bit, width, byOrder.fit().correlation());
                bestId = better(bestId, bit, width, byId.fit().correlation());
            }
        }
        lines.add("Strongest contiguous ranges (up to 64 bits, latest " + count + " UUIDs)");
        lines.add("Receipt time " + bestTime.describe() + " | spawn order " + bestOrder.describe()
                + " | entity ID " + bestId.describe());
    }

    private static UuidMatch better(UuidMatch best, int bit, int width, double r) {
        return Math.abs(r) > Math.abs(best.correlation()) ? new UuidMatch(bit, width, r) : best;
    }

    private static double uuidBits(Spawn spawn, int bit, int width) {
        long mask = -1L >>> (64 - width);
        long value = bit < 64 ? spawn.uuidLow() >>> bit : spawn.uuidHigh() >>> (bit - 64);
        if (bit < 64 && bit + width > 64) value |= spawn.uuidHigh() << (64 - bit);
        value &= mask;
        return value >= 0 ? value : (value & Long.MAX_VALUE) + 0x1.0p63;
    }

    private void rawPosition(String packet, Position position, long time) throws IOException {
        raw(packet, "positionX", Double.toString(position.x()), time);
        raw(packet, "positionY", Double.toString(position.y()), time);
        raw(packet, "positionZ", Double.toString(position.z()), time);
    }

    private void raw(String packet, String field, String value, long time) throws IOException {
        openRaw();
        // Packet/field names, resource IDs, and primitive text contain no CSV delimiters.
        raw.write(packet + "," + field + "," + value + "," + time);
        raw.newLine();
    }

    @Override public void close() throws IOException {
        try {
            if (raw != null) raw.close();
        } finally {
            global.close();
        }
    }

    private static <T> void retain(ArrayDeque<T> history, T item, int cap) {
        if (history.size() == cap) history.removeFirst();
        history.addLast(item);
    }

    private static String format(String pattern, Object... args) {
        return String.format(Locale.ROOT, pattern, args);
    }

    private static final class FieldSeries {
        private final Kind kind;
        private long[] values = new long[16];
        private long[] times = new long[16];
        private int size, next;
        private boolean varied;

        private FieldSeries(Kind kind) { this.kind = kind; }

        private void add(long bits, long time) {
            if (values == null || !Double.isFinite(kind.asDouble(bits))) return;
            if (size > 0 && bits != values[0]) varied = true;
            if (size == 49 && !varied) {
                values = times = null;
                return;
            }
            if (size == values.length && size < HISTORY) {
                values = Arrays.copyOf(values, size * 2);
                times = Arrays.copyOf(times, size * 2);
                next = size;
            }
            values[next] = bits;
            times[next] = time;
            next = (next + 1) % values.length;
            size = Math.min(size + 1, values.length);
        }

        private Flag analyze(String name) {
            if (values == null || !varied || size < MIN_SAMPLES) return null;
            long[] orderedTimes = new long[size];
            long[] orderedBits = kind == Kind.LONG ? new long[size] : null;
            double[] numbers = new double[size];
            int first = Math.floorMod(next - size, values.length);
            long base = values[first];
            for (int i = 0; i < size; i++) {
                int slot = (first + i) % values.length;
                long bits = values[slot];
                orderedTimes[i] = times[slot];
                if (orderedBits != null) {
                    orderedBits[i] = bits;
                    long delta = bits - base;
                    boolean overflow = ((bits ^ base) & (bits ^ delta)) < 0;
                    numbers[i] = overflow ? (double) bits - base : delta;
                } else {
                    numbers[i] = kind.asDouble(bits);
                }
            }
            Trend trend = SideChannelAnalysis.trend(orderedTimes, numbers);
            Lcg lcg = orderedBits == null ? null : SideChannelAnalysis.lcg(orderedBits, orderedTimes);
            double score = Math.max(trend.increasing(), trend.clock().rSquared());
            if (lcg != null) score = Math.max(score, lcg.fraction());
            return score >= 0.90 ? new Flag(name, size, score, trend, lcg) : null;
        }
    }
}
