package com.scrimmy.client.hud;

import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Client-only positions and the default geometry supplied by each HUD renderer. */
public final class HudLayout {
    private static final List<Element> ELEMENTS = new ArrayList<>();
    private static final Map<String, Position> POSITIONS = new LinkedHashMap<>();

    private HudLayout() {}

    public static Element register(String id, String name, DefaultBounds defaults) {
        return register(id, name, defaults, false);
    }

    /** Centered elements keep their own center as they grow, even on an edge anchor. */
    public static Element register(String id, String name, DefaultBounds defaults, boolean centered) {
        Element element = new Element(name, defaults, centered, position(id));
        ELEMENTS.add(element);
        return element;
    }

    public static Element[] elements() {
        return ELEMENTS.toArray(Element[]::new);
    }

    private static Position position(String id) {
        return POSITIONS.computeIfAbsent(id, key -> new Position());
    }

    public static void load(JsonObject entries) {
        reset();
        for (var entry : entries.entrySet()) {
            try {
                JsonObject json = entry.getValue().getAsJsonObject();
                int column = json.get("column").getAsInt(), row = json.get("row").getAsInt();
                float x = json.get("offsetX").getAsFloat(), y = json.get("offsetY").getAsFloat();
                if (column >= 0 && column <= 2 && row >= 0 && row <= 2 && Float.isFinite(x) && Float.isFinite(y))
                    position(entry.getKey()).set(column, row, x, y);
            } catch (RuntimeException ignored) {
                // A malformed position leaves just that element at its default.
            }
        }
    }

    public static JsonObject save() {
        JsonObject entries = new JsonObject();
        for (var entry : POSITIONS.entrySet()) {
            Position position = entry.getValue();
            if (!position.customized) continue;
            JsonObject json = new JsonObject();
            json.addProperty("column", position.column);
            json.addProperty("row", position.row);
            json.addProperty("offsetX", position.x);
            json.addProperty("offsetY", position.y);
            entries.add(entry.getKey(), json);
        }
        return entries;
    }

    public static void reset() {
        for (Position position : POSITIONS.values()) position.customized = false;
    }

    @FunctionalInterface
    public interface DefaultBounds {
        void measure(Bounds bounds, int screenWidth, int screenHeight);
    }

    public static final class Element {
        private final String name;
        private final DefaultBounds defaults;
        private final boolean centered;
        private final Position position;
        private final Bounds renderBounds = new Bounds();

        private Element(String name, DefaultBounds defaults, boolean centered, Position position) {
            this.name = name;
            this.defaults = defaults;
            this.centered = centered;
            this.position = position;
        }

        public String name() { return name; }
        public boolean customized() { return position.customized; }

        public boolean reset() {
            boolean changed = position.customized;
            position.customized = false;
            return changed;
        }

        public void defaultBounds(Bounds bounds, int screenWidth, int screenHeight) {
            defaults.measure(bounds, screenWidth, screenHeight);
        }

        public void bounds(Bounds bounds, int screenWidth, int screenHeight) {
            defaultBounds(bounds, screenWidth, screenHeight);
            if (customized()) resolve(bounds, bounds.width, bounds.height, screenWidth, screenHeight);
            else {
                // A legacy default may be partly clipped in a very small window.
                // Keep its editor handle reachable without affecting its in-game position.
                bounds.fit(screenWidth, screenHeight);
            }
        }

        /** Borrowed geometry for the renderer's actual content size. Call only for a custom position. */
        public Bounds place(int screenWidth, int screenHeight, float width, float height) {
            resolve(renderBounds, width, height, screenWidth, screenHeight);
            return renderBounds;
        }

        private void resolve(Bounds bounds, float width, float height, int sw, int sh) {
            bounds.set(0, 0, width, height);
            bounds.fit(sw, sh);
            float horizontal = position.column * .5f, vertical = position.row * .5f;
            if (centered) {
                float cx = safeCenter(sw * horizontal + position.x, bounds.width, sw);
                float cy = safeCenter(sh * vertical + position.y, bounds.height, sh);
                bounds.resize(Math.min(1, Math.min(2 * Math.min(cx, sw - cx) / bounds.width,
                        2 * Math.min(cy, sh - cy) / bounds.height)));
                bounds.x = cx - bounds.width / 2;
                bounds.y = cy - bounds.height / 2;
            } else {
                bounds.x = clampOrigin((sw - bounds.width) * horizontal + position.x, bounds.width, sw);
                bounds.y = clampOrigin((sh - bounds.height) * vertical + position.y, bounds.height, sh);
            }
        }

        private static float safeCenter(float value, float size, int screen) {
            // Recover a reachable center if an old offset is outside a reduced viewport.
            if (value <= 0 || value >= screen) return Math.clamp(value, size / 2, screen - size / 2);
            return value;
        }

        public boolean move(float x, float y, Bounds bounds, int sw, int sh) {
            x = clampOrigin(x, bounds.width, sw);
            y = clampOrigin(y, bounds.height, sh);
            if (Math.abs(x - bounds.x) < .001f && Math.abs(y - bounds.y) < .001f) return false;
            float cx = x + bounds.width / 2, cy = y + bounds.height / 2;
            int column = nearest(cx, sw), row = nearest(cy, sh);
            position.set(column, row, centered ? cx - sw * column * .5f : x - (sw - bounds.width) * column * .5f,
                    centered ? cy - sh * row * .5f : y - (sh - bounds.height) * row * .5f);
            return true;
        }

        private static int nearest(float center, int screen) {
            return Math.clamp(Math.round(2 * center / screen), 0, 2);
        }
    }

    public static float clampOrigin(float value, float size, int screen) {
        return Math.clamp(value, 0, Math.max(0, screen - size));
    }

    public static final class Bounds {
        public float x, y, width, height, scale;

        public void set(float x, float y, float width, float height) {
            this.x = x;
            this.y = y;
            this.width = Math.max(1, width);
            this.height = Math.max(1, height);
            scale = 1;
        }

        private void fit(int screenWidth, int screenHeight) {
            resize(Math.min(1, Math.min(screenWidth / width, screenHeight / height)));
            x = clampOrigin(x, width, screenWidth);
            y = clampOrigin(y, height, screenHeight);
        }

        private void resize(float fit) {
            scale *= fit;
            width *= fit;
            height *= fit;
        }

        public boolean contains(double px, double py) {
            return px >= x && px < x + width && py >= y && py < y + height;
        }
    }

    private static final class Position {
        private int column, row;
        private float x, y;
        private boolean customized;

        private void set(int column, int row, float x, float y) {
            this.column = column;
            this.row = row;
            this.x = x;
            this.y = y;
            customized = true;
        }
    }
}
