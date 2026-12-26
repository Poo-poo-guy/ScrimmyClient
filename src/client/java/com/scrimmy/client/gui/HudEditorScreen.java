package com.scrimmy.client.gui;

import com.scrimmy.client.ScrimmyClient;
import com.scrimmy.client.animation.Animation;
import com.scrimmy.client.animation.AnimationClock;
import com.scrimmy.client.animation.Easing;
import com.scrimmy.client.config.ConfigStore;
import com.scrimmy.client.hud.HudLayout;
import com.scrimmy.client.island.IslandHud;
import com.scrimmy.client.module.visual.LuckyRoll;
import com.scrimmy.client.notification.NotificationRenderer;
import com.scrimmy.client.render.ClientFonts;
import com.scrimmy.client.render.RoundedRenderer;
import com.scrimmy.client.theme.GlassStyle;
import com.scrimmy.client.theme.UiTokens;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ARGB;
import org.lwjgl.glfw.GLFW;

public final class HudEditorScreen extends Screen {
    private static final int LABEL_HEIGHT = 14, BUTTON_WIDTH = 66, BUTTON_HEIGHT = 22, GAP = 4;
    private static final float SNAP_DISTANCE = 7, SNAP_FULL = 3;
    private final ConfigStore config;
    private final LuckyRoll luckyRoll = ScrimmyClient.MODULES.find(LuckyRoll.class);
    private final Entry[] entries;
    private final Control reset = new Control("Reset");
    private final Control resetAll = new Control("Reset all");
    private final Control done = new Control("Done");
    private final Animation fade = new Animation();
    private final SnapAxis horizontal = new SnapAxis(), vertical = new SnapAxis();
    private final RoundedRenderer.ReusablePanel scrim = new RoundedRenderer.ReusablePanel();
    private ScreenRectangle viewport;
    private Entry selected, dragging;
    private double pressX, pressY;
    private float grabX, grabY;
    private int fontRevision = -1;
    private boolean moved, closing, changed;

    public HudEditorScreen(ConfigStore config) {
        super(Component.literal("Edit HUD"));
        this.config = config;
        HudLayout.Element[] elements = HudLayout.elements();
        // Each Island style keeps its own position; only the one in use can be moved.
        String unused = IslandHud.usesSlim() ? "Island" : "Island Strip";
        elements = java.util.Arrays.stream(elements).filter(element -> !element.name().equals(unused))
                .toArray(HudLayout.Element[]::new);
        entries = new Entry[elements.length];
        for (int i = 0; i < entries.length; i++) entries[i] = new Entry(elements[i]);
    }

    @Override protected void init() {
        viewport = new ScreenRectangle(0, 0, width, height);
        dragging = null;
        horizontal.active = vertical.active = false;
        int buttonWidth = Math.min(BUTTON_WIDTH, Math.max(1, (width - 4 * GAP) / 3));
        int left = (width - 3 * buttonWidth - 2 * GAP) / 2;
        int top = Math.max(0, height - BUTTON_HEIGHT - GAP);
        reset.position(left, top, buttonWidth);
        resetAll.position(left + buttonWidth + GAP, top, buttonWidth);
        done.position(left + 2 * (buttonWidth + GAP), top, buttonWidth);
        prepareLabels();
        measure();
    }

    @Override public void tick() { prepareLabels(); }

    private void prepareLabels() {
        if (fontRevision == ClientFonts.revision()) return;
        fontRevision = ClientFonts.revision();
        reset.prepare();
        resetAll.prepare();
        done.prepare();
        for (Entry entry : entries) entry.label = ClientFonts.retain(entry.element.name(), false);
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float delta) {}

    @Override public void onClose() {
        closing = true;
        dragging = null;
        horizontal.active = vertical.active = false;
    }

    @Override public void removed() {
        if (changed) config.save();
    }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        var theme = ScrimmyClient.THEME;
        boolean animated = theme.animations.get();
        double dt = AnimationClock.UI.delta() * theme.animationSpeed.get();
        float opacity = transition(fade, !closing, dt, animated);
        if (closing && opacity <= UiTokens.MIN_ALPHA) {
            minecraft.setScreen(null);
            return;
        }
        double mx = minecraft.mouseHandler.getScaledXPos(minecraft.getWindow());
        double my = minecraft.mouseHandler.getScaledYPos(minecraft.getWindow());
        if (dragging != null && moved) drag(mx, my);

        g.nextStratum();
        shape(scrim, g, 0, 0, width, height, 0, GlassStyle.alpha(GlassStyle.SCRIM, opacity), false);
        luckyRoll.renderGuide(g);
        IslandHud.render(g);
        NotificationRenderer.render(g);
        g.nextStratum();
        measure();

