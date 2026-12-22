package com.scrimmy.client.packetlab;

import com.mojang.logging.LogUtils;
import com.scrimmy.client.mixin.PacketLabAccessors;
import com.scrimmy.client.util.LocalCsvFiles;
import io.netty.channel.Channel;
import net.minecraft.client.Minecraft;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.BundlePacket;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketType;
import org.slf4j.Logger;

import java.lang.ref.WeakReference;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BiConsumer;

/** Netty publishes frame metadata, the client thread samples the world, and the writer owns the CSV. */
public final class PacketLabSession {
    private static final Logger LOG = LogUtils.getLogger();
    private static final long FALLBACK_AGE = TimeUnit.MILLISECONDS.toNanos(250);
    private static volatile PacketLabSession active;

    public enum Stop {
        USER("Recording stopped", false), DISCONNECT("Disconnected", false), SHUTDOWN("Client closed", false),
        LIMIT("Log size limit reached", true), BACKLOG("Capture queue filled", true),
        CAPTURE_ERROR("Packet metadata capture failed", true), IO_ERROR("Could not write the log", true);

        public final String detail;
        public final boolean warning;

        Stop(String detail, boolean warning) {
            this.detail = detail;
            this.warning = warning;
        }
    }

    sealed interface Event permits Sample, Marker {}
    record Sample(long time, long observedAt, PacketType<?> type, int bytes, PacketLabPositions.Observer observer,
                  List<PacketLabPositions.Reference> references) implements Event {}
    record Marker(long time, int number) implements Event {}
    /** Outgoing packet: type and size only, never contents. Kept apart from Event because its producer is Netty. */
    record Sent(long time, PacketType<?> type, int bytes) {}

    private static final class Frame extends WeakReference<Packet<?>> {
        final PacketType<?> type;
        final int bytes;
        final long time = System.nanoTime();

        Frame(Packet<?> packet, int bytes) {
            super(packet);
            type = packet.type();
            this.bytes = bytes;
        }
    }

    final Path file;
    final double farDistance;
    final long maxBytes;
    final long startMillis = System.currentTimeMillis();
    final long startNanos = System.nanoTime();
    final PacketLabRing<Event> output = new PacketLabRing<>(2048);
    final PacketLabRing<Sent> sent = new PacketLabRing<>(8192);
    final boolean outgoing;

    private final Minecraft client;
    private final Channel channel;
    private final Thread worker;
    private final PacketLabRing<Frame> input = new PacketLabRing<>(8192);
    private volatile Stop inputFailure;
    private volatile Stop outputFailure;
    private volatile Stop finish;
    private volatile boolean writerStopping;
    private int marker;

    private PacketLabSession(Minecraft client, Connection connection, Path folder, double farDistance, long maxBytes,
                             boolean outgoing, BiConsumer<PacketLabSession, Stop> finished) {
        this.client = client;
        this.outgoing = outgoing;
        this.channel = ((PacketLabAccessors.ClientConnection) connection).packetLab$channel();
        this.farDistance = farDistance;
        this.maxBytes = maxBytes;
        this.file = LocalCsvFiles.filename(folder, "packet-lab", startMillis);
        this.worker = new Thread(() -> {
            Stop reason = PacketLabCsv.write(this);
            stopAccepting();
            client.execute(() -> finished.accept(this, reason));
        }, "PacketLab writer");
        this.worker.setDaemon(true);
    }

    public static PacketLabSession start(Minecraft client, Connection connection, Path folder, double farDistance,
                                         long maxBytes, boolean outgoing, BiConsumer<PacketLabSession, Stop> finished) {
        var session = new PacketLabSession(client, connection, folder, farDistance, maxBytes, outgoing, finished);
        active = session;
        session.worker.start();
        return session;
    }

    public static PacketLabSession active() {
        return active;
    }

    public boolean recording() {
        return active == this && !writerStopping && finish == null && outputFailure == null;
    }

    public Path file() {
        return file;
    }

    public void receive(Channel source, Packet<?> packet, int bytes) {
        if (source != channel || !recording() || inputFailure != null) return;
        try {
            if (input.full() || !input.offer(new Frame(packet, bytes))) inputFailure = Stop.BACKLOG;
        } catch (RuntimeException error) {
            inputFailure = Stop.CAPTURE_ERROR;
        }
    }

    /** Called on the Netty thread after a packet is encoded. Records the type and size only. */
    public void send(Channel source, Packet<?> packet, int bytes) {
        if (!outgoing || source != channel || !recording() || inputFailure != null) return;
        try {
            if (sent.full() || !sent.offer(new Sent(epochMillis(System.nanoTime()), packet.type(), bytes))) {
                inputFailure = Stop.BACKLOG;
            }
        } catch (RuntimeException error) {
            inputFailure = Stop.CAPTURE_ERROR;
        }
    }

    public void beforeHandle(Packet<?> packet) {
        if (!recording() || packet instanceof BundlePacket<?> || !client.isSameThread()) return;
        int available = input.size();
        for (int i = 0; i < available; i++) {
            if (input.peek(i).refersTo(packet)) {
                drain(i + 1);
                return;
            }
        }
    }

    public void tick() {
        if (!recording()) {
            if (outputFailure != null) finish(outputFailure);
            return;
        }
        if (inputFailure != null) {
            finish(inputFailure);
            return;
        }
        // Some clientbound packets handle directly on Netty. Give scheduled packets a chance to
        // reach the pre-handle hook first, then collect any remaining frame metadata on the client.
        long cutoff = System.nanoTime() - FALLBACK_AGE;
        int available = Math.min(input.size(), 1024);
        int ready = 0;
        while (ready < available && input.peek(ready).time <= cutoff) ready++;
        drain(ready);
    }

    public void marker() {
        if (!recording()) return;
        long time = System.nanoTime();
        drain(input.size());
        if (outputFailure == null && !output.offer(new Marker(epochMillis(time), ++marker))) {
            outputFailure = Stop.BACKLOG;
        }
    }

    public void finish(Stop reason) {
        if (finish != null) return;
        if (active == this) active = null;
        if (!writerStopping && outputFailure == null) drain(input.size());
        finish = outputFailure != null ? outputFailure : inputFailure != null ? inputFailure : reason;
        LockSupport.unpark(worker);
    }

    public void awaitWriter() {
        try {
            worker.join();
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        }
    }

    void stopAccepting() {
        writerStopping = true;
    }

    Stop finishReason() {
        return finish;
    }

    long epochMillis(long nanos) {
        return startMillis + TimeUnit.NANOSECONDS.toMillis(nanos - startNanos);
    }

    private void drain(int count) {
        if (count == 0) return;
        var level = client.level;
        var player = client.player;
        var observer = PacketLabPositions.Observer.sample(level, player);
        long observedAt = epochMillis(System.nanoTime());
        for (int i = 0; i < count && outputFailure == null && !writerStopping; i++) {
            if (output.full()) {
                outputFailure = Stop.BACKLOG;
                break;
            }
            Frame frame = input.poll();
            try {
                var references = PacketLabPositions.read(frame.get(), level, player, observer);
                output.offer(new Sample(epochMillis(frame.time), observedAt, frame.type, frame.bytes, observer, references));
            } catch (RuntimeException error) {
                LOG.warn("PacketLab could not sample spatial metadata for {} ({})", frame.type.id(), error.getClass().getSimpleName());
                output.offer(new Sample(epochMillis(frame.time), observedAt, frame.type, frame.bytes, observer, List.of()));
                outputFailure = Stop.CAPTURE_ERROR;
            }
        }
    }
}
