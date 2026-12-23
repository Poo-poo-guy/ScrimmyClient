package com.scrimmy.client.packetlab;

import com.mojang.logging.LogUtils;
import com.scrimmy.client.packetlab.PacketLabPositions.Reference;
import com.scrimmy.client.packetlab.PacketLabSession.Marker;
import com.scrimmy.client.packetlab.PacketLabSession.Sample;
import com.scrimmy.client.packetlab.PacketLabSession.Sent;
import com.scrimmy.client.packetlab.PacketLabSession.Stop;
import com.scrimmy.client.util.LocalCsvFiles;
import net.minecraft.network.protocol.PacketType;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

import static java.nio.charset.StandardCharsets.UTF_8;

final class PacketLabCsv {
    private static final long SUMMARY_INTERVAL = TimeUnit.SECONDS.toNanos(10);
    private static final long POLL_INTERVAL = TimeUnit.MILLISECONDS.toNanos(25);
    private static final int COLUMNS = 17;
    private static final String HEADER = "row,time_utc,packet_type,packet_bytes,dimension,player_x,player_y,player_z,"
            + "count,bytes,far_position_packets,far_entity_packets,unloaded_references,nearest,farthest,observed_at_utc,detail\n";

    // Summary examples truncate dimension names to 160 characters, leaving ample room for
    // coordinates, counters, timestamps and IDs. Reserve extra space for the type name itself.
    private static final int STOP_RESERVE = 1024;
    private static final int TYPE_RESERVE = 1024;

    private final PacketLabSession session;
    private final OutputStream output;
    private final Map<PacketType<?>, Totals> totals = new HashMap<>();
    private final Map<PacketType<?>, SentTotals> sentTotals = new HashMap<>();
    private long written;
    private long reserved = STOP_RESERVE;

    private record Example(long time, Reference reference) {}
    private record Signals(boolean farPosition, boolean farEntity, int unloaded, Reference nearest, Reference farthest) {}

    private static final class SentTotals {
        final String type;
        long count, bytes;

        SentTotals(PacketType<?> type) {
            this.type = type.id().toString();
        }
    }

    private static final class Totals {
        final String type;
        long count, bytes, farPosition, farEntity, unloaded;
        Example nearest, farthest;

        Totals(PacketType<?> type) {
            this.type = type.id().toString();
        }

        void add(Sample sample, Signals signals) {
            count++;
            bytes += sample.bytes();
            if (signals.farPosition()) farPosition++;
            if (signals.farEntity()) farEntity++;
            unloaded += signals.unloaded();
            if (signals.nearest() != null && (nearest == null || signals.nearest().distance() < nearest.reference.distance())) {
                nearest = new Example(sample.time(), signals.nearest());
            }
            if (signals.farthest() != null && (farthest == null || signals.farthest().distance() > farthest.reference.distance())) {
                farthest = new Example(sample.time(), signals.farthest());
            }
        }
    }

    private PacketLabCsv(PacketLabSession session, OutputStream output) {
        this.session = session;
        this.output = output;
    }

    static Stop write(PacketLabSession session) {
        try {
            LocalCsvFiles.createDirectory(session.file.getParent());
            try (var output = new BufferedOutputStream(Files.newOutputStream(session.file, StandardOpenOption.CREATE_NEW,
                    StandardOpenOption.WRITE), 64 * 1024)) {
                return new PacketLabCsv(session, output).run();
            }
        } catch (IOException | RuntimeException error) {
            LogUtils.getLogger().warn("PacketLab could not write its local log", error);
            return Stop.IO_ERROR;
        }
    }

    private Stop run() throws IOException {
        write(HEADER.getBytes(UTF_8));
        write(row("start", time(session.startMillis), "", "", "", "", "", "", "", "", "", "", "", "", "", "",
                "far_distance_blocks=" + session.farDistance + " max_file_bytes=" + session.maxBytes
                        + " sizes=uncompressed_packet_bytes refs=kind;dimension;x;y;z;distance;entity_id;uuid;loaded;carried_position"
                        + " outgoing=" + session.outgoing + " (sent rows carry type and size only)").getBytes(UTF_8));
        long nextSummary = session.startNanos + SUMMARY_INTERVAL;
        Stop reason = null;
        while (reason == null) {
            int batch = 0;
            while (batch < 256) {
                var event = session.output.poll();
                if (event == null) break;
                if (!event(event)) {
                    reason = Stop.LIMIT;
                    break;
                }
                batch++;
            }
            while (reason == null && batch < 512) {
                var packet = session.sent.poll();
                if (packet == null) break;
                if (!sent(packet)) {
                    reason = Stop.LIMIT;
                    break;
                }
                batch++;
            }
            if (reason != null) break;
            long now = System.nanoTime();
            if (now >= nextSummary) {
                if (!periodic(session.epochMillis(now))) {
                    reason = Stop.LIMIT;
                    break;
                }
                nextSummary = now + SUMMARY_INTERVAL;
                output.flush();
            }
            if (batch > 0) output.flush();
            Stop requested = session.finishReason();
            if (requested != null && session.output.size() == 0 && session.sent.size() == 0) reason = requested;
            else if (batch == 0) LockSupport.parkNanos(POLL_INTERVAL);
        }
        session.stopAccepting();
        long end = session.epochMillis(System.nanoTime());
        for (var entry : totals.values().stream().sorted(Comparator.comparingLong((Totals total) -> total.farPosition)
                .reversed().thenComparing(total -> total.type)).toList()) {
            write(summaryRow("final", end, entry).getBytes(UTF_8));
        }
        for (var entry : sentTotals.values().stream().sorted(Comparator.comparing((SentTotals total) -> total.type)).toList()) {
            write(row("sent_final", time(end), entry.type, "", "", "", "", "", entry.count, entry.bytes, "", "", "", "", "", "", "")
                    .getBytes(UTF_8));
        }
        write(row("stop", time(end), "", "", "", "", "", "", "", "", "", "", "", "", "", "", reason.detail).getBytes(UTF_8));
        return reason;
    }

