package com.scrimmy.client.gui;

import com.scrimmy.client.animation.Animation;
import com.scrimmy.client.animation.AnimationStyle;
import com.scrimmy.client.config.ConfigStore;
import com.scrimmy.client.module.Category;
import com.scrimmy.client.module.Module;
import com.scrimmy.client.module.ModuleManager;
import com.scrimmy.client.render.ClientFonts;
import com.scrimmy.client.render.PanelBlur;
import com.scrimmy.client.render.RoundedRenderer;
import com.scrimmy.client.theme.GlassStyle;
import com.scrimmy.client.theme.Theme;
import com.scrimmy.client.theme.UiTokens;
import com.scrimmy.client.util.GuiTransform;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** One panel per category, with settings opening underneath their module. */
public final class PanelGui extends Screen {
    private static final String APPEARANCE = "ScrimmyClient+";
    private static final int COLUMN = 150, GAP = 8, TOP = 34, BOTTOM = 36, HEAD = 26, ROW = 20, INSET = 4;
    private static final int TOTAL = Category.values().length * (COLUMN + GAP) - GAP;
    private static final int SEARCH_W = 170, SEARCH_H = 20;
    private static final int TEXT = GuiDraw.TEXT, MUTED = GuiDraw.MUTED, OFF = 0xff9397a0;

    // What was open last, so the GUI reopens the way you left it.
    private static final Set<Category> folded = EnumSet.noneOf(Category.class);
    private static final Set<String> expanded = new HashSet<>();

    /** A module row and its settings. A null module is the ScrimmyClient+ page. */
    private static final class Row {
        final Module module;
        final Animation hover = new Animation(), toggle, open;
        SettingsPane pane;
        int y, settings, shown;
        boolean visible;
        Row(Module module) {
            this.module = module;
            toggle = new Animation(module != null && module.enabled() ? 1 : 0);
            open = new Animation(expanded.contains(name()) ? 1 : 0);
        }
        String name() { return module == null ? APPEARANCE : module.name(); }
        String summary() { return module == null ? "Customize the look and notifications." : ModuleDescriptions.forModule(module); }
    }

    private static final class Column {
        final Category category;
        final List<Row> rows = new ArrayList<>();
        final Animation fold, scroll = new Animation(), headHover = new Animation();
        float scrollTarget;
        int x, content, body, max;
        Column(Category category) {
            this.category = category;
            fold = new Animation(folded.contains(category) ? 1 : 0);
        }
    }

    private final ModuleManager modules;
    private final ConfigStore config;
    private final Theme theme;
    private final GuiDraw d;
    private final PanelBlur blur = new PanelBlur();
    private final List<Column> columns = new ArrayList<>();
    private final Animation opening = new Animation(), tooltipFade = new Animation();
    private String query = "", tooltip, shownTooltip;
    private Column tooltipColumn;
    private SettingsPane active;
    private float tooltipTime;
    private int logicalWidth, logicalHeight;
    private boolean closing, openHudEditor;

    public PanelGui(Theme theme, ModuleManager modules, ConfigStore config) {
        super(Component.literal("Scrimmy Client"));
        this.theme = theme; this.modules = modules; this.config = config;
        d = new GuiDraw(theme);
        d.transform = new GuiTransform(1, 1);
        for (Category category : Category.values()) {
            Column column = new Column(category);
            if (category == Category.CLIENT) column.rows.add(new Row(null));
            for (Module module : modules.in(category)) column.rows.add(new Row(module));
            columns.add(column);
        }
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { closing = true; clearEditing(); }
    @Override public void removed() { blur.close(); config.save(); }
    @Override public void resize(int width, int height) { release(); super.resize(width, height); }
    @Override public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float tickDelta) { blur.capture(minecraft); }

    private SettingsPane pane(Row row) {
        if (row.pane == null) {
            row.pane = new SettingsPane(d, modules, config, this, () -> { openHudEditor = true; onClose(); });
            row.pane.show(row.module);
        }
        return row.pane;
    }

    private void clearEditing() {
        for (Column column : columns) for (Row row : column.rows) if (row.pane != null) row.pane.clearEditing();
        active = null;
    }

    private void release() {
        for (Column column : columns) for (Row row : column.rows) if (row.pane != null) row.pane.release();
    }

    private void toggleSettings(Row row) {
        clearEditing();
        if (!expanded.remove(row.name())) expanded.add(row.name());
    }

    private boolean matches(Row row) {
        return row.name().toLowerCase(Locale.ROOT).contains(query.strip().toLowerCase(Locale.ROOT));
    }

