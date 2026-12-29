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
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** A dock of categories with the module list and a settings card rising above it. */
public final class DockGui extends Screen {
    private static final String APPEARANCE = "ScrimmyClient+";
    private static final int DOCK_W = 430, DOCK_H = 38, LIST_W = 190, CARD_W = 232, WIDE_CARD_W = 272;
    private static final int GAP = 8, BOTTOM = 18, TOP = 40, ROW = 27, PAD = 6;
    private static final int TEXT = DockDraw.TEXT, MUTED = DockDraw.MUTED;

    /** A list row. A null module is the ScrimmyClient+ page. */
    private record Entry(Module module) {
        String name() { return module == null ? APPEARANCE : module.name(); }
        String summary() { return module == null ? "Customize the look and notifications." : ModuleDescriptions.forModule(module); }
    }
    private static final class RowVisual {
        final Animation hover = new Animation(), toggle = new Animation(), selected = new Animation();
    }

    // What was open last, so the GUI reopens where you left it.
    private static Category openCategory;
    private static Entry openEntry;

    private final ModuleManager modules;
    private final ConfigStore config;
    private final Theme theme;
    private final DockDraw d;
    private final SettingsPane pane;
    private final PanelBlur blur = new PanelBlur();
    private final Map<String, RowVisual> rows = new HashMap<>();
    private final Animation opening = new Animation(), indicator = new Animation(), indicatorAlpha = new Animation();
    private final Animation listOpen = new Animation(), listHeight = new Animation(), listContent = new Animation();
    private final Animation cardOpen = new Animation(), cardWidth = new Animation(CARD_W), cardHeight = new Animation(46);
    private final Animation cardContent = new Animation(), listScroll = new Animation(), cardScroll = new Animation();
    private final Animation tooltipFade = new Animation();
    private final Animation[] tabHover = new Animation[Category.values().length];
    private final List<Entry> visible = new ArrayList<>();
    private Entry shownEntry;
    private String query = "", tooltip, shownTooltip;
    private float listScrollTarget, cardScrollTarget, tooltipTime;
    private int logicalWidth, logicalHeight, dockX, dockY, listY, listH, listMax, cardX, cardY, cardW, cardH, cardMax, head = 46;
    private String[] summary = new String[0];
    private boolean closing, openHudEditor, placed;

    public DockGui(Theme theme, ModuleManager modules, ConfigStore config) {
        super(Component.literal("Scrimmy Client"));
        this.theme = theme; this.modules = modules; this.config = config;
        d = new DockDraw(theme);
        pane = new SettingsPane(d, modules, config, this, () -> { openHudEditor = true; onClose(); });
        for (int i = 0; i < tabHover.length; i++) tabHover[i] = new Animation();
        d.transform = new GuiTransform(1, 1);
        filter();
        if (openEntry != null) select(openEntry);
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { closing = true; pane.clearEditing(); }
    @Override public void removed() { blur.close(); config.save(); }
    @Override public void resize(int width, int height) { pane.release(); placed = false; super.resize(width, height); }
    @Override public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float tickDelta) { blur.capture(minecraft); }

    private void filter() {
        visible.clear();
        String term = query.strip().toLowerCase(Locale.ROOT);
        if (term.isEmpty()) {
            if (openCategory == null) return;
            for (Module module : modules.in(openCategory)) visible.add(new Entry(module));
            if (openCategory == Category.CLIENT) visible.add(new Entry(null));
        } else {
            for (Module module : modules.all())
                if (module.name().toLowerCase(Locale.ROOT).contains(term)) visible.add(new Entry(module));
            if (APPEARANCE.toLowerCase(Locale.ROOT).contains(term)) visible.add(new Entry(null));
        }
    }

    private void openCategory(Category category) {
        boolean same = category == openCategory && query.isEmpty();
        openCategory = same ? null : category;
        query = "";
        select(null);
        listScrollTarget = 0; listScroll.snap(0); listContent.snap(0);
        // A closing list keeps its old rows while it fades away.
        if (openCategory != null) filter();
    }

