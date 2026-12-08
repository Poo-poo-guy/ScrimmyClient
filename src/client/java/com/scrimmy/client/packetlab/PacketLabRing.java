package com.scrimmy.client.packetlab;

/** Single producer and single consumer. Each cursor publishes the slots its owner has finished with. */
final class PacketLabRing<T> {
    private final Object[] entries;
    private final int mask;
    private volatile long written;
    private volatile long read;

    PacketLabRing(int capacity) {
        entries = new Object[capacity];
        mask = capacity - 1;
    }

    boolean full() {
        return written - read == entries.length;
    }

    boolean offer(T value) {
        long index = written;
        if (index - read == entries.length) return false;
        entries[(int) index & mask] = value;
        written = index + 1;
        return true;
    }

    int size() {
        return (int) (written - read);
    }

    @SuppressWarnings("unchecked")
    T peek(int offset) {
        return (T) entries[(int) (read + offset) & mask];
    }

    T poll() {
        long index = read;
        if (index == written) return null;
        T value = peek(0);
        entries[(int) index & mask] = null;
        read = index + 1;
        return value;
    }
}
