package com.scrimmy.client.packetlab;

import com.mojang.logging.LogUtils;
import com.scrimmy.client.util.LocalCsvFiles;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.BundlePacket;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;
import net.minecraft.network.protocol.game.ClientboundSoundEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;

public final class SideChannelScanner {
    private static final long REPORT_INTERVAL = TimeUnit.MINUTES.toNanos(5);
    private static volatile SideChannelScanner active;

    private static final ClassValue<Layout> LAYOUTS = new ClassValue<>() {
        @Override protected Layout computeValue(Class<?> type) {
            var fields = new ArrayList<NumericField>();
            for (Class<?> owner = type; owner != Object.class; owner = owner.getSuperclass()) {
                for (Field field : owner.getDeclaredFields()) {
                    if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic()) continue;
                    var kind = Kind.of(field.getType());
                    if (kind != null && field.trySetAccessible()) fields.add(new NumericField(field, kind));
                }
            }
            String name = type.getName();
            return new Layout(name.substring(name.lastIndexOf('.') + 1), fields.toArray(NumericField[]::new));
        }
    };

    enum Kind {
        INT, LONG, SHORT, FLOAT, DOUBLE;

        static Kind of(Class<?> type) {
            if (type == int.class) return INT;
            if (type == long.class) return LONG;
            if (type == short.class) return SHORT;
            if (type == float.class) return FLOAT;
            if (type == double.class) return DOUBLE;
            return null;
        }

        long read(Field field, Packet<?> packet) throws IllegalAccessException {
            return switch (this) {
                case INT -> field.getInt(packet);
                case LONG -> field.getLong(packet);
                case SHORT -> field.getShort(packet);
                case FLOAT -> Float.floatToIntBits(field.getFloat(packet));
                case DOUBLE -> Double.doubleToLongBits(field.getDouble(packet));
            };
        }

        double asDouble(long bits) {
            return switch (this) {
                case FLOAT -> Float.intBitsToFloat((int) bits);
                case DOUBLE -> Double.longBitsToDouble(bits);
                default -> bits;
            };
        }

        String asText(long bits) {
            return switch (this) {
                case FLOAT -> Float.toString(Float.intBitsToFloat((int) bits));
                case DOUBLE -> Double.toString(Double.longBitsToDouble(bits));
                default -> Long.toString(bits);
            };
        }
    }

    record NumericField(Field field, Kind kind) {}
    record Layout(String packet, NumericField[] fields) {}
    record Position(double x, double y, double z) {}
    sealed interface Detail permits Sound, Spawn {}
    record Sound(long seed, String id, Position position, int entityId) implements Detail {}
    record Spawn(int id, String type, long uuidHigh, long uuidLow, Position position) implements Detail {}
    record Sample(long time, Layout layout, long[] values, Detail detail, boolean raw) {}
    record GlobalEvent(long time, int type, int x, int y, int z, int data, Layout layout, boolean raw) {
        String line() {
            return "%d type=%d pos=(%d,%d,%d) data=%d".formatted(time, type, x, y, z, data);
        }
    }

    private final Connection connection;
    private final Path folder;
    // The connection's event loop produces samples. The worker consumes and owns all output.
    private final PacketLabRing<Sample> samples = new PacketLabRing<>(4096);
    private final PacketLabRing<GlobalEvent> events = new PacketLabRing<>(64);
    private final AtomicBoolean reportRequested = new AtomicBoolean();
    private final Thread worker;
    private volatile boolean raw, receiving, stopping;
    private volatile long droppedSamples, droppedEvents, captureErrors;

    public SideChannelScanner(Connection connection, Path folder, boolean raw) {
        this.connection = connection;
        this.folder = folder;
        this.raw = raw;
        worker = new Thread(this::run, "PacketLab side-channel scanner");
        worker.setDaemon(true);
        worker.setPriority(Thread.MIN_PRIORITY);
        active = this;
        worker.start();
    }

    public static void receive(Connection connection, Packet<?> packet) {
        var scanner = active;
        if (scanner == null || scanner.connection != connection
                || !(connection.getPacketListener() instanceof ClientPacketListener)) return;
        scanner.capture(packet);
    }

    private void capture(Packet<?> packet) {
        receiving = true;
        try {
            if (stopping) return;
            long time = System.nanoTime();
            boolean writeRaw = raw;
            copy(packet, time, writeRaw);
            if (packet instanceof BundlePacket<?> bundle) {
                for (Packet<?> child : bundle.subPackets()) copy(child, time, writeRaw);
            }
        } catch (IllegalAccessException | RuntimeException error) {
            // Diagnostics must not interrupt packet delivery.
            captureErrors++;
        } finally {
            receiving = false;
            if (stopping || samples.size() > 0 || events.size() > 0) LockSupport.unpark(worker);
        }
    }

    private void copy(Packet<?> packet, long time, boolean writeRaw) throws IllegalAccessException {
        if (packet instanceof ClientboundLevelEventPacket event && event.isGlobalEvent()) {
            if (events.full()) {
                droppedEvents++;
            } else {
                var pos = event.getPos();
                events.offer(new GlobalEvent(time, event.getType(), pos.getX(), pos.getY(), pos.getZ(),
                        event.getData(), LAYOUTS.get(packet.getClass()), writeRaw));
            }
        }
        if (samples.full()) {
            droppedSamples++;
            return;
        }
        Layout layout = LAYOUTS.get(packet.getClass());
        if (layout.fields().length == 0) return;
        long[] values = new long[layout.fields().length];
        for (int i = 0; i < values.length; i++) {
            var field = layout.fields()[i];
            values[i] = field.kind().read(field.field(), packet);
        }
        Detail detail = switch (packet) {
            case ClientboundSoundPacket p -> new Sound(p.getSeed(), p.getSound().value().location().toString(),
                    new Position(p.getX(), p.getY(), p.getZ()), 0);
            case ClientboundSoundEntityPacket p -> new Sound(p.getSeed(), p.getSound().value().location().toString(),
                    null, p.getId());
            case ClientboundAddEntityPacket p -> new Spawn(p.getId(),
                    BuiltInRegistries.ENTITY_TYPE.getKey(p.getType()).toString(),
                    p.getUUID().getMostSignificantBits(), p.getUUID().getLeastSignificantBits(),
                    new Position(p.getX(), p.getY(), p.getZ()));
            default -> null;
        };
        samples.offer(new Sample(time, layout, values, detail, writeRaw));
    }

    public boolean scanning(Connection source) { return !stopping && connection == source; }
    public boolean finished() { return !worker.isAlive(); }
    public void writeRaw(boolean value) { raw = value; }

    public void report() {
        reportRequested.set(true);
        LockSupport.unpark(worker);
    }

    public void stop() {
        if (active == this) active = null;
        stopping = true;
        LockSupport.unpark(worker);
    }

    public void await() {
        try {
            worker.join();
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        }
    }

    private void run() {
        try {
            LocalCsvFiles.createDirectory(folder);
            try (var report = new SideChannelReport(folder)) {
                if (raw) report.openRaw();
                long deadline = System.nanoTime() + REPORT_INTERVAL;
                for (;;) {
                    boolean finish = stopping && !receiving;
                    drain(report);
                    if (finish && samples.size() == 0 && events.size() == 0) {
                        report.write(droppedSamples, droppedEvents, captureErrors, () -> drainEvents(report));
                        return;
                    }
                    boolean periodic = System.nanoTime() - deadline >= 0;
                    if (reportRequested.getAndSet(false) || periodic) {
                        report.write(droppedSamples, droppedEvents, captureErrors, () -> drainEvents(report));
                        if (periodic) deadline += REPORT_INTERVAL;
                    }
                    if (samples.size() == 0 && events.size() == 0 && !(stopping && !receiving)) {
                        LockSupport.parkNanos(Math.max(1, deadline - System.nanoTime()));
                    }
                }
            }
        } catch (IOException | RuntimeException error) {
            LogUtils.getLogger().warn("PacketLab could not write the side-channel logs", error);
        } finally {
            if (active == this) active = null;
        }
    }

    private void drain(SideChannelReport report) throws IOException {
        for (int i = 0; i < 256; i++) {
            drainEvents(report);
            Sample sample = samples.poll();
            if (sample == null) break;
            report.sample(sample);
        }
    }

    private void drainEvents(SideChannelReport report) throws IOException {
        for (int i = 0; i < 64; i++) {
            GlobalEvent event = events.poll();
            if (event == null) return;
            report.event(event);
        }
    }
}