    private void layout() {
        float scale = Math.min(theme.guiScale.get().floatValue(),
                Math.min(width / (float) (TOTAL + 16), height / 270f));
        int minecraftScale = minecraft.getWindow().getGuiScale();
        if (d.transform.scale() != scale || d.transform.minecraftScale() != minecraftScale) d.transform.update(scale, minecraftScale);
        logicalWidth = (int) (width / scale);
        logicalHeight = (int) (height / scale);
        int left = (logicalWidth - TOTAL) / 2, limit = logicalHeight - TOP - BOTTOM - HEAD;
        for (int i = 0; i < columns.size(); i++) {
            Column column = columns.get(i);
            column.x = left + i * (COLUMN + GAP);
            int y = 0;
            for (Row row : column.rows) {
                row.visible = matches(row);
                if (!row.visible) continue;
                float open = Math.clamp(d.motion(row.open, expanded.contains(row.name()) ? 1 : 0), 0, 1);
                row.settings = open > .001f ? pane(row).layout(COLUMN - 2 * INSET) + 4 : 0;
                row.shown = Math.round(row.settings * open);
                row.y = y;
                y += ROW + row.shown;
            }
            column.content = y;
            // A search looks inside folded panels too.
            float fold = Math.clamp(d.motion(column.fold, query.isEmpty() && folded.contains(column.category) ? 1 : 0), 0, 1);
            int full = Math.min(y, limit);
            column.body = Math.round(full * (1 - fold));
            column.max = Math.max(0, y - full);
            column.scrollTarget = Math.clamp(column.scrollTarget, 0, column.max);
            d.motion(column.scroll, column.scrollTarget);
        }
    }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float tickDelta) {
        d.frame();
        var style = AnimationStyle.get(theme.animation.get());
        float open = theme.animations.get()
                ? opening.tween(closing ? 0 : 1, d.dt * theme.animationSpeed.get(), style.duration(), style.easing(), 0)
                : closing ? 0 : 1;
        layout();
        if (closing && open < .001f) {
            minecraft.setScreen(openHudEditor ? new HudEditorScreen(config) : null);
            return;
        }
        float mx = d.transform.local(minecraft.mouseHandler.getScaledXPos(minecraft.getWindow()));
        float my = d.transform.local(minecraft.mouseHandler.getScaledYPos(minecraft.getWindow()));
        tooltip = null;
        float visibility = Math.clamp(open, 0, 1);
        g.pose().pushMatrix();
        g.pose().scale(d.transform.scale(), d.transform.scale());
        for (int i = 0; i < columns.size(); i++) {
            g.pose().pushMatrix();
            // Each panel drops a little further than the one before, so they settle in a wave.
            g.pose().translate(0, (open - 1) * (10 + i * 5));
            g.nextStratum();
            renderColumn(g, columns.get(i), mx, my, visibility);
            g.pose().popMatrix();
        }
        g.nextStratum();
        renderSearch(g, visibility);
        renderTooltip(g, mx, my, visibility);
        g.pose().popMatrix();
    }

    private void surface(GuiGraphics g, int x, int y, int w, int h, int radius, float opacity) {
        RoundedRenderer.surface(g, x, y, w, h, radius, opacity, blur.texture());
    }

    private void renderColumn(GuiGraphics g, Column column, float mx, float my, float visibility) {
        int x = column.x, h = HEAD + column.body, radius = d.corner(10);
        surface(g, x, TOP, COLUMN, h, radius, visibility);
        d.opacity = visibility;

        // The header band reuses the panel's corners and is cut off flat underneath.
        g.enableScissor(x, TOP, x + COLUMN, TOP + HEAD);
        d.rounded(g, x, TOP, COLUMN, HEAD + radius, radius, 0x52000000);
        float hover = Math.abs(d.hover(column.headHover, d.hovered(g, mx, my, x, TOP, COLUMN, HEAD)));
        d.rounded(g, x, TOP, COLUMN, HEAD + radius, radius, GlassStyle.alpha(0x10ffffff, hover));
        g.disableScissor();
        ClientFonts.drawBold(g, column.category.title(), x + 10, TOP + 9, d.fade(TEXT));
        long on = column.rows.stream().filter(row -> row.module != null && row.module.enabled()).count();
        if (on > 0) {
            String count = Long.toString(on);
            d.ink(g, count, x + COLUMN - 10 - ClientFonts.width(count), TOP + 9, OFF);
        }
        if (column.body <= 0) { d.opacity = 1; return; }

        int top = TOP + HEAD, bottom = top + column.body;
        g.enableScissor(x + 1, top, x + COLUMN - 1, bottom - 1);
        int start = top - Math.round(column.scroll.value());
        for (Row row : column.rows) {
            if (!row.visible) continue;
            int y = start + row.y;
            if (y + ROW + row.shown <= top || y >= bottom) continue;
            renderRow(g, column, row, y, mx, my);
            if (row.shown > 0) renderSettings(g, column, row, y + ROW, top, bottom, mx, my);
        }
        g.disableScissor();
        if (column.max > 0) {
            int thumb = Math.max(12, Math.round(column.body * (column.body / (float) (column.body + column.max))));
            float at = Math.clamp(column.scroll.value() / column.max, 0, 1);
            d.smooth(g, x + COLUMN - 3, top + (column.body - thumb) * at, 2, thumb, 1, 0x66ffffff);
        }
        d.opacity = 1;
    }

    private void renderRow(GuiGraphics g, Column column, Row row, int y, float mx, float my) {
        int x = column.x;
        boolean hovered = d.hovered(g, mx, my, x, y, COLUMN, ROW);
        float hover = Math.abs(d.hover(row.hover, hovered));
        d.rounded(g, x + 1, y, COLUMN - 2, ROW, 0, GlassStyle.alpha(GlassStyle.ROW_HOVER, hover));
        d.rounded(g, x + 1, y, COLUMN - 2, 1, 0, 0x10ffffff);
        float on = Math.clamp(d.motion(row.toggle, row.module != null && row.module.enabled() ? 1 : 0), 0, 1);
        float open = Math.clamp(row.open.value(), 0, 1);
        int right = x + COLUMN - 8;
        if (row.module != null) {
            right -= 22;
            d.toggle(g, right, y + 4, on);
            right -= 5;
        }
        right -= 8;
        chevron(g, right + 4, y + ROW / 2f, open, GuiDraw.blend(0x60ffffff, 0xf0ffffff, Math.max(open, hover)));
        if (row.module != null && row.module.keybind() >= 0) {
            String key = SettingsPane.keyName(row.module.keybind());
            // The name wins when both do not fit; the key is still listed in the settings.
            if (right - x - 16 - ClientFonts.width(key) >= ClientFonts.width(row.name())) {
                right -= ClientFonts.width(key) + 4;
                d.ink(g, key, right, y + 6, OFF);
            }
        }
        String name = row.name();
        int room = right - x - 12;
        g.enableScissor(x + 10, y, x + 10 + Math.max(1, room), y + ROW);
        d.ink(g, name, x + 10, y + 6, row.module == null ? TEXT : GuiDraw.blend(OFF, TEXT, Math.max(on, open)));
        g.disableScissor();
        if (hovered) { tooltip = row.summary(); tooltipColumn = column; }
    }

    private void chevron(GuiGraphics g, float x, float y, float turn, int color) {
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().rotate((float) Math.PI * turn);
        g.pose().scale(.25f, .25f);
        for (int side = -1; side <= 1; side += 2) {
            g.pose().pushMatrix();
            g.pose().translate(side * 5, 0);
            g.pose().rotate((float) Math.PI / 4 * -side);
            d.rounded(g, -9, -2, 18, 5, 2, color);
            g.pose().popMatrix();
        }
        g.pose().popMatrix();
    }

    private void renderSettings(GuiGraphics g, Column column, Row row, int y, int top, int bottom, float mx, float my) {
        int x = column.x;
        int from = Math.max(top, y), to = Math.min(bottom, y + row.shown);
        if (to <= from) return;
        g.enableScissor(x + 1, from, x + COLUMN - 1, to);
        d.rounded(g, x + 1, y, COLUMN - 2, row.shown, 0, 0x40000000);
        pane(row).render(g, x + INSET, y + 2, COLUMN - 2 * INSET, mx, my, from, to);
        d.rounded(g, x + 1, y, 2, row.shown, 0, d.accent);
        if (row.pane.tooltip != null && d.hovered(g, mx, my, x, y, COLUMN, row.shown)) {
            tooltip = row.pane.tooltip;
            tooltipColumn = column;
        }
        g.disableScissor();
    }

    private void renderSearch(GuiGraphics g, float visibility) {
        int x = (logicalWidth - SEARCH_W) / 2, y = logicalHeight - SEARCH_H - 8;
        surface(g, x, y, SEARCH_W, SEARCH_H, d.corner(8), visibility);
        d.opacity = visibility;
        if (query.isEmpty()) d.ink(g, "Type to search", x + 9, y + 6, OFF);
        else d.clipped(g, query + "_", x + 9, y + 6, SEARCH_W - 18, TEXT);
        d.opacity = 1;
    }

    private void renderTooltip(GuiGraphics g, float mx, float my, float visibility) {
        // Settings without their own help text report their label, which is already on screen.
        if (tooltip != null && tooltip.equals(shownTooltip)) tooltipTime += d.dt;
        else { tooltipTime = 0; if (tooltipFade.value() < .01f) shownTooltip = tooltip; }
        boolean ready = tooltip != null && tooltip.equals(shownTooltip) && tooltipTime >= UiTokens.TOOLTIP_DELAY
                && tooltip.indexOf(' ') > 0 && tooltip.length() > 22;
        float amount = Math.clamp(d.motion(tooltipFade, ready ? 1 : 0), 0, 1) * visibility;
        if (amount <= .001f || shownTooltip == null || tooltipColumn == null) return;
        String[] lines = ClientFonts.wrap(shownTooltip, 180);
        int w = 16;
        for (String line : lines) w = Math.max(w, ClientFonts.width(line) + 16);
        int h = lines.length * 12 + 10;
        // Beside the panel, so the help never hides the control it explains.
        int after = tooltipColumn.x + COLUMN + 4;
        int x = after + w <= logicalWidth - 4 ? after : Math.max(4, tooltipColumn.x - w - 4);
        int y = (int) Math.clamp(my - h / 2f, 4, Math.max(4, logicalHeight - h - 4));
        g.nextStratum();
        surface(g, x, y, w, h, d.corner(8), amount);
        d.opacity = amount;
        for (int i = 0; i < lines.length; i++) d.text(g, lines[i], x + 8, y + 6 + i * 12, TEXT);
        d.opacity = 1;
    }

    private Column columnAt(float mx, float my) {
        for (Column column : columns)
            if (GuiDraw.inside(mx, my, column.x, TOP, COLUMN, HEAD + column.body)) return column;
        return null;
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (closing) return true;
        float mx = d.transform.local(event.x()), my = d.transform.local(event.y());
        int button = event.button();
        Column column = columnAt(mx, my);
        if (column == null || button > 1) { clearEditing(); return true; }
        if (my < TOP + HEAD) {
            clearEditing();
            if (query.isEmpty() && !folded.remove(column.category)) folded.add(column.category);
            return true;
        }
        float local = my - TOP - HEAD + column.scroll.value();
        for (Row row : column.rows) {
            if (!row.visible || local < row.y || local >= row.y + ROW + row.shown) continue;
            if (local < row.y + ROW) {
                int arrow = column.x + COLUMN - (row.module == null ? 20 : 49);
                boolean onSwitch = row.module != null && mx >= column.x + COLUMN - 32;
                boolean onArrow = mx >= arrow && !onSwitch;
                if (button == 1 || row.module == null || onArrow) toggleSettings(row);
                else row.module.toggle(Module.ToggleSource.CLICK_GUI);
            } else if (row.pane != null) {
                // Only the pane that was clicked keeps a pending key bind or text field.
                if (active != row.pane) clearEditing();
                active = row.pane;
                int y = TOP + HEAD - Math.round(column.scroll.value()) + row.y + ROW + 2;
                row.pane.click(column.x + INSET, y, COLUMN - 2 * INSET, mx, my, button);
            }
            return true;
        }
        return true;
    }

    @Override public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (active == null || !active.dragging()) return super.mouseDragged(event, dx, dy);
        active.drag(event.x());
        return true;
    }
    @Override public boolean mouseReleased(MouseButtonEvent event) { release(); return true; }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (closing) return false;
        Column column = columnAt(d.transform.local(x), d.transform.local(y));
        if (column == null) return false;
        column.scrollTarget = Math.clamp(column.scrollTarget - (float) vertical * ROW * 2, 0, column.max);
        return true;
    }

    private void setQuery(String next) {
        clearEditing();
        query = next;
        for (Column column : columns) { column.scrollTarget = 0; column.scroll.snap(0); }
    }

    @Override public boolean keyPressed(KeyEvent event) {
        if (openHudEditor) return true;
        if (active != null && active.keyPressed(event)) return true;
        int key = event.key();
        if (!closing && !query.isEmpty()) {
            if (key == GLFW.GLFW_KEY_ESCAPE) { setQuery(""); return true; }
            if (key == GLFW.GLFW_KEY_BACKSPACE) { setQuery(query.substring(0, query.length() - 1)); return true; }
            if (key == GLFW.GLFW_KEY_ENTER) {
                columns.stream().flatMap(column -> column.rows.stream()).filter(this::matches).findFirst()
                        .ifPresent(this::toggleSettings);
                return true;
            }
            // A printable GUI key must not close the screen in the middle of a word.
            if (key >= GLFW.GLFW_KEY_SPACE && key <= GLFW.GLFW_KEY_GRAVE_ACCENT) return true;
        }
        if (!closing && key == config.hudEditorKey() && key != GLFW.GLFW_KEY_ESCAPE) {
            openHudEditor = true;
            onClose();
            return true;
        }
        if (key == config.guiKey() && key != GLFW.GLFW_KEY_ESCAPE) {
            if (closing) closing = false; else onClose();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override public boolean charTyped(CharacterEvent event) {
        if (active != null && active.charTyped(event)) return true;
        int code = event.codepoint();
        if (!closing && code >= 32 && code < 127 && query.length() < 24 && !(query.isEmpty() && code == ' ')
                && minecraft.screen == this) setQuery(query + (char) code);
        return true;
    }
}
