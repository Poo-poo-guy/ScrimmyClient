package com.scrimmy.client.gui;

import com.scrimmy.client.ScrimmyClient;
import com.scrimmy.client.animation.Animation;
import com.scrimmy.client.animation.AnimationClock;
import com.scrimmy.client.module.client.RtpMapper;
import com.scrimmy.client.render.ClientFonts;
import com.scrimmy.client.render.ClientFonts.RetainedLabel;
import com.scrimmy.client.render.PanelBlur;
import com.scrimmy.client.render.RoundedRenderer;
import com.scrimmy.client.rtp.RtpMapData;
import com.scrimmy.client.rtp.RtpMapData.Group;
import com.scrimmy.client.rtp.RtpMapData.Landing;
import com.scrimmy.client.theme.GlassStyle;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ARGB;
import net.minecraft.world.level.Level;
import org.lwjgl.glfw.GLFW;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import static com.scrimmy.client.rtp.RtpMapData.GRID_SIZE;
import static com.scrimmy.client.rtp.RtpMapData.REGION_COUNT;

public final class RtpMapScreen extends Screen {
    private static final Group[] GROUPS = Group.values();
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss z", Locale.ROOT)
            .withZone(ZoneId.systemDefault());
    private static final int LEGEND_TOP = 36;
    private static final float HOVER_RADIUS = 6;
    private static final double PULSE_SECONDS = 2.4;
    private static final long AGE_RANGE_MILLIS = 86_400_000L;

    private final RtpMapper module;
    private final Screen parent;
    private final PanelBlur blur = new PanelBlur();
    private final Animation opening = new Animation();
    private final GlassRows buttons = new GlassRows(2);
    private final RoundedRenderer.DotBatch dots = new RoundedRenderer.DotBatch();
    private final ScreenRectangle[] cells = new ScreenRectangle[REGION_COUNT];
    private final ScreenRectangle[] mapClips = new ScreenRectangle[SidebarMotion.WINDOW_SCALE_STEPS + 1];
    private final RetainedLabel[] numbers = new RetainedLabel[REGION_COUNT];
    private final RetainedLabel[] shadows = new RetainedLabel[REGION_COUNT];
    private final RetainedLabel[] counters = new RetainedLabel[REGION_COUNT];
    private final RetainedLabel[] legend = new RetainedLabel[GROUPS.length];
    private final int[] counts = new int[REGION_COUNT];
    private final int[] displayedCounts = new int[REGION_COUNT];
    private final float[] legendX = new float[GROUPS.length], legendY = new float[GROUPS.length];
    private float[] dotX = new float[0], dotY = new float[0];
    private ScreenRectangle viewport, panel, map, clearButton, confirmButton;
    private int cellSize, halfExtent, plottedCount, centerRadius, revision = -1, fontRevision = -1;
    private int ringSize;
    private int selected = -1, hovered = -1;
    private float opacity, scale = 1;
    private boolean closing, confirming, clearFailed;
    private RetainedLabel heading, total, centerStats, selectedDetails, clear, confirm, cancel, question, saveError;
    private RetainedLabel xAxis, zAxis, minX, maxX, minZ, maxZ;
    private RetainedLabel tooltipCoords, tooltipRegion, tooltipTime, tooltipCommand, tooltipDistance;
    private int tooltipWidth;

