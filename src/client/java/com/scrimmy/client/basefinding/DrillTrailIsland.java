package com.scrimmy.client.basefinding;

import com.scrimmy.client.island.IslandManager;
import com.scrimmy.client.island.IslandQueue;
import com.scrimmy.client.trail.TrailMath;
import com.scrimmy.client.trail.TrailMemory;
import com.scrimmy.client.trail.TunnelNetwork;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.concurrent.TimeUnit;

/** Observes the same committed topology as the trail renderer, on the client thread. */
public final class DrillTrailIsland {
    private static final long INTERVAL = TimeUnit.MILLISECONDS.toNanos(2500);
    private static final long EXPIRY = TimeUnit.SECONDS.toNanos(10);
    private static final int MAX_PENDING = 12;

    private enum Event {
        NEW("New trail", IslandQueue.Type.INFO, IslandManager.INFO_PRIORITY),
        LEAD("New lead found", IslandQueue.Type.SUCCESS, IslandManager.SUCCESS_PRIORITY),
        END("Trail dead end", IslandQueue.Type.WARNING, IslandManager.WARNING_PRIORITY),
        PLUG("Trail plugged", IslandQueue.Type.WARNING, IslandManager.WARNING_PRIORITY);

        final String title;
        final IslandQueue.Type type;
        final int priority, bit;

        Event(String title, IslandQueue.Type type, int priority) {
            this.title = title;
            this.type = type;
            this.priority = priority;
            bit = 1 << ordinal();
        }
    }

    private static final class Pending {
        long trail, point, observedAt;
        double distance;
        Event event;
    }

    private Long2LongOpenHashMap owners = new Long2LongOpenHashMap(), nextOwners = new Long2LongOpenHashMap();
    private Long2IntOpenHashMap markers = new Long2IntOpenHashMap(), nextMarkers = new Long2IntOpenHashMap();
    private final LongOpenHashSet claimed = new LongOpenHashSet();
    private final Pending[] pending = new Pending[MAX_PENDING];
    private TunnelNetwork.Network observed;
    private long identity, token = -1, nextPost;
    private int size;

    public DrillTrailIsland() {
        for (int i = 0; i < pending.length; i++) pending[i] = new Pending();
    }

    public boolean hasPending() { return size != 0; }

    public void discardPending() { size = 0; }

    public void reset() {
        discardPending();
        observed = null;
        owners.clear();
        nextOwners.clear();
        markers.clear();
        nextMarkers.clear();
        claimed.clear();
    }

    public void update(TunnelNetwork.Network previous, TunnelNetwork.Network current, TrailMemory memory,
                       long deliveryToken, long now, double x, double y, double z, double range) {
        if (deliveryToken != token || observed != previous) {
            // Preserve identities if the same graph was retained through a mute. When scans
            // were skipped, seed from the last published graph without replaying its events.
            discardPending();
            if (observed != previous) {
                index(previous, memory, false, now, x, y, z, range * range);
            }
            token = deliveryToken;
        }
        index(current, memory, true, now, x, y, z, range * range);
        observed = current;
    }

    private void index(TunnelNetwork.Network network, TrailMemory memory, boolean report, long now,
                       double x, double y, double z, double rangeSquared) {
        nextOwners.clear();
        claimed.clear();
        for (var tunnel : network.tunnels()) {
            long owner = 0;
            for (var path : tunnel.paths()) for (long point : path.points()) {
                long candidate = owners.get(point);
                if (candidate != 0 && (owner == 0 || candidate < owner) && !claimed.contains(candidate))
                    owner = candidate;
            }
            boolean newTrail = owner == 0;
            if (newTrail) owner = ++identity;
            claimed.add(owner);
            long nearest = tunnel.id();
            double closest = Double.POSITIVE_INFINITY;
            for (var path : tunnel.paths()) for (long point : path.points()) {
                nextOwners.put(point, owner);
                if (newTrail && report) {
                    double distance = distance(point, x, y, z);
                    if (distance < closest) {
                        nearest = point;
                        closest = distance;
                    }
                }
            }
            if (closest <= rangeSquared) offer(owner, nearest, Event.NEW, now, closest);
        }
        Long2LongOpenHashMap priorOwners = owners;
        owners = nextOwners;
        nextOwners = priorOwners;

        nextMarkers.clear();
        for (var marker : network.markers()) {
            Event event = switch (marker.kind()) {
                case END -> Event.END;
                case PLUG -> Event.PLUG;
                case JUNCTION, ROOM -> Event.LEAD;
                default -> null;
            };
            if (event != null) indexMarker(marker.key(), event);
        }
        // Frontiers are available in both modes. Normal mode does not produce plug or end markers.
        for (long point : network.frontiers()) indexMarker(point, Event.LEAD);

        if (report) {
            discardObsolete(now, x, y, z, rangeSquared);
            var entries = nextMarkers.long2IntEntrySet().fastIterator();
            while (entries.hasNext()) {
                var entry = entries.next();
                long point = entry.getLongKey();
                int discovered = entry.getIntValue() & ~markers.get(point);
                if (discovered == 0) continue;
                double distance = distance(point, x, y, z);
                if (distance > rangeSquared) continue;
                long owner = owners.get(point);
                if ((discovered & Event.PLUG.bit) != 0) offer(owner, point, Event.PLUG, now, distance);
                else if ((discovered & Event.END.bit) != 0) offer(owner, point, Event.END, now, distance);
                else if ((discovered & Event.LEAD.bit) != 0 && !memory.visited(point))
                    offer(owner, point, Event.LEAD, now, distance);
            }
        }
        Long2IntOpenHashMap priorMarkers = markers;
        markers = nextMarkers;
        nextMarkers = priorMarkers;
    }