    private boolean event(PacketLabSession.Event event) throws IOException {
        if (event instanceof Marker marker) {
            byte[] line = row("marker", time(marker.time()), "", "", "", "", "", "", "", "", "", "", "", "", "", "",
                    "marker " + marker.number()).getBytes(UTF_8);
            return writeIfFits(line, 0);
        }
        Sample sample = (Sample) event;
        Totals total = totals.get(sample.type());
        boolean newType = total == null;
        if (newType) total = new Totals(sample.type());

        Signals signals = signals(sample);
        var observer = sample.observer();
        var own = observer.position();
        var references = new StringBuilder();
        for (Reference reference : sample.references()) {
            if (!references.isEmpty()) references.append('|');
            references.append(reference(reference, false));
        }
        byte[] line = row("packet", time(sample.time()), total.type, sample.bytes(),
                observer.dimension(), own == null ? "" : number(own.x), own == null ? "" : number(own.y),
                own == null ? "" : number(own.z), "", "", signals.farPosition() ? 1 : 0, signals.farEntity() ? 1 : 0,
                signals.unloaded(), "", "", time(sample.observedAt()), references).getBytes(UTF_8);
        long extraReserve = newType ? TYPE_RESERVE + total.type.getBytes(UTF_8).length : 0;
        if (!writeIfFits(line, extraReserve)) return false;
        if (newType) {
            reserved += extraReserve;
            totals.put(sample.type(), total);
        }
        total.add(sample, signals);
        return true;
    }

    private boolean sent(Sent sample) throws IOException {
        SentTotals total = sentTotals.get(sample.type());
        boolean newType = total == null;
        if (newType) total = new SentTotals(sample.type());
        byte[] line = row("sent", time(sample.time()), total.type, sample.bytes(), "", "", "", "", "", "", "", "", "", "",
                "", "", "").getBytes(UTF_8);
        long extraReserve = newType ? TYPE_RESERVE + total.type.getBytes(UTF_8).length : 0;
        if (!writeIfFits(line, extraReserve)) return false;
        if (newType) {
            reserved += extraReserve;
            sentTotals.put(sample.type(), total);
        }
        total.count++;
        total.bytes += sample.bytes();
        return true;
    }

    private Signals signals(Sample sample) {
        Reference nearest = null, farthest = null;
        boolean farPosition = false, farEntity = false;
        int unloaded = 0;
        for (Reference reference : sample.references()) {
            if (Boolean.FALSE.equals(reference.loaded())) unloaded++;
            double distance = reference.distance();
            if (!Double.isFinite(distance)) continue;
            if (distance > session.farDistance) {
                farPosition |= reference.carriedPosition();
                farEntity |= reference.loaded() != null;
            }
            if (nearest == null || distance < nearest.distance()) nearest = reference;
            if (farthest == null || distance > farthest.distance()) farthest = reference;
        }
        return new Signals(farPosition, farEntity, unloaded, nearest, farthest);
    }

    private boolean periodic(long time) throws IOException {
        var lines = new StringBuilder();
        totals.values().stream().sorted(Comparator.comparing(total -> total.type))
                .forEach(total -> lines.append(summaryRow("summary", time, total)));
        return writeIfFits(lines.toString().getBytes(UTF_8), 0);
    }

    private static String summaryRow(String kind, long time, Totals total) {
        return row(kind, time(time), total.type, "", "", "", "", "", total.count, total.bytes,
                total.farPosition, total.farEntity, total.unloaded, example(total.nearest), example(total.farthest), "",
                total.farPosition > 0 || total.farEntity > 0 ? "FAR" : "");
    }

    private static String example(Example example) {
        return example == null ? "" : time(example.time()) + " " + reference(example.reference(), true);
    }

    private static String reference(Reference reference, boolean summary) {
        String dimension = reference.dimension() == null ? "" : reference.dimension().toString();
        if (summary && dimension.length() > 160) dimension = dimension.substring(0, 157) + "...";
        return reference.kind() + ";" + dimension + ";" + number(reference.x()) + ";" + number(reference.y()) + ";"
                + number(reference.z()) + ";" + number(reference.distance()) + ";" + field(reference.entityId()) + ";"
                + field(reference.uuid()) + ";" + field(reference.loaded()) + ";" + reference.carriedPosition();
    }

    private static String time(long millis) {
        return Instant.ofEpochMilli(millis).toString();
    }

    private static String number(double value) {
        return Double.isFinite(value) ? Double.toString(value) : "";
    }

    private static String field(Object value) {
        return value == null ? "" : value.toString();
    }

    private static String row(Object... fields) {
        assert fields.length == COLUMNS;
        var row = new StringBuilder();
        for (int i = 0; i < fields.length; i++) {
            if (i > 0) row.append(',');
            String field = field(fields[i]);
            if (field.indexOf(',') >= 0 || field.indexOf('"') >= 0 || field.indexOf('\n') >= 0 || field.indexOf('\r') >= 0) {
                row.append('"').append(field.replace("\"", "\"\"")).append('"');
            } else {
                row.append(field);
            }
        }
        return row.append('\n').toString();
    }

    private boolean writeIfFits(byte[] line, long extraReserve) throws IOException {
        if (written + line.length + reserved + extraReserve > session.maxBytes) return false;
        write(line);
        return true;
    }

    private void write(byte[] bytes) throws IOException {
        if (written + bytes.length > session.maxBytes) throw new IOException("PacketLab log size exceeded");
        output.write(bytes);
        written += bytes.length;
    }
}