        int accent = ARGB.opaque(GlassStyle.accent());
        drawGuide(g, horizontal, true, accent, opacity, dt, animated);
        drawGuide(g, vertical, false, accent, opacity, dt, animated);
        Entry hovered = closing ? null : dragging != null ? dragging : entryAt(mx, my);
        for (Entry entry : entries) if (entry != selected && entry != hovered)
            drawEntry(g, entry, false, accent, opacity, dt, animated);
        if (selected != null && selected != hovered) drawEntry(g, selected, true, accent, opacity, dt, animated);
        if (hovered != null) drawEntry(g, hovered, true, accent, opacity, dt, animated);

        reset.draw(g, mx, my, selected != null, accent, opacity);
        resetAll.draw(g, mx, my, true, accent, opacity);
        done.draw(g, mx, my, true, accent, opacity);
    }

    private void measure() {
        for (int i = 0; i < entries.length; i++) {
            Entry entry = entries[i];
            var bounds = entry.bounds;
            entry.element.bounds(bounds, width, height);
            entry.labelWidth = Math.min(width, (int) Math.ceil(entry.label.width()) + 8);
            entry.labelX = Math.round(HudLayout.clampOrigin(bounds.x + (bounds.width - entry.labelWidth) / 2, entry.labelWidth, width));
            int above = (int) Math.floor(bounds.y) - LABEL_HEIGHT - 2;
            int below = (int) Math.ceil(bounds.y + bounds.height) + 2;
            int start = above >= 0 ? above : below;
            int alternate = above >= 0 ? below : above;
            entry.labelY = Math.round(HudLayout.clampOrigin(start, LABEL_HEIGHT, height));
            if (labelFree(entry, i, start)) entry.labelY = start;
            else if (labelFree(entry, i, alternate)) entry.labelY = alternate;
            else {
                for (int lane = 1; lane <= entries.length; lane++) {
                    int down = below + lane * LABEL_HEIGHT, up = above - lane * LABEL_HEIGHT;
                    if (labelFree(entry, i, down)) { entry.labelY = down; break; }
                    if (labelFree(entry, i, up)) { entry.labelY = up; break; }
                }
            }
        }
    }

    private boolean labelFree(Entry entry, int index, int y) {
        if (y < 0 || y + LABEL_HEIGHT > height || reset.overlaps(entry.labelX, y, entry.labelWidth)
                || resetAll.overlaps(entry.labelX, y, entry.labelWidth) || done.overlaps(entry.labelX, y, entry.labelWidth)) return false;
        for (int i = 0; i < index; i++) {
            Entry other = entries[i];
            if (entry.labelX < other.labelX + other.labelWidth && entry.labelX + entry.labelWidth > other.labelX
                    && y < other.labelY + LABEL_HEIGHT && y + LABEL_HEIGHT > other.labelY) return false;
        }
        return true;
    }

    private Entry entryAt(double x, double y) {
        if (reset.contains(x, y) || resetAll.contains(x, y) || done.contains(x, y)) return null;
        Entry hit = null;
        float smallest = Float.POSITIVE_INFINITY;
        for (Entry entry : entries) {
            if (x >= entry.labelX && x < entry.labelX + entry.labelWidth && y >= entry.labelY && y < entry.labelY + LABEL_HEIGHT)
                return entry;
            float area = entry.bounds.width * entry.bounds.height;
            if (area < smallest && entry.bounds.contains(x, y)) {
                hit = entry;
                smallest = area;
            }
        }
        return hit;
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (closing) return true;
        double x = event.x(), y = event.y();
        if (event.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            if (done.contains(x, y)) { onClose(); return true; }
            if (resetAll.contains(x, y)) {
                for (Entry entry : entries) changed |= entry.element.reset();
                measure();
                return true;
            }
            if (reset.contains(x, y)) { resetSelected(); return true; }
            selected = dragging = entryAt(x, y);
            if (dragging != null) {
                var bounds = dragging.bounds;
                pressX = x;
                pressY = y;
                grabX = (float) ((x - bounds.x) / bounds.width);
                grabY = (float) ((y - bounds.y) / bounds.height);
                moved = false;
            }
        } else if (event.button() == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            Entry hit = entryAt(x, y);
            if (hit != null) {
                selected = hit;
                resetSelected();
            }
        }
        return true;
    }

    @Override public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (dragging != null && event.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            moved |= Math.abs(event.x() - pressX) > .25 || Math.abs(event.y() - pressY) > .25;
            if (moved) drag(event.x(), event.y());
        }
        return true;
    }

    @Override public boolean mouseReleased(MouseButtonEvent event) {
        if (event.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            dragging = null;
            horizontal.active = vertical.active = false;
        }
        return true;
    }

    private void drag(double mouseX, double mouseY) {
        long window = minecraft.getWindow().handle();
        boolean shift = GLFW.glfwGetKey(window, GLFW.GLFW_KEY_LEFT_SHIFT) == GLFW.GLFW_PRESS
                || GLFW.glfwGetKey(window, GLFW.GLFW_KEY_RIGHT_SHIFT) == GLFW.GLFW_PRESS;
        var bounds = dragging.bounds;
        float x = HudLayout.clampOrigin((float) (mouseX - bounds.width * grabX), bounds.width, width);
        float y = HudLayout.clampOrigin((float) (mouseY - bounds.height * grabY), bounds.height, height);
        horizontal.active = vertical.active = false;
        if (!shift) {
            x = snap(horizontal, true, x, bounds.width, width);
            y = snap(vertical, false, y, bounds.height, height);
        }
        if (dragging.element.move(x, y, bounds, width, height)) {
            changed = true;
            dragging.element.bounds(bounds, width, height);
        }
    }

    private float snap(SnapAxis snap, boolean xAxis, float start, float size, int screen) {
        snap.distance = SNAP_DISTANCE;
        snap.consider(0, 0, start, size, screen);
        snap.consider(screen / 2f, size / 2, start, size, screen);
        snap.consider(screen, size, start, size, screen);
        for (Entry entry : entries) {
            if (entry == dragging) continue;
            var bounds = entry.bounds;
            float other = xAxis ? bounds.x : bounds.y;
            float extent = xAxis ? bounds.width : bounds.height;
            for (int target = 0; target <= 2; target++) {
                float line = other + target * extent / 2;
                for (int source = 0; source <= 2; source++)
                    snap.consider(line, source * size / 2, start, size, screen);
            }
        }
        if (!snap.active) return start;
        float strength = Math.clamp((SNAP_DISTANCE - snap.distance) / (SNAP_DISTANCE - SNAP_FULL), 0, 1);
        return start + snap.delta * strength * strength * (3 - 2 * strength);
    }

    @Override public boolean keyPressed(KeyEvent event) {
        if (closing) return true;
        boolean shift = (event.modifiers() & GLFW.GLFW_MOD_SHIFT) != 0;
        switch (event.key()) {
            case GLFW.GLFW_KEY_ESCAPE, GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> onClose();
            case GLFW.GLFW_KEY_TAB -> {
                if (entries.length == 0) return true;
                int index = shift ? 0 : -1;
                for (int i = 0; i < entries.length; i++) if (entries[i] == selected) { index = i; break; }
                selected = entries[Math.floorMod(index + (shift ? -1 : 1), entries.length)];
            }
            case GLFW.GLFW_KEY_DELETE -> resetSelected();
            case GLFW.GLFW_KEY_LEFT -> nudge(shift ? -10 : -1, 0);
            case GLFW.GLFW_KEY_RIGHT -> nudge(shift ? 10 : 1, 0);
            case GLFW.GLFW_KEY_UP -> nudge(0, shift ? -10 : -1);
            case GLFW.GLFW_KEY_DOWN -> nudge(0, shift ? 10 : 1);
            default -> { return super.keyPressed(event); }
        }
        return true;
    }

    private void resetSelected() {
        if (selected != null) {
            dragging = null;
            horizontal.active = vertical.active = false;
            changed |= selected.element.reset();
            measure();
        }
    }

    private void nudge(int dx, int dy) {
        if (selected == null || dragging != null) return;
        var bounds = selected.bounds;
        changed |= selected.element.move(bounds.x + dx, bounds.y + dy, bounds, width, height);
        measure();
    }

    private void drawEntry(GuiGraphics g, Entry entry, boolean highlighted, int accent, float opacity, double dt, boolean animated) {
        var bounds = entry.bounds;
        float focus = transition(entry.focus, highlighted, dt, animated);
        int color = GlassStyle.alpha(accent, opacity * (.5f + .5f * focus));
        int x = (int) Math.floor(bounds.x), y = (int) Math.floor(bounds.y);
        int w = (int) Math.ceil(bounds.x + bounds.width) - x, h = (int) Math.ceil(bounds.y + bounds.height) - y;
        shape(entry.outline, g, x, y, w, h, GlassStyle.radius(GlassStyle.SMALL), color, true);
        shape(entry.tag, g, entry.labelX, entry.labelY, entry.labelWidth, LABEL_HEIGHT,
                GlassStyle.radius(GlassStyle.SMALL), GlassStyle.alpha(GlassStyle.tint(accent), opacity * (.77f + .23f * focus)), false);
        drawLabel(g, entry.label, entry.labelX, entry.labelY + 2, entry.labelWidth,
                GlassStyle.alpha(highlighted ? GlassStyle.readableText(accent) : GlassStyle.TEXT, opacity));
    }

    private void drawGuide(GuiGraphics g, SnapAxis snap, boolean xAxis, int accent, float opacity, double dt, boolean animated) {
        float alpha = transition(snap.fade, snap.active, dt, animated);
        int line = Math.clamp(Math.round(snap.line), 0, Math.max(0, (xAxis ? width : height) - 1));
        shape(snap.shape, g, xAxis ? line : 0, xAxis ? 0 : line, xAxis ? 1 : width, xAxis ? height : 1,
                0, GlassStyle.alpha(accent, .62f * opacity * alpha), false);
    }

    private void shape(RoundedRenderer.ReusablePanel panel, GuiGraphics g, int x, int y, int w, int h,
                       int radius, int color, boolean outline) {
        if (color >>> 24 == 0) return;
        g.pose().pushMatrix().translate(x + w / 2f, y);
        if (outline) panel.outline(g, w, h, radius, color, viewport);
        else panel.fill(g, w, h, radius, color, viewport);
        g.pose().popMatrix();
    }

    private void drawLabel(GuiGraphics g, ClientFonts.RetainedLabel label, int x, int y, int w, int color) {
        float textWidth = label.width();
        float scale = Math.min(1, Math.max(1, w - 4) / Math.max(1, textWidth));
        g.pose().pushMatrix().translate(x + (w - textWidth * scale) / 2, y).scale(scale);
        label.draw(g, 0, 0, color, viewport);
        g.pose().popMatrix();
    }

    private static float transition(Animation animation, boolean visible, double dt, boolean animated) {
        if (!animated) animation.snap(visible ? 1 : 0);
        return Math.clamp(animation.tween(visible ? 1 : 0, dt, UiTokens.TRANSITION, Easing.OUT_CUBIC, 0), 0, 1);
    }

    private static final class Entry {
        final HudLayout.Element element;
        final HudLayout.Bounds bounds = new HudLayout.Bounds();
        final RoundedRenderer.ReusablePanel outline = new RoundedRenderer.ReusablePanel(), tag = new RoundedRenderer.ReusablePanel();
        final Animation focus = new Animation();
        ClientFonts.RetainedLabel label;
        int labelX, labelY, labelWidth;
        Entry(HudLayout.Element element) { this.element = element; }
    }

    private static final class SnapAxis {
        final Animation fade = new Animation();
        final RoundedRenderer.ReusablePanel shape = new RoundedRenderer.ReusablePanel();
        float distance, delta, line;
        boolean active;

        void consider(float line, float offset, float start, float size, int screen) {
            float target = line - offset;
            float delta = target - start;
            float distance = Math.abs(delta);
            if (distance >= this.distance || target < -.001f || target + size > screen + .001f) return;
            this.distance = distance;
            this.delta = delta;
            this.line = line;
            active = true;
        }
    }

    private final class Control {
        final String text;
        final Animation hover = new Animation();
        final RoundedRenderer.ReusablePanel panel = new RoundedRenderer.ReusablePanel(), fill = new RoundedRenderer.ReusablePanel();
        ClientFonts.RetainedLabel label;
        int x, y, w;

        Control(String text) { this.text = text; }
        void prepare() { label = ClientFonts.retain(text, true); }
        void position(int x, int y, int w) { this.x = x; this.y = y; this.w = w; }
        boolean contains(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + BUTTON_HEIGHT; }
        boolean overlaps(int left, int top, int width) {
            return left < x + w && left + width > x && top < y + BUTTON_HEIGHT && top + LABEL_HEIGHT > y;
        }

        void draw(GuiGraphics g, double mx, double my, boolean enabled, int accent, float opacity) {
            int radius = GlassStyle.radius(GlassStyle.MEDIUM);
            shape(panel, g, x, y, w, BUTTON_HEIGHT, radius, GlassStyle.alpha(GlassStyle.tint(accent), opacity), false);
            float state = GlassStyle.rowState(hover, !closing && enabled && contains(mx, my), dragging != null);
            shape(fill, g, x, y, w, BUTTON_HEIGHT, radius, GlassStyle.alpha(GlassStyle.selected(GlassStyle.row(state), accent), opacity), false);
            drawLabel(g, label, x, y + 6, w, GlassStyle.alpha(enabled ? GlassStyle.TEXT : GlassStyle.MUTED, opacity));
        }
    }
}