    private void indexMarker(long point, Event event) {
        if (owners.containsKey(point)) nextMarkers.put(point, nextMarkers.get(point) | event.bit);
    }

    private void discardObsolete(long now, double x, double y, double z, double rangeSquared) {
        for (int i = size - 1; i >= 0; i--) {
            Pending notice = pending[i];
            if (now - notice.observedAt >= EXPIRY || owners.get(notice.point) != notice.trail
                    || notice.event != Event.NEW && (nextMarkers.get(notice.point) & notice.event.bit) == 0
                    || distance(notice.point, x, y, z) > rangeSquared) remove(i);
        }
    }

    private void offer(long trail, long point, Event event, long now, double distance) {
        int worst = 0;
        for (int i = 0; i < size; i++) {
            Pending notice = pending[i];
            if (notice.trail == trail) {
                // A higher-priority status for the same trail supersedes its pending discovery.
                if (better(event, distance, notice)) store(notice, trail, point, event, now, distance);
                return;
            }
            if (better(pending[worst].event, pending[worst].distance, notice)) worst = i;
        }
        if (size < pending.length) store(pending[size++], trail, point, event, now, distance);
        else if (better(event, distance, pending[worst])) store(pending[worst], trail, point, event, now, distance);
    }

    private static boolean better(Event event, double distance, Pending other) {
        return event.priority > other.event.priority || event.priority == other.event.priority && distance < other.distance;
    }

    private static void store(Pending slot, long trail, long point, Event event, long now, double distance) {
        slot.trail = trail;
        slot.point = point;
        slot.event = event;
        slot.observedAt = now;
        slot.distance = distance;
    }

    public void postNext(long deliveryToken, long now, double x, double y, double z, double range) {
        if (deliveryToken < 0 || deliveryToken != token) { discardPending(); return; }
        if (nextPost != 0 && now - nextPost < 0) return;
        int best = -1;
        double rangeSquared = range * range;
        for (int i = size - 1; i >= 0; i--) {
            Pending notice = pending[i];
            notice.distance = distance(notice.point, x, y, z);
            if (now - notice.observedAt >= EXPIRY || notice.distance > rangeSquared) {
                remove(i);
                if (best == size) best = i;
            } else if (best < 0 || better(notice.event, notice.distance, pending[best])) best = i;
        }
        if (best < 0) return;
        Pending notice = pending[best];
        long point = notice.point;
        IslandManager.post("DrillTrail:" + notice.trail, IslandManager.DRILL_TRAIL, notice.event.type, notice.event.title,
                TrailMath.x(point) + ", " + TrailMath.y(point) + ", " + TrailMath.z(point),
                null, notice.event.priority, 0, 0);
        nextPost = now + INTERVAL;
        remove(best);
    }

    private void remove(int index) {
        Pending removed = pending[index];
        pending[index] = pending[--size];
        pending[size] = removed;
    }

    private static double distance(long point, double x, double y, double z) {
        double dx = TrailMath.x(point) + .5 - x, dy = TrailMath.y(point) + .5 - y, dz = TrailMath.z(point) + .5 - z;
        return dx * dx + dy * dy + dz * dz;
    }
}
