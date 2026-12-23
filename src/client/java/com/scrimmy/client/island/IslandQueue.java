package com.scrimmy.client.island;

import com.scrimmy.client.hud.MessageDetails;

/** Client-thread queue. Waiting messages retain their remaining display time on interruption. */
public final class IslandQueue {
    public enum Type { INFO, SUCCESS, WARNING, DANGER, PROGRESS }
    public enum Icon { INFO, CHECK, ALERT, CROSS, PROGRESS }
    public static final int LIMIT = 8;
    private final Message[] waiting = new Message[LIMIT + 1];
    private int size;
    private long sequence;
    public Message active;
    public static final class Message {
        public final String key;
        public String source, title, detail;
        public Type type;
        public Icon icon;
        public int priority;
        public double remaining, shownAt;
        public float progress;
        boolean silent;
        int tint;
        IslandReels reels;
        MessageDetails extras;
        public long order, revision;
        Message(String key) { this.key = key; }
    }
    public int waiting() { return size; }
    public void clear() { active = null; while (size > 0) waiting[--size] = null; }
    public void post(String key, String source, Type type, String title, String detail, Icon icon,
                     int priority, double duration, float progress, double now) {
        post(key, source, type, title, detail, icon, priority, duration, progress, now, false, 0, null, null);
    }
    void post(String key, String source, Type type, String title, String detail, Icon icon,
              int priority, double duration, float progress, double now, boolean silent, int tint, IslandReels reels, MessageDetails extras) {
        advance(now);
        Message m = active != null && active.key.equals(key) ? active : null;
        for (int i = 0; i < size && m == null; i++) if (waiting[i].key.equals(key)) m = waiting[i];
        if (m == null) { m = new Message(key); m.order = sequence++; waiting[size++] = m; }
        m.source = source; m.type = type; m.title = title; m.detail = detail == null ? "" : detail;
        m.icon = icon; m.priority = priority; m.remaining = duration; m.progress = Float.isFinite(progress) ? Math.clamp(progress, 0, 1) : 0;
        m.silent = silent; m.tint = tint; m.reels = reels; m.extras = extras;
        m.revision++;
        if (m == active) m.shownAt = now;
        choose(now);
        if (size > LIMIT) {
            int drop = 0;
            for (int i = 1; i < size; i++) if (waiting[i].priority < waiting[drop].priority
                || (waiting[i].priority == waiting[drop].priority && waiting[i].order < waiting[drop].order)) drop = i;
            remove(drop);
        }
    }
    private static boolean before(Message a, Message b) {
        return a.priority > b.priority || (a.priority == b.priority && a.order < b.order);
    }
    public void advance(double now) {
        if (active != null) {
            active.remaining -= Math.max(0, now - active.shownAt); active.shownAt = now;
            if (active.remaining <= 0) active = null;
        }
        choose(now);
    }
    public void mute(String source, double now) {
        if (active != null && active.source.equals(source)) active = null;
        for (int i = size - 1; i >= 0; i--) if (waiting[i].source.equals(source)) remove(i);
        choose(now);
    }
    void dismiss(String key, String source, double now) {
        if (matches(active, key, source)) active = null;
        for (int i = size - 1; i >= 0; i--) if (matches(waiting[i], key, source)) remove(i);
        choose(now);
    }
    private static boolean matches(Message message, String key, String source) {
        return message != null && message.key.equals(key) && message.source.equals(source);
    }
    private void choose(double now) {
        if (size == 0) return;
        int best = 0;
        for (int i = 1; i < size; i++) if (before(waiting[i], waiting[best])) best = i;
        if (active != null && waiting[best].priority <= active.priority) return;
        Message next = waiting[best]; remove(best);
        if (active != null) waiting[size++] = active;
        active = next; active.shownAt = now;
    }
    private void remove(int index) {
        System.arraycopy(waiting, index + 1, waiting, index, size - index - 1); waiting[--size] = null;
    }
}