    public RtpMapScreen(RtpMapper module, Screen parent) {
        super(Component.literal("RTP region map"));
        this.module = module;
        this.parent = parent;
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void renderBackground(GuiGraphics g, int mx, int my, float delta) {}

    @Override protected void init() {
        viewport = new ScreenRectangle(0, 0, width, height);
        int panelWidth = Math.max(1, Math.min(640, width - 16));
        int legendColumns = panelWidth >= 428 ? 6 : panelWidth >= 240 ? 3 : 2;
        int legendRows = (GROUPS.length + legendColumns - 1) / legendColumns;
        int mapOffset = LEGEND_TOP + 15 + legendRows * 14;
        cellSize = Math.max(1, Math.min((panelWidth - 68) / GRID_SIZE, (height - mapOffset - 44) / GRID_SIZE));
        int size = GRID_SIZE * cellSize, panelHeight = mapOffset + size + 30;
        panel = new ScreenRectangle((width - panelWidth) / 2, (height - panelHeight) / 2, panelWidth, panelHeight);
        map = new ScreenRectangle(panel.left() + (panelWidth - size) / 2 + 19, panel.top() + mapOffset, size, size);
        for (int i = 0; i < REGION_COUNT; i++) {
            cells[i] = new ScreenRectangle(map.left() + i % GRID_SIZE * cellSize,
                    map.top() + i / GRID_SIZE * cellSize, cellSize, cellSize);
        }
        for (int i = 0; i < GROUPS.length; i++) {
            legendX[i] = panel.left() + 11 + i % legendColumns * (panelWidth - 22f) / legendColumns;
            legendY[i] = panel.top() + LEGEND_TOP + i / legendColumns * 14;
        }
        for (int i = 0; i < mapClips.length; i++) {
            float stepScale = scaleAt(i);
            int left = (int) Math.floor(scaledFromCenter(map.left(), width, stepScale));
            int top = (int) Math.floor(scaledFromCenter(map.top(), height, stepScale));
            int right = (int) Math.ceil(scaledFromCenter(map.right(), width, stepScale));
            int bottom = (int) Math.ceil(scaledFromCenter(map.bottom(), height, stepScale));
            mapClips[i] = new ScreenRectangle(left, top, right - left, bottom - top);
        }
        clearButton = new ScreenRectangle(panel.right() - 80, map.bottom() + 6, 70, 18);
        confirmButton = new ScreenRectangle(clearButton.left() - 76, clearButton.top(), 70, 18);
        revision = -1;
        tick();
    }

    @Override public void tick() {
        boolean fontChanged = fontRevision != ClientFonts.revision();
        if (fontChanged) {
            fontRevision = ClientFonts.revision();
            prepareLabels();
        }
        if (fontChanged || centerRadius != module.centerRadius() || halfExtent != module.halfExtent()
                || revision != module.data().revision()) refresh();
        updateHover();
    }

    private void prepareLabels() {
        heading = ClientFonts.retain("RTP region map", true);
        clear = ClientFonts.retain("Clear map", false);
        confirm = ClientFonts.retain("Confirm", true);
        cancel = ClientFonts.retain("Cancel", false);
        question = ClientFonts.retain("Clear saved landings?", false);
        saveError = ClientFonts.retain("Could not clear the map", false);
        xAxis = ClientFonts.retain("X", true);
        zAxis = ClientFonts.retain("Z", true);
        for (int i = 0; i < GROUPS.length; i++) legend[i] = ClientFonts.retain(GROUPS[i].label, false);
        for (int i = 0; i < REGION_COUNT; i++) {
            String number = Integer.toString(i + 1);
            numbers[i] = ClientFonts.retain(number, true);
            shadows[i] = ClientFonts.retain(number, true);
        }
        Arrays.fill(counters, null);
        total = minX = null;
    }

    private void refresh() {
        RtpMapData data = module.data();
        revision = data.revision();
        if (minX == null || halfExtent != module.halfExtent()) {
            halfExtent = module.halfExtent();
            String extent = BigDecimal.valueOf(halfExtent, 3).stripTrailingZeros().toPlainString() + "k";
            minX = ClientFonts.retain("-" + extent, false);
            minZ = ClientFonts.retain("-" + extent, false);
            maxX = ClientFonts.retain("+" + extent, false);
            maxZ = ClientFonts.retain("+" + extent, false);
        }
        List<Landing> landings = data.landings();
        int size = landings.size();
        if (total == null || plottedCount != size) total = ClientFonts.retain("Total landings  " + size, true);
        plottedCount = size;
        centerRadius = module.centerRadius();
        double diameter = centerRadius * (double) map.width() / halfExtent;
        ringSize = diameter <= Math.hypot(map.width(), map.height()) ? Math.max(2, (int) Math.round(diameter)) : 0;
        if (dotX.length < size) {
            int capacity = Math.max(size, Math.max(16, dotX.length * 2));
            dotX = new float[capacity];
            dotY = new float[capacity];
        }
        dots.reserve(size * 2 + 4);
        Arrays.fill(counts, 0);
        int inCenter = 0;
        for (int i = 0; i < size; i++) {
            Landing landing = landings.get(i);
            dotX[i] = project(landing.x(), map.left());
            dotY[i] = project(landing.z(), map.top());
            counts[landing.region() - 1]++;
            if (landing.distanceFromCenter() <= centerRadius) inCenter++;
        }
        double percent = size == 0 ? 0 : 100.0 * inCenter / size;
        centerStats = ClientFonts.retain(String.format(Locale.ROOT, "Inside center  %d (%.1f%%)", inCenter, percent), false);
        for (int i = 0; i < REGION_COUNT; i++) {
            if (counters[i] == null || displayedCounts[i] != counts[i]) {
                counters[i] = ClientFonts.retain(Integer.toString(counts[i]), false);
                displayedCounts[i] = counts[i];
            }
        }
        updateSelection();
        hovered = -1;
    }

    private float project(double coordinate, int origin) {
        return origin + (float) (RtpMapData.fraction(coordinate, halfExtent) * map.width());
    }

    private void updateSelection() {
        if (selected < 0) return;
        int region = selected + 1;
        selectedDetails = ClientFonts.retain("Region " + region + " · " + RtpMapData.group(region).label
                + " · " + counts[selected] + (counts[selected] == 1 ? " landing" : " landings"), false);
    }

    private void updateHover() {
        var window = minecraft.getWindow();
        double mx = local(minecraft.mouseHandler.getScaledXPos(window), width);
        double my = local(minecraft.mouseHandler.getScaledYPos(window), height);
        int hit = -1;
        if (!closing && !confirming && contains(map, mx, my)) {
            double closest = HOVER_RADIUS * HOVER_RADIUS;
            for (int i = plottedCount - 1; i >= 0; i--) {
                if (!onMap(dotX[i], dotY[i])) continue;
                double dx = mx - dotX[i], dy = my - dotY[i];
                double distance = dx * dx + dy * dy;
                if (distance < closest) {
                    hit = i;
                    closest = distance;
                }
            }
        }
        if (hit == hovered) return;
        hovered = hit;
        if (hit < 0) return;
        Landing landing = module.data().landings().get(hit);
        int region = landing.region();
        tooltipCoords = ClientFonts.retain(String.format(Locale.ROOT, "X %.2f   Z %.2f", landing.x(), landing.z()), true);
        tooltipRegion = ClientFonts.retain("Region " + region + " · " + RtpMapData.group(region).label, false);
        tooltipTime = ClientFonts.retain(TIME.format(Instant.ofEpochMilli(landing.time())), false);
        tooltipCommand = ClientFonts.retain(landing.command(), false);
        tooltipDistance = ClientFonts.retain(String.format(Locale.ROOT, "%.0f blocks from (0, 0)", landing.distanceFromCenter()), false);
        float metadataWidth = Math.max(tooltipTime.width(), Math.max(tooltipCommand.width(), tooltipDistance.width()));
        tooltipWidth = 18 + (int) Math.ceil(Math.max(metadataWidth, Math.max(tooltipCoords.width(), tooltipRegion.width())));
    }

    @Override public void render(GuiGraphics g, int mx, int my, float delta) {
        var theme = ScrimmyClient.THEME;
        boolean instant = !theme.animations.get() || theme.guiAnimations.get().equals("Off");
        double speed = theme.guiAnimations.get().equals("Fast") ? SidebarMotion.FAST_MULTIPLIER : 1;
        double elapsed = AnimationClock.UI.delta() * theme.animationSpeed.get() * speed;
        opacity = SidebarMotion.ease(opening, closing ? 0 : 1, elapsed, instant,
                closing ? SidebarMotion.WINDOW_CLOSE : SidebarMotion.WINDOW_OPEN, 0);
        if (closing && opacity <= SidebarMotion.EPSILON) {
            minecraft.setScreen(parent);
            return;
        }
        if (opacity <= SidebarMotion.EPSILON) return;
        int scaleStep = Math.round(opacity * SidebarMotion.WINDOW_SCALE_STEPS);
        scale = scaleAt(scaleStep);
        int mouseX = (int) local(mx, width), mouseY = (int) local(my, height);
        buttons.frame(mouseX, mouseY);
        blur.capture(minecraft);
        RoundedRenderer.rounded(g, 0, 0, width, height, 0, fade(GlassStyle.SCRIM));
        g.pose().pushMatrix().translate(width / 2f, height / 2f).scale(scale, scale).translate(-width / 2f, -height / 2f);
        g.nextStratum();
        RoundedRenderer.surface(g, panel.left(), panel.top(), panel.width(), panel.height(),
                GlassStyle.radius(GlassStyle.LARGE), opacity, blur.texture());
        g.nextStratum();
        grid(g);
        if (ringSize > 0) {
            int x = map.left() + (map.width() - ringSize) / 2;
            int y = map.top() + (map.height() - ringSize) / 2;
            RoundedRenderer.outline(g, x, y, ringSize, ringSize, ringSize / 2,
                    fade(0xff000000 | GlassStyle.accent()), mapClips[scaleStep]);
        }
        g.nextStratum();
        labels(g);
        g.nextStratum();
        markers(g, mapClips[scaleStep], !instant);
        if (hovered >= 0 && !closing && !confirming && contains(map, mouseX, mouseY)
                && Math.hypot(mouseX - dotX[hovered], mouseY - dotY[hovered]) < HOVER_RADIUS)
            tooltip(g, mouseX, mouseY);
        g.pose().popMatrix();
    }

    private void grid(GuiGraphics g) {
        RoundedRenderer.rounded(g, map.left(), map.top(), map.width(), map.height(), 5, fade(0xff9aa0ac));
        for (int i = 0; i < REGION_COUNT; i++) {
            ScreenRectangle cell = cells[i];
            int w = cellSize - (i % GRID_SIZE == GRID_SIZE - 1 ? 0 : 1);
            int h = cellSize - (i / GRID_SIZE == GRID_SIZE - 1 ? 0 : 1);
            RoundedRenderer.rounded(g, cell.left(), cell.top(), w, h, 2, fade(RtpMapData.group(i + 1).color));
            if (i == selected) {
                RoundedRenderer.rounded(g, cell.left(), cell.top(), w, h, 2, fade(0x33ffffff));
                RoundedRenderer.outline(g, cell.left() + 1, cell.top() + 1, w - 2, h - 2, 2, fade(0xffffffff));
            }
        }
    }

    private void labels(GuiGraphics g) {
        int headerY = panel.top() + 10;
        text(g, heading, panel.left() + 11, headerY, GlassStyle.TEXT);
        text(g, total, panel.right() - 11 - total.width(), headerY, GlassStyle.TEXT);
        text(g, centerStats, panel.right() - 11 - centerStats.width(), headerY + 12, GlassStyle.MUTED);
        for (int i = 0; i < GROUPS.length; i++) {
            RoundedRenderer.rounded(g, Math.round(legendX[i]), Math.round(legendY[i]) + 2, 6, 6, 3, fade(GROUPS[i].color));
            text(g, legend[i], legendX[i] + 10, legendY[i], GlassStyle.MUTED);
        }
        int top = map.top() - 12;
        text(g, minX, map.left(), top, GlassStyle.MUTED);
        centered(g, xAxis, map.left() + map.width() / 2f, top, GlassStyle.MUTED);
        text(g, maxX, map.right() - maxX.width(), top, GlassStyle.MUTED);
        text(g, minZ, map.left() - minZ.width() - 5, map.top() + 1, GlassStyle.MUTED);
        text(g, zAxis, map.left() - zAxis.width() - 9, map.top() + (map.height() - 9) / 2f, GlassStyle.MUTED);
        text(g, maxZ, map.left() - maxZ.width() - 5, map.bottom() - 10, GlassStyle.MUTED);
        float labelScale = Math.min(1, cellSize / 24f);
        for (int i = 0; i < REGION_COUNT; i++) {
            ScreenRectangle cell = cells[i];
            float left = cell.left() + cellSize / 2f, centerY = cell.top() + (cellSize - 9 * labelScale) / 2f;
            g.pose().pushMatrix().translate(left, centerY).scale(labelScale, labelScale);
            centered(g, shadows[i], .6f, .8f, 0x990c1020);
            centered(g, numbers[i], 0, 0, 0xffffffff);
            g.pose().popMatrix();
            float counterWidth = counters[i].width();
            float counterScale = Math.min(labelScale * .7f, Math.max(1, cellSize - 2) / Math.max(1f, counterWidth));
            g.pose().pushMatrix().translate(cell.right() - 2, cell.bottom() - 2 - 9 * counterScale).scale(counterScale, counterScale);
            text(g, counters[i], -counterWidth, 0, counts[i] == 0 ? 0x99ffffff : 0xffffffff);
            g.pose().popMatrix();
        }
        footer(g);
    }

    private void footer(GuiGraphics g) {
        int y = clearButton.top() + 5;
        if (confirming) {
            text(g, question, panel.left() + 11, y, GlassStyle.TEXT);
            button(g, confirmButton, confirm, 0, true);
            button(g, clearButton, cancel, 1, true);
        } else {
            if (clearFailed) text(g, saveError, panel.left() + 11, y, GlassStyle.TEXT);
            else if (selected >= 0) text(g, selectedDetails, panel.left() + 11, y, GlassStyle.TEXT);
            button(g, clearButton, clear, 1, plottedCount > 0);
        }
    }

    private void button(GuiGraphics g, ScreenRectangle rect, RetainedLabel label, int index, boolean active) {
        int x = rect.left(), y = rect.top(), w = rect.width(), h = rect.height();
        int fill = GlassStyle.row(buttons.button(index), active && buttons.over(x, y, w, h), buttons.pressed());
        RoundedRenderer.rounded(g, x, y, w, h, GlassStyle.radius(GlassStyle.SMALL), fade(fill));
        centered(g, label, x + w / 2f, y + 5, active ? GlassStyle.TEXT : 0x779fa6af);
    }

    private void markers(GuiGraphics g, ScreenRectangle clip, boolean animate) {
        dots.begin(g, clip);
        int mode = switch (module.dotColor()) {
            case "White" -> 1;
            case "By age" -> 2;
            default -> 0;
        };
        int accent = 0xff000000 | GlassStyle.accent();
        long now = System.currentTimeMillis();
        List<Landing> landings = module.data().landings();
        int count = plottedCount;
        for (int i = 0; i < count; i++) {
            float x = dotX[i], y = dotY[i];
            if (!onMap(x, y)) continue;
            int color = switch (mode) {
                case 1 -> 0xffffffff;
                case 2 -> ARGB.srgbLerp(Math.clamp((now - landings.get(i).time()) / (float) AGE_RANGE_MILLIS, 0, 1),
                        0xffffe39b, 0xffb5c8ff);
                default -> accent;
            };
            dots.glow(x, y, 4, fade(0x77000000 | (color & 0xffffff)));
            dots.fill(x, y, 4, fade(color));
            if (animate && i == count - 1 && module.newestRecordedAt() != 0) {
                double age = (System.nanoTime() - module.newestRecordedAt()) * 1e-9;
                if (age >= 0 && age < PULSE_SECONDS) {
                    float pulse = (float) ((.55 + .45 * Math.cos(age * 10)) * (1 - age / PULSE_SECONDS));
                    dots.ring(x, y, 11, GlassStyle.alpha(color, pulse * opacity));
                }
            }
        }
        if (minecraft.level != null && minecraft.level.dimension().equals(Level.OVERWORLD) && minecraft.player != null) {
            float x = Math.clamp(project(minecraft.player.getX(), map.left()), map.left(), map.right());
            float y = Math.clamp(project(minecraft.player.getZ(), map.top()), map.top(), map.bottom());
            dots.ring(x, y, 15, fade(0xff141922));
            dots.ring(x, y, 13, fade(0xffffffff));
        }
        dots.submit(g);
    }

    private void tooltip(GuiGraphics g, int mx, int my) {
        int w = tooltipWidth, h = 71;
        int x = Math.clamp(mx + 10, 4, Math.max(4, width - w - 4));
        int y = my + 11 + h < height ? my + 11 : Math.max(4, my - h - 6);
        g.nextStratum();
        RoundedRenderer.surface(g, x, y, w, h, GlassStyle.radius(GlassStyle.MEDIUM), opacity, blur.texture());
        g.nextStratum();
        text(g, tooltipCoords, x + 9, y + 7, GlassStyle.TEXT);
        text(g, tooltipRegion, x + 9, y + 19, GlassStyle.MUTED);
        text(g, tooltipCommand, x + 9, y + 31, GlassStyle.MUTED);
        text(g, tooltipDistance, x + 9, y + 43, GlassStyle.MUTED);
        text(g, tooltipTime, x + 9, y + 55, GlassStyle.MUTED);
    }

    private int fade(int color) { return GlassStyle.alpha(color, opacity); }
    private void text(GuiGraphics g, RetainedLabel label, float x, float y, int color) {
        label.draw(g, x, y, fade(color), viewport);
    }
    private void centered(GuiGraphics g, RetainedLabel label, float x, float y, int color) {
        text(g, label, x - label.width() / 2, y, color);
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
        if (closing || event.button() != 0) return false;
        double x = local(event.x(), width), y = local(event.y(), height);
        if (confirming) {
            if (contains(confirmButton, x, y)) {
                clearFailed = !module.data().clear();
                if (!clearFailed) refresh();
                confirming = false;
            } else if (contains(clearButton, x, y)) confirming = false;
            return true;
        }
        if (contains(clearButton, x, y) && !module.data().landings().isEmpty()) {
            confirming = true;
            clearFailed = false;
            return true;
        }
        if (!contains(map, x, y)) return false;
        double blocksPerPixel = 2.0 * halfExtent / map.width();
        int index = RtpMapData.region((x - map.left()) * blocksPerPixel - halfExtent,
                (y - map.top()) * blocksPerPixel - halfExtent, halfExtent) - 1;
        selected = selected == index ? -1 : index;
        clearFailed = false;
        updateSelection();
        return true;
    }

    @Override public boolean keyPressed(KeyEvent event) {
        if (event.key() == GLFW.GLFW_KEY_ESCAPE || event.key() == module.mapKey()) {
            if (confirming) confirming = false;
            else onClose();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override public void onClose() { closing = true; }
    @Override public void removed() { blur.close(); }

    private boolean onMap(float x, float y) {
        return x >= map.left() && x <= map.right() && y >= map.top() && y <= map.bottom();
    }
    private static boolean contains(ScreenRectangle rect, double x, double y) {
        return x >= rect.left() && x < rect.right() && y >= rect.top() && y < rect.bottom();
    }
    private double local(double value, int viewportSize) {
        return viewportSize / 2.0 + (value - viewportSize / 2.0) / scale;
    }
    private static float scaleAt(int step) {
        return SidebarMotion.WINDOW_START_SCALE + (1 - SidebarMotion.WINDOW_START_SCALE) * step / SidebarMotion.WINDOW_SCALE_STEPS;
    }
    private static float scaledFromCenter(int value, int viewportSize, float scale) {
        return viewportSize / 2f + (value - viewportSize / 2f) * scale;
    }
}
