package com.scrimmy.client.island;

/** Cached, measured idle geometry. No text preparation or allocations on the render path. */
final class IslandIdleLayout {
    static final float PADDING = 14, SPACING = 14, MIN_WIDTH = 60;
    private final float[] widths = new float[9];
    private final float[] positions = new float[9];
    private final int[] order = new int[9];
    private float logo, row, widest;
    private int count, selected;
    private float transition;

    void update(float logoWidth, float[] measured, int[] visibleOrder, int visibleCount) {
        boolean changed = logo != logoWidth || count != visibleCount;
        for (int i = 0; i < visibleCount; i++) {
            int index = visibleOrder[i];
            changed |= order[i] != index || widths[index] != measured[index];
        }
        if (!changed) return;
        logo = logoWidth; count = visibleCount; row = logo; widest = 0;
        for (int i = 0; i < count; i++) {
            int index = order[i] = visibleOrder[i];
            float item = widths[index] = measured[index];
            if (i > 0 || logo > 0) row += SPACING;
            positions[i] = row;
            row += item;
            widest = Math.max(widest, item);
        }
    }

    void select(double now, double interval) {
        double cycle = now / interval;
        selected = count == 0 ? 0 : (int)((long)cycle % count);
        transition = (float)Math.min(1, (cycle - Math.floor(cycle)) * interval / .25);
    }

    int selected() { return selected; }
    float transition() { return transition; }
    float widgetX(int position, boolean rotate) { return positions[rotate ? 0 : position]; }

    static boolean hasContent(String value) {
        return value != null && !value.isBlank() && !value.equals("n/a") && !value.endsWith(" n/a");
    }

    static float anchor(float screenWidth, float offset, float scale) {
        float margin = MIN_WIDTH * scale / 2 + 4;
        return Math.clamp(screenWidth / 2 + offset, margin, Math.max(margin, screenWidth - margin));
    }

    static float available(float screenWidth, float anchor, float scale) {
        // Fit around the fixed anchor instead of moving it when content grows near an edge.
        return Math.max(38, Math.min((screenWidth - 16) / scale,
            2 * Math.min(anchor - 4, screenWidth - anchor - 4) / scale));
    }

    float contentWidth(boolean rotate, boolean peek) {
        float result = row;
        if (rotate) {
            float item = count == 0 ? 0 : widths[order[selected]];
            // Both labels are visible during the existing rotation crossfade.
            if (count > 1 && transition < 1)
                item = Math.max(item, widths[order[(selected + count - 1) % count]]);
            result = logo + (count > 0 && logo > 0 ? SPACING : 0) + item;
        }
        return peek ? Math.max(result, widest) : result;
    }

    float width(boolean rotate, boolean peek) {
        return Math.max(MIN_WIDTH, contentWidth(rotate, peek) + 2 * PADDING);
    }
}