    private void select(Entry entry) {
        pane.clearEditing();
        openEntry = entry;
        if (entry == null) return;
        if (!entry.equals(shownEntry)) { cardScrollTarget = 0; cardScroll.snap(0); cardContent.snap(0); }
        shownEntry = entry;
        pane.show(entry.module());
    }

    private void setQuery(String next) {
        query = next;
        select(null);
        listScrollTarget = 0; listScroll.snap(0);
        if (!query.isEmpty() || openCategory != null) filter();
    }

    private boolean listShown() { return openCategory != null || !query.isEmpty(); }

    private void layout() {
        float scale = Math.min(theme.guiScale.get().floatValue(),
                Math.min(width / (float) (DOCK_W + 40), height / 300f));
        int minecraftScale = minecraft.getWindow().getGuiScale();
        if (d.transform.scale() != scale || d.transform.minecraftScale() != minecraftScale) d.transform.update(scale, minecraftScale);
        logicalWidth = (int) (width / scale);
        logicalHeight = (int) (height / scale);
        dockX = (logicalWidth - DOCK_W) / 2;
        dockY = logicalHeight - BOTTOM - DOCK_H;
        int bottom = dockY - GAP, maxHeight = bottom - TOP;

        int header = query.isEmpty() ? 0 : 22;
        int content = header + Math.max(1, visible.size()) * ROW + 2 * PAD;
        int listTarget = Math.min(content, maxHeight);
        boolean shown = listShown() && !closing;
        if (!placed) listHeight.snap(listTarget);
        listH = Math.round(d.motion(listHeight, listTarget));
        listY = bottom - listH;
        listMax = Math.max(0, content - listTarget);
        listScrollTarget = Math.clamp(listScrollTarget, 0, listMax);
        d.motion(listScroll, listScrollTarget);
        d.motion(listOpen, shown ? 1 : 0);
        d.motion(listContent, 1);

        boolean wide = shownEntry != null && (shownEntry.module() == null
                || shownEntry.module().settings().stream().anyMatch(s -> s instanceof com.scrimmy.client.setting.ColorSetting
                || s instanceof com.scrimmy.client.setting.GradientSetting || s instanceof com.scrimmy.client.setting.BlockListSetting));
        int targetW = wide ? WIDE_CARD_W : CARD_W;
        summary = shownEntry == null ? new String[0] : ClientFonts.wrap(shownEntry.summary(), targetW - 28);
        head = 34 + summary.length * 12;
        int body = shownEntry == null ? 0 : pane.layout(targetW - 16);
        int targetH = Math.min(head + body + 6, maxHeight);
        if (!placed) { cardWidth.snap(targetW); cardHeight.snap(targetH); }
        cardW = Math.round(d.motion(cardWidth, targetW));
        cardH = Math.round(d.motion(cardHeight, targetH));
        cardX = Math.min(dockX + LIST_W + GAP, logicalWidth - cardW - 4);
        cardY = bottom - cardH;
        cardMax = Math.max(0, head + body + 6 - targetH);
        cardScrollTarget = Math.clamp(cardScrollTarget, 0, cardMax);
        d.motion(cardScroll, cardScrollTarget);
        d.motion(cardOpen, openEntry != null && !closing ? 1 : 0);
        d.motion(cardContent, 1);
        placed = true;
    }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float tickDelta) {
        d.frame(GlassStyle.pointerDown());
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
        g.pose().translate(0, (1 - open) * 16);
        g.nextStratum();
        renderList(g, mx, my, visibility);
        g.nextStratum();
        renderCard(g, mx, my, visibility);
        g.nextStratum();
        renderDock(g, mx, my, visibility);
        renderTooltip(g, mx, my, visibility);
        g.pose().popMatrix();
    }

    private void surface(GuiGraphics g, int x, int y, int w, int h, int radius, float opacity) {
        RoundedRenderer.surface(g, x, y, w, h, radius, opacity, blur.texture());
    }

    private void renderDock(GuiGraphics g, float mx, float my, float visibility) {
        surface(g, dockX, dockY, DOCK_W, DOCK_H, d.corner(DOCK_H / 2), visibility);
        d.opacity = visibility;
        Category[] categories = Category.values();
        int part = (DOCK_W - 10) / categories.length;
        int radius = d.corner((DOCK_H - 10) / 2);
        boolean active = openCategory != null && query.isEmpty();
        if (active) {
            float target = dockX + 5 + openCategory.ordinal() * part;
            if (indicatorAlpha.value() < .01f) indicator.snap(target);
            d.motion(indicator, target);
        }
        float alpha = Math.clamp(d.motion(indicatorAlpha, active ? 1 : 0), 0, 1);
        if (alpha > .001f) {
            d.opacity = visibility * alpha;
            d.smooth(g, indicator.value(), dockY + 5, part, DOCK_H - 10, radius, d.accent);
            d.opacity = visibility;
        }
        for (int i = 0; i < categories.length; i++) {
            int x = dockX + 5 + i * part;
            float hover = d.hover(tabHover[i], d.hovered(g, mx, my, x, dockY + 5, part, DOCK_H - 10));
            float covered = alpha * Math.clamp(1 - Math.abs(indicator.value() - x) / part, 0, 1);
            d.rounded(g, x, dockY + 5, part, DOCK_H - 10, radius,
                    GlassStyle.alpha(GlassStyle.ROW_HOVER, Math.abs(hover) * (1 - covered)));
            String title = categories[i].title();
            d.ink(g, title, x + (part - ClientFonts.width(title)) / 2, dockY + DOCK_H / 2 - 4,
                    DockDraw.blend(0xffd5dae1, 0xff0b0e13, covered));
        }
        d.opacity = 1;
    }

    private void renderList(GuiGraphics g, float mx, float my, float visibility) {
        float amount = Math.clamp(listOpen.value(), 0, 1) * visibility;
        if (amount <= .001f) return;
        g.pose().pushMatrix();
        g.pose().translate(0, (1 - listOpen.value()) * 12);
        surface(g, dockX, listY, LIST_W, listH, d.corner(16), amount);
        d.opacity = amount * Math.clamp(listContent.value(), 0, 1);
        int top = listY + PAD;
        if (!query.isEmpty()) {
            d.clipped(g, "Search: " + query, dockX + 14, top + 6, LIST_W - 28, d.accent);
            top += 22;
        }
        g.enableScissor(dockX + PAD, top, dockX + LIST_W - PAD, listY + listH - PAD);
        int y = top - Math.round(listScroll.value());
        if (visible.isEmpty()) d.clipped(g, "No modules found", dockX + 14, y + 9, LIST_W - 28, MUTED);
        for (Entry entry : visible) {
            renderRow(g, entry, y, mx, my);
            y += ROW;
        }
        g.disableScissor();
        if (listMax > 0) scrollbar(g, dockX + LIST_W - 4, top, listY + listH - PAD - top, listScroll.value(), listMax);
        d.opacity = 1;
        g.pose().popMatrix();
    }

    private void renderRow(GuiGraphics g, Entry entry, int y, float mx, float my) {
        RowVisual visual = rows.computeIfAbsent(entry.name(), name -> {
            RowVisual row = new RowVisual();
            row.toggle.snap(entry.module() != null && entry.module().enabled() ? 1 : 0);
            return row;
        });
        int x = dockX + PAD, w = LIST_W - 2 * PAD;
        boolean hovered = d.hovered(g, mx, my, x, y, w, ROW);
        float hover = Math.abs(d.hover(visual.hover, hovered));
        float on = Math.clamp(d.motion(visual.toggle, entry.module() != null && entry.module().enabled() ? 1 : 0), 0, 1);
        float selected = Math.clamp(d.motion(visual.selected, entry.equals(openEntry) ? 1 : 0), 0, 1);
        int radius = d.corner(10);
        d.rounded(g, x, y + 1, w, ROW - 2, radius, GlassStyle.alpha(d.accent, .16f * on));
        d.rounded(g, x, y + 1, w, ROW - 2, radius, GlassStyle.alpha(0x22ffffff, Math.max(hover * .7f, selected)));
        if (on > .01f) d.smooth(g, x + 3, y + 8, 2, ROW - 16, 1, GlassStyle.alpha(d.accent, on));
        d.clipped(g, entry.name(), x + 11, y + 9, w - 46, DockDraw.blend(0xffd5dae1, TEXT, Math.max(on, selected)));
        if (entry.module() != null) d.toggle(g, x + w - 28, y + 7, on);
        else d.text(g, ">", x + w - 14, y + 9, MUTED);
    }

    private void renderCard(GuiGraphics g, float mx, float my, float visibility) {
        float amount = Math.clamp(cardOpen.value(), 0, 1) * visibility;
        if (amount <= .001f || shownEntry == null) return;
        g.pose().pushMatrix();
        g.pose().translate((cardOpen.value() - 1) * 14, 0);
        surface(g, cardX, cardY, cardW, cardH, d.corner(16), amount);
        d.opacity = amount * Math.clamp(cardContent.value(), 0, 1);
        g.enableScissor(cardX + 1, cardY + 1, cardX + cardW - 1, cardY + cardH - 6);
        ClientFonts.drawBold(g, shownEntry.name(), cardX + 14, cardY + 13, d.fade(TEXT));
        for (int i = 0; i < summary.length; i++) d.clipped(g, summary[i], cardX + 14, cardY + 28 + i * 12, cardW - 28, MUTED);
        int top = cardY + head, bottom = cardY + cardH - 6;
        if (bottom > top) {
            g.enableScissor(cardX + 4, top, cardX + cardW - 4, bottom);
            pane.render(g, cardX + 8, top - Math.round(cardScroll.value()), cardW - 16, mx, my, top, bottom);
            g.disableScissor();
            if (cardMax > 0) scrollbar(g, cardX + cardW - 5, top, bottom - top, cardScroll.value(), cardMax);
            if (openEntry != null) tooltip = pane.tooltip;
        }
        g.disableScissor();
        d.opacity = 1;
        g.pose().popMatrix();
    }

    private void scrollbar(GuiGraphics g, int x, int y, int height, float scroll, int max) {
        int thumb = Math.max(12, Math.round(height * (height / (float) (height + max))));
        d.smooth(g, x, y + Math.round((height - thumb) * Math.clamp(scroll / max, 0, 1)), 2, thumb, 1, 0x66ffffff);
    }

    private void renderTooltip(GuiGraphics g, float mx, float my, float visibility) {
        // Settings without their own help text report their label, which is already on screen.
        if (tooltip != null && tooltip.equals(shownTooltip)) tooltipTime += d.dt;
        else { tooltipTime = 0; if (tooltipFade.value() < .01f) shownTooltip = tooltip; }
        boolean ready = tooltip != null && tooltip.equals(shownTooltip) && tooltipTime >= UiTokens.TOOLTIP_DELAY
                && tooltip.indexOf(' ') > 0 && tooltip.length() > 22;
        float amount = Math.clamp(d.motion(tooltipFade, ready ? 1 : 0), 0, 1) * visibility;
        if (amount <= .001f || shownTooltip == null) return;
        String[] lines = ClientFonts.wrap(shownTooltip, 220);
        int w = 16;
        for (String line : lines) w = Math.max(w, ClientFonts.width(line) + 16);
        int h = lines.length * 12 + 10;
        // Beside the card when there is room, so the help never hides the control it explains.
        int beside = cardX + cardW + 6;
        boolean room = beside + w <= logicalWidth - 4;
        int x = room ? beside : (int) Math.clamp(mx + 10, 4, Math.max(4, logicalWidth - w - 4));
        int y = (int) Math.clamp(room ? my - h / 2f : my + 14, 4, Math.max(4, logicalHeight - h - 4));
        g.nextStratum();
        surface(g, x, y, w, h, d.corner(8), amount);
        d.opacity = amount;
        for (int i = 0; i < lines.length; i++) d.text(g, lines[i], x + 8, y + 6 + i * 12, TEXT);
        d.opacity = 1;
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (closing) return true;
        float mx = d.transform.local(event.x()), my = d.transform.local(event.y());
        if (DockDraw.inside(mx, my, dockX, dockY, DOCK_W, DOCK_H)) {
            int index = (int) (mx - dockX - 5) / ((DOCK_W - 10) / Category.values().length);
            if (event.button() == 0 && index >= 0 && index < Category.values().length) openCategory(Category.values()[index]);
            return true;
        }
        if (openEntry != null && DockDraw.inside(mx, my, cardX, cardY, cardW, cardH)) {
            int top = cardY + head;
            if (my >= top && my < cardY + cardH - 6)
                pane.click(cardX + 8, top - Math.round(cardScroll.value()), cardW - 16, mx, my, event.button());
            return true;
        }
        if (listShown() && DockDraw.inside(mx, my, dockX, listY, LIST_W, listH)) {
            int top = listY + PAD + (query.isEmpty() ? 0 : 22);
            int index = (int) Math.floor((my - top + listScroll.value()) / ROW);
            if (my < top || index < 0 || index >= visible.size()) return true;
            Entry entry = visible.get(index);
            boolean onSwitch = mx >= dockX + LIST_W - PAD - 34 && entry.module() != null;
            if (event.button() == 0 && onSwitch) entry.module().toggle(Module.ToggleSource.CLICK_GUI);
            else if (event.button() <= 1) select(entry.equals(openEntry) ? null : entry);
            return true;
        }
        select(null);
        return true;
    }

    @Override public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (!pane.dragging()) return super.mouseDragged(event, dx, dy);
        pane.drag(event.x());
        return true;
    }
    @Override public boolean mouseReleased(MouseButtonEvent event) { pane.release(); return true; }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (closing) return false;
        float mx = d.transform.local(x), my = d.transform.local(y);
        if (openEntry != null && DockDraw.inside(mx, my, cardX, cardY, cardW, cardH))
            cardScrollTarget = Math.clamp(cardScrollTarget - (float) vertical * 28, 0, cardMax);
        else if (listShown() && DockDraw.inside(mx, my, dockX, listY, LIST_W, listH))
            listScrollTarget = Math.clamp(listScrollTarget - (float) vertical * ROW, 0, listMax);
        else return false;
        return true;
    }

    @Override public boolean keyPressed(KeyEvent event) {
        if (openHudEditor) return true;
        if (openEntry != null && pane.keyPressed(event)) return true;
        int key = event.key();
        if (!closing && !query.isEmpty()) {
            if (key == GLFW.GLFW_KEY_ESCAPE) { setQuery(""); return true; }
            if (key == GLFW.GLFW_KEY_BACKSPACE) { setQuery(query.substring(0, query.length() - 1)); return true; }
            if (key == GLFW.GLFW_KEY_ENTER && !visible.isEmpty()) { select(visible.getFirst()); return true; }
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
        if (openEntry != null && pane.charTyped(event)) return true;
        int code = event.codepoint();
        if (!closing && code >= 32 && code < 127 && query.length() < 24 && !(query.isEmpty() && code == ' ')
                && minecraft.screen == this) setQuery(query + (char) code);
        return true;
    }
}
