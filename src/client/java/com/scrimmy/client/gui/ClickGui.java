package com.scrimmy.client.gui;

import com.scrimmy.client.config.ConfigStore;
import com.scrimmy.client.animation.*;
import com.scrimmy.client.island.IslandLogo;
import com.scrimmy.client.render.ClientFonts;
import com.scrimmy.client.theme.GlassStyle;
import com.scrimmy.client.theme.ThemeAccent;
import com.scrimmy.client.theme.UiTokens;
import com.scrimmy.client.module.Category;
import com.scrimmy.client.module.Module;
import com.scrimmy.client.module.ModuleManager;
import com.scrimmy.client.module.visual.HitParticles;
import com.scrimmy.client.render.PanelBlur;
import com.scrimmy.client.render.RoundedRenderer;
import com.scrimmy.client.setting.*;
import com.scrimmy.client.theme.PanelState;
import com.scrimmy.client.theme.Theme;
import com.scrimmy.client.util.GuiTransform;
import com.scrimmy.client.util.PanelLayout;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;
import java.awt.Color;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class ClickGui extends Screen {
    private static final int HEADER = UiTokens.HEADER, ROW = UiTokens.ROW, SETTING = UiTokens.SETTING, COLOR = UiTokens.COLOR;
    private static final String APPEARANCE = "ScrimmyClient+";
    private static final int TEXT = GlassStyle.TEXT, MUTED = GlassStyle.MUTED;
    private static final ThemeAccent.Preset[] COLOR_SWATCHES = ThemeAccent.Preset.values();
    private final Theme theme;
    private final ModuleManager modules;
    private final ConfigStore config;
    private final List<Panel> panels = new ArrayList<>();
    private final float[] rowHeights = new float[Category.values().length];
    private final PanelBlur blur = new PanelBlur();
    private final Visual appearance = new Visual();
    private final Map<Module, Visual> visuals = new IdentityHashMap<>();
    private final Sidebar sidebar;
    private final Map<Setting<?>, ControlVisual> controls = new IdentityHashMap<>();
    private final Map<GradientSetting, Integer> gradientSelection = new IdentityHashMap<>();
    private final Map<BlockListSetting, String> blockSelection = new IdentityHashMap<>();
    private BlockListSetting editingBlocks;
    private com.scrimmy.client.island.IslandTextSetting islandText;
    private KeybindSetting bindingSetting;
    private String islandInput = "";
    private String blockInput = "", blockStatus = "Enter ID to add; click x to remove";
    private boolean gradientPosition, scrolling;
    private final float[] hsb = new float[3];
    private final Animation opening = new Animation(), tooltipFade = new Animation();
    private final Animation scaleMotion = new Animation(), zoomMotion = new Animation(1);
    private PanelLayout cachedLayout;
    private int layoutWidth = -1, layoutHeight = -1, layoutPanelWidth = -1;
    private float drawOpacity = 1, originX, originY;
    private final Animation guiBinding = new Animation();
    private AnimationStyle style;
    private float motionFrequency, motionDamping, motionSlide, motionStagger;
    private String[] tooltipLines = new String[0];
    private int tooltipWidth, tooltipFontRevision = -1;
    private float open, dt, scale;
    private boolean closing, openHudEditor, pointerDown;
    private Panel draggedPanel, activePanel;
    private float dragOffsetX, dragOffsetY;
    private Setting<?> activeSetting;
    private GuiTransform.Track activeTrack;
    private int activeColorChannel = -1;
    private SeedSetting editingSeed;
    private final StringBuilder seedInput = new StringBuilder();
    private Module bindingModule;
    private boolean bindingGui, bindingHudEditor;
    private GuiTransform transform;
    private int drawnAccent;
    private final Animation guiKeyHover = new Animation(), resetHover = new Animation();
    private final ActionSetting editHud = new ActionSetting("editHud", "Edit HUD", this::openHudEditor);
    private final ActionSetting editHudKey = new ActionSetting("editHudKey", "Edit HUD key", () -> {
        bindingHudEditor = true;
        bindingGui = false;
        bindingModule = null;
    });
    private final List<Setting<?>> appearanceSettings = new ArrayList<>();
    private String tooltip;
    private float tooltipTime;
    private String lastTooltip, hoveredTooltip;

    public ClickGui(Theme theme, ModuleManager modules, ConfigStore config) {
        super(Component.literal("Scrimmy Client"));
        this.theme = theme; this.modules = modules; this.config = config;
        scale = theme.guiScale.get().floatValue();
        scaleMotion.snap(scale);
        style = AnimationStyle.get(theme.animation.get());
        motionFrequency = (float)style.frequency(); motionDamping = (float)style.damping();
        motionSlide = style.slide(); motionStagger = style.stagger();
        transform = new GuiTransform(scale, minecraft.getWindow().getGuiScale());
        drawnAccent = theme.colors.displayed();
        for (Category category : Category.values()) panels.add(new Panel(category));
        modules.all().forEach(m -> {
            visuals.put(m, new Visual());
            for (Setting<?> setting : m.settings()) controls.put(setting, new ControlVisual(setting));
        });
        appearanceSettings.add(editHud);
        appearanceSettings.add(editHudKey);
        appearanceSettings.addAll(theme.settings());
        for (Setting<?> setting : appearanceSettings) controls.put(setting, new ControlVisual(setting));
        sidebar = theme.clickGuiStyle.get().equals("Sidebar") ? new Sidebar() : null;
    }

    @Override protected void init() {
        if (sidebar != null) sidebar.prepare();
    }

    @Override public void tick() {
        if (sidebar != null) sidebar.prepare();
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() {
        if (draggedPanel != null) draggedPanel.persistPosition();
        closing = true; activeSetting = null; activeTrack = null; draggedPanel = null; activePanel = null; scrolling = false;
    }
    private void openHudEditor() {
        openHudEditor = true;
        onClose();
    }

    private void finishClose() {
        minecraft.setScreen(openHudEditor ? new HudEditorScreen(config) : null);
    }

    @Override public void removed() {
        stopSeedEditing();
        if (draggedPanel != null) draggedPanel.persistPosition();
        blur.close();
        config.save();
    }
    @Override public void resize(int width, int height) {
        if (draggedPanel != null) draggedPanel.persistPosition();
        draggedPanel = null; activePanel = null; activeSetting = null; activeTrack = null; scrolling = false;
        super.resize(width, height);
    }
    @Override public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float tickDelta) {
        if (sidebar != null) return;
        blur.capture(minecraft);
        g.fill(0, 0, width, height, fade(GlassStyle.SCRIM));
    }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float tickDelta) {
        dt = (float)AnimationClock.UI.delta();
        if (sidebar != null) {
            sidebar.render(g);
            return;
        }
        style = AnimationStyle.get(theme.animation.get());
        float mix = response(18);
        motionFrequency += ((float)style.frequency() - motionFrequency) * mix;
        motionDamping += ((float)style.damping() - motionDamping) * mix;
        motionSlide += (style.slide() - motionSlide) * mix;
        motionStagger += (style.stagger() - motionStagger) * mix;
        double seconds = dt * theme.animationSpeed.get();
        open = theme.animations.get() ? opening.tween(closing ? 0 : 1, seconds,
            style.duration(), style.easing(), closing ? motionStagger * panels.size() : 0) : closing ? 0 : 1;
        scale = motion(scaleMotion, theme.guiScale.get());
        float zoom = motion(zoomMotion, 1 - style.zoom() * (1 - clamp(open, 0, 1)));
        float renderedScale = scale * zoom;
        originX = width * (1 - zoom) / 2; originY = height * (1 - zoom) / 2;
        if (transform.scale() != renderedScale || transform.minecraftScale() != minecraft.getWindow().getGuiScale())
            transform.update(renderedScale, minecraft.getWindow().getGuiScale());
        drawnAccent = theme.colors.displayed();
        if (closing && open < .001f && panelsClosed()) { finishClose(); return; }
        float mx = localX(minecraft.mouseHandler.getScaledXPos(minecraft.getWindow()));
        float my = localY(minecraft.mouseHandler.getScaledYPos(minecraft.getWindow()));
        int logicalWidth = Math.max(1, (int)(width / scale));
        int logicalHeight = Math.max(1, (int)(height / scale));
        int gap = logicalWidth < 400 ? 4 : 8;
        int preferredWidth = theme.panelWidth.get().intValue();
        if (cachedLayout == null || layoutWidth != logicalWidth || layoutHeight != logicalHeight || layoutPanelWidth != preferredWidth) {
            cachedLayout = PanelLayout.fit(logicalWidth, logicalHeight, preferredWidth, panels.size(), gap);
            layoutWidth = logicalWidth; layoutHeight = logicalHeight; layoutPanelWidth = preferredWidth;
        }
        PanelLayout layout = cachedLayout;
        for (Module module : modules.all()) {
            for (Setting<?> setting : module.settings()) {
                if (!controls.containsKey(setting)) controls.put(setting, new ControlVisual(setting));
                animateSetting(setting);
            }
            Visual v = visuals.get(module);
            v.expansion = motion(v.expandMotion, v.expanded ? 1 : 0);
            v.toggle = motion(v.toggleMotion, module.enabled() ? 1 : 0);
            int index = modules.in(module.category()).indexOf(module);
            double order = closing ? panels.size() - 1 - module.category().ordinal() + Math.max(0, modules.in(module.category()).size() - 1 - index) * .35
                : module.category().ordinal() + index * .35;
            v.reveal = reveal(v.revealMotion, order);
        }
        for (Setting<?> setting : appearanceSettings) animateSetting(setting);
        appearance.expansion = motion(appearance.expandMotion, appearance.expanded ? 1 : 0);
        appearance.reveal = reveal(appearance.revealMotion, Category.CLIENT.ordinal() + (closing ? 0 : modules.in(Category.CLIENT).size() * .35));
        motion(guiBinding, bindingGui ? 1 : 0);
        java.util.Arrays.fill(rowHeights, HEADER);
        for (Panel panel : panels) if (panel.state.automatic()) {
            float wanted = panel.state.open() ? Math.min(HEADER + contentHeight(panel) + 9, layout.cellHeight()) : HEADER;
            int row = panel.category.ordinal() / layout.columns();
            rowHeights[row] = Math.max(rowHeights[row], Math.min(layout.cellHeight(), wanted));
        }
        for (Panel panel : panels) {
            float autoY = 4;
            for (int row = 0; row < panel.category.ordinal() / layout.columns(); row++) autoY += rowHeights[row] + gap;
            panel.reveal = reveal(panel.revealMotion, closing ? panels.size() - 1 - panel.category.ordinal() : panel.category.ordinal());
            panel.layout(layout, autoY, contentHeight(panel), logicalWidth, logicalHeight);
        }
        pointerDown = GlassStyle.pointerDown();
        Panel hovered = panelAt(mx, my);
        tooltip = null;
        g.pose().pushMatrix();
        g.pose().translate(originX, originY);
        g.pose().scale(renderedScale, renderedScale);
        for (Panel panel : panels) {
            // Each panel owns a stratum, so text and controls cannot interleave with another panel.
            g.nextStratum();
            drawOpacity = clamp(panel.reveal, 0, 1);
            g.pose().pushMatrix();
            g.pose().translate(panel.x - panel.drawX(), panel.y + motionSlide * (1 - panel.reveal) - panel.drawY());
            renderPanel(g, panel, hovered == panel ? mx : -10000, hovered == panel ? my : -10000);
            g.pose().popMatrix();
        }
        drawOpacity = 1;
        renderTooltip(g, mx, my, logicalWidth, logicalHeight);
        g.pose().popMatrix();
    }

    private void renderPanel(GuiGraphics g, Panel p, float mx, float my) {
        int x = p.drawX(), y = p.drawY(), w = p.width, h = p.drawHeight();
        int radius = theme.radius.get().intValue();
        RoundedRenderer.surface(g, x, y, w, h, panelRadius(), clamp(open, 0, 1) * drawOpacity, blur.texture());
        float hover = rowState(p.hoverMotion, inside(mx, my, x, y, w, HEADER));
        rounded(g, x + 3, y + 3, w - 6, HEADER - 6, inset(3), GlassStyle.row(hover));
        int titlePadding = w < 90 ? 4 : 9;
        if (p.category == Category.BASEFINDING && ClientFonts.width(p.category.title()) > w - 8) {
            draw(g, p.category.title().substring(0, 4), x + 5, y + 5, TEXT);
            draw(g, p.category.title().substring(4), x + 5, y + 17, TEXT);
        } else {
            g.enableScissor(x + titlePadding, y + 8, x + w - (w < 90 ? 3 : 22), y + 25);
            ClientFonts.drawBold(g, p.category.title(), x + titlePadding, y + 10, fade(TEXT));
            g.disableScissor();
        }
        if (w >= 90) draw(g, p.state.open() ? "-" : "+", x + w - 15, y + 11, MUTED);
        int top = y + HEADER + 3, bottom = y + h - Math.max(5, radius / 2);
        if (bottom <= top) return;
        // The scissor stays inside the rounded corners; no content crosses their mask.
        g.enableScissor(x + 5, top, x + w - 5, bottom);
        g.pose().pushMatrix();
        g.pose().translate(0, top - p.scroll - Math.round(top - p.scroll));
        int cursor = Math.round(top - p.scroll);
        if (modules.in(p.category).isEmpty() && p.category != Category.CLIENT) {
            drawClipped(g, "No modules yet", x + 10, cursor + 10, w - 20, MUTED);
        }
        for (Module module : modules.in(p.category)) {
            Visual v = visuals.get(module);
            float panelOpacity = drawOpacity;
            drawOpacity *= clamp(v.reveal, 0, 1);
            renderModuleRow(g, module, v, x, cursor + rowSlide(v), w, mx, my);
            cursor += ROW;
            int expanded = Math.round(moduleSettingsHeight(module) * v.expansion);
            if (expanded > 0 && cursor < bottom && cursor + expanded > top) {
                g.enableScissor(x + 7, Math.max(top, cursor), x + w - 7, Math.min(cursor + expanded, bottom));
                drawOpacity *= clamp(v.expansion, 0, 1);
                int sy = cursor + 4;
                for (Setting<?> setting : module.settings()) {
                    renderSetting(g, setting, x + 9, sy, w - 18, mx, my);
                    sy += settingHeight(setting);
                }
                renderKeybind(g, module, x + 9, sy, w - 18, mx, my);
                g.disableScissor();
            }
            cursor += expanded;
            drawOpacity = panelOpacity;
        }
        if (p.category == Category.CLIENT) {
            float panelOpacity = drawOpacity;
            drawOpacity *= clamp(appearance.reveal, 0, 1);
            float hoverState = rowState(appearance.hoverMotion, hovered(g, mx, my, x + 7, cursor, w - 14, ROW));
            rounded(g, x + 7, cursor + 2, w - 14, ROW - 4, inset(7), GlassStyle.row(hoverState));
            int appearanceText = appearance.expanded ? drawnAccent : TEXT;
            if (ClientFonts.width(APPEARANCE) <= w - 14) {
                draw(g, APPEARANCE, x + 7, cursor + 12, appearanceText);
            } else {
                // Wrap the name on very narrow viewports without shrinking the font.
                drawClipped(g, APPEARANCE.substring(0, 7), x + 5, cursor + 5, w - 10, appearanceText);
                drawClipped(g, APPEARANCE.substring(7), x + 5, cursor + 20, w - 10, appearanceText);
            }
            if (inside(mx, my, x + 7, cursor, w - 14, ROW)) tooltip = APPEARANCE;
            cursor += ROW;
            int expanded = Math.round(appearanceHeight() * appearance.expansion);
            if (expanded > 0 && cursor < bottom && cursor + expanded > top) {
                g.enableScissor(x + 7, Math.max(top, cursor), x + w - 7, Math.min(cursor + expanded, bottom));
                drawOpacity *= clamp(appearance.expansion, 0, 1);
                renderAppearance(g, x + 9, cursor + 4, w - 18, mx, my);
                g.disableScissor();
            }
            drawOpacity = panelOpacity;
        }
        g.pose().popMatrix();
        g.disableScissor();
        if (p.maxScroll() > 0) {
            int trackHeight = bottom - top;
            int thumb = Math.max(12, Math.round(trackHeight * Math.min(1, trackHeight / (float)Math.max(1, p.content))));
            int thumbY = top + Math.round((trackHeight - thumb) * p.scroll / p.maxScroll());
            rounded(g, x + w - 5, top, 2, trackHeight, 1, GlassStyle.ROW_HOVER);
            rounded(g, x + w - 5, thumbY, 2, thumb, 1, GlassStyle.MUTED);
        }
    }

    private void renderModuleRow(GuiGraphics g, Module module, Visual v, int x, int y, int w, float mx, float my) {
        boolean hovered = hovered(g, mx, my, x + 7, y, w - 14, ROW);
        float hover = rowState(v.hoverMotion, hovered);
        rounded(g, x + 7, y + 2, w - 14, ROW - 4, inset(7), GlassStyle.row(hover));
        boolean narrow = w < 125;
        drawClipped(g, module.name(), x + (narrow ? 8 : 12), y + (narrow ? 5 : 12), w - (narrow ? 16 : 65), TEXT);
        int sx = narrow ? x + 12 : x + w - 43, sy = y + (narrow ? 19 : 11);
        toggle(g, sx, sy, v.toggle);
        if (narrow) draw(g, v.expanded ? "-" : "+", x + w - 18, y + 20, MUTED);
        if (hovered) tooltip = module.description();
    }

    private void renderAppearance(GuiGraphics g, int x, int y, int w, float mx, float my) {
        for (Setting<?> setting : appearanceSettings) {
            renderSetting(g, setting, x, y, w, mx, my);
            y += settingHeight(setting);
        }
        renderAppearanceActions(g, x, y, w, mx, my);
    }

    private void renderAppearanceActions(GuiGraphics g, int x, int y, int w, float mx, float my) {
        rounded(g, x, y + 2, w, 29, inset(9), GlassStyle.row(rowState(guiKeyHover, hovered(g, mx, my, x, y, w, 35))));
        drawClipped(g, bindingGui ? "Press a key..." : "GUI key: " + keyName(config.guiKey()), x + 7, y + 12, w - 14, blend(TEXT, drawnAccent, guiBinding.value()));
        y += 35;
        rounded(g, x, y + 2, w, 29, inset(9), GlassStyle.row(rowState(resetHover, hovered(g, mx, my, x, y, w, 35))));
        drawClipped(g, "Reset to defaults", x + 7, y + 12, w - 14, TEXT);
    }

    private void renderKeybind(GuiGraphics g, Module module, int x, int y, int w, float mx, float my) {
        Visual visual = visuals.get(module);
        float state = motion(visual.bindMotion, bindingModule == module ? 1 : 0);
        rounded(g, x, y + 2, w, 28, inset(9), GlassStyle.row(rowState(visual.bindHover, hovered(g, mx, my, x, y, w, 32))));
        drawClipped(g, bindingModule == module ? "Press a key (Esc clears)" : module.keybindLabel() + ": " + keyName(module.keybind()), x + 6, y + 11, w - 12, blend(TEXT, drawnAccent, state));
    }

    private void animateSetting(Setting<?> setting) {
        ControlVisual v = controls.get(setting);
        if (setting instanceof GroupSetting group) motion(v.group, group.get() ? 1 : 0);
        motion(v.expansion, v.expanded ? 1 : 0);
        if (setting instanceof BooleanSetting bool) motion(v.toggle, bool.get() ? 1 : 0);
        if (setting instanceof NumberSetting number) motion(v.label, number.get());
        if (setting instanceof ModeSetting mode)
            for (int i = 0; i < v.options.length; i++) motion(v.options[i], mode.options().get(i).equals(mode.get()) ? 1 : 0);
        else if (setting instanceof MultiSelectSetting multi)
            for (int i = 0; i < v.options.length; i++) motion(v.options[i], multi.get().contains(multi.options().get(i)) ? 1 : 0);
    }

    private void renderSetting(GuiGraphics g, Setting<?> setting, int x, int y, int w, float mx, float my) {
        int h = settingHeight(setting);
        if (h <= 0) return;
        g.enableScissor(x, y, x + w, y + h);
        var clip = g.scissorStack.peek();
        if (clip != null && (clip.width() <= 0 || clip.height() <= 0)) { g.disableScissor(); return; }
        boolean hovered = hovered(g, mx, my, x, y, w, h);
        ControlVisual visual = controls.get(setting);
        float hover = rowState(visual.hover, hovered(g, mx, my, x, y, w, SETTING));
        if (hovered) tooltip = setting.tooltip();
        boolean button = setting == theme.accent || setting instanceof GroupSetting || setting instanceof ActionSetting;
        rounded(g, x, y + (button ? 3 : 1), w, Math.min(h, SETTING) - (button ? 6 : 2), inset(9), GlassStyle.row(hover));
        if (setting instanceof com.scrimmy.client.module.basefinding.ChunkFinderV2.RankedSetting ranks) {
            var rows = ranks.module.visible();
            drawClipped(g, "Best chunks", x + 5, y + 6, w - 10, TEXT);
            if (rows.isEmpty()) drawClipped(g, "No scores above minimum", x + 5, y + 25, w - 10, MUTED);
            for (int i = 0; i < Math.min(5, rows.size()); i++) {
                var row = rows.get(i); int ry = y + 22 + i * 34;
                float rowHover = rowState(visual.rankedHover[i], hovered(g, mx, my, x + 2, ry, w - 4, 31));
                rounded(g, x + 2, ry, w - 4, 31, inset(11), GlassStyle.row(rowHover));
                drawClipped(g, row.x() + ", " + row.z() + "  " + Math.round(row.score()) + "/100", x + 6, ry + 3, w - 12, TEXT);
                drawClipped(g, "Send to DrillTrail", x + 6, ry + 17, w - 12, MUTED);
            }
        } else if (setting == theme.accent) {
            drawClipped(g, "Accent color", x + 6, y + 12, w - 33, TEXT);
            rounded(g, x + w - 23, y + 9, 16, 16, GlassStyle.radius(GlassStyle.SMALL), theme.accent.get() | 0xff000000);
        } else if (setting instanceof GroupSetting group) {
            drawClipped(g, group.label(), x + 6, y + 12, w - 24, blend(TEXT, drawnAccent, visual.group.value()));
            draw(g, group.get() ? "-" : "+", x + w - 15, y + 12, MUTED);
        } else if (setting instanceof SeedSetting seed) {
            drawClipped(g, seed.get().isEmpty() ? "Seed unset" : "Seed set", x + 6, y + 12, w - 12, editingSeed == seed ? drawnAccent : TEXT);
        } else if (setting instanceof ActionSetting action) {
            boolean binding = action == editHudKey && bindingHudEditor;
            String label = action.label();
            if (action == editHudKey) label = binding ? "Press a key (Esc clears)" : label + ": " + keyName(config.hudEditorKey());
            drawClipped(g, label, x + 6, y + 12, w - 12, binding ? drawnAccent : TEXT);
            if (hovered && action.key().endsWith("Preset")) {
                HitParticles hit = modules.find(HitParticles.class);
                if (hit != null) tooltip = hit.presetStatus();
            }
        } else if (setting instanceof BooleanSetting) {
            boolean narrow = w < 110;
            drawClipped(g, setting.label(), x + 5, y + 5, w - (narrow ? 10 : 42), TEXT);
            float state = visual.toggle.value();
            int sx = narrow ? x + 6 : x + w - 30, sy = y + (narrow ? 18 : 7);
            toggle(g, sx, sy, state);
        } else if (setting instanceof ModeSetting mode) {
            drawClipped(g, setting.label(), x + 5, y + 4, w - 24, TEXT);
            float opacity = drawOpacity;
            for (int i = 0; i < visual.options.length; i++) {
                drawOpacity = opacity * clamp(visual.options[i].value(), 0, 1);
                if (drawOpacity > .001f) drawClipped(g, mode.options().get(i), x + 5, y + 19, w - 10, drawnAccent);
            }
            drawOpacity = opacity;
            draw(g, controls.get(setting).expanded ? "-" : "+", x + w - 15, y + 4, MUTED);
            int sy = y + SETTING;
            if (visual.expansion.value() > .001f) for (int i = 0; i < mode.options().size(); i++) {
                option(g, visual, i, mode.get().equals(mode.options().get(i)), x, sy, w, mx, my);
                sy += 20;
            }
        } else if (setting instanceof MultiSelectSetting multi) {
            drawClipped(g, multi.label(), x + 5, y + 4, w - 24, TEXT);
            drawClipped(g, multi.get().size() + " selected", x + 5, y + 19, w - 10, drawnAccent);
            draw(g, controls.get(setting).expanded ? "-" : "+", x + w - 15, y + 4, MUTED);
            int sy = y + SETTING;
            if (visual.expansion.value() > .001f) for (int i = 0; i < multi.options().size(); i++) {
                option(g, visual, i, multi.get().contains(multi.options().get(i)), x, sy, w, mx, my);
                sy += 20;
            }
        } else if (setting instanceof BlockListSetting blocks) {
            drawClipped(g, blocks.label(), x + 5, y + 4, w - 24, TEXT);
            drawClipped(g, blocks.get().size() + " blocks", x + 5, y + 19, w - 10, drawnAccent);
            draw(g, controls.get(setting).expanded ? "-" : "+", x + w - 15, y + 4, MUTED);
            int sy = y + SETTING;
            rounded(g, x + 2, sy + 1, w - 4, 22, inset(11), GlassStyle.ROW_HOVER);
            drawClipped(g, editingBlocks == blocks ? blockInput + "_" : "+ registry ID (Enter)", x + 5, sy + 7, w - 10, drawnAccent);
            if (hovered) tooltip = blockStatus;
            sy += 26;
            for (var entry : blocks.get().entrySet()) {
                rounded(g, x + 3, sy + 4, 10, 10, 2, entry.getValue());
                drawClipped(g, entry.getKey(), x + 17, sy + 6, w - 38, entry.getKey().equals(selectedBlock(blocks)) ? drawnAccent : TEXT);
                draw(g, "x", x + w - 14, sy + 6, MUTED);
                sy += 20;
            }
            if (!blocks.get().isEmpty()) renderColor(g, blocks.get().get(selectedBlock(blocks)), "Selected block", blocks, x, sy, w);
        } else if (setting instanceof com.scrimmy.client.island.IslandTextSetting text) {
            drawClipped(g, text.label(), x+5,y+4,w-10,TEXT);
            drawClipped(g, islandText == text ? islandInput + "_" : text.get(), x+5,y+20,w-10,drawnAccent);
        } else if (setting instanceof KeybindSetting key) {
            drawClipped(g, bindingSetting == key ? "Press a key (Esc clears)" : key.label() + ": " + keyName(key.get()), x+5,y+12,w-10,TEXT);
        } else if (setting instanceof NumberSetting number) {
            String value = numberLabel(number);
            int valueWidth = ClientFonts.width(value);
            drawClipped(g, setting.label(), x + 5, y + 5, w - valueWidth - 16, TEXT);
            draw(g, value, x + w - valueWidth - 5, y + 5, MUTED);
            slider(g, x + 6, y + 24, w - 12, (number.get() - number.min()) / (number.max() - number.min()), setting);
        } else if (setting instanceof ColorSetting color) {
            renderColor(g, color.get(), color.label(), setting, x, y, w);
        } else if (setting instanceof GradientSetting gradient) {
            drawClipped(g, gradient.label(), x + 5, y + 5, w - 24, TEXT);
            draw(g, controls.get(setting).expanded ? "-" : "+", x + w - 15, y + 5, MUTED);
            int sw = Math.max(3, (w - 46) / gradient.get().size());
            int selected = selectedStop(gradient);
            for (int i = 0; i < gradient.get().size(); i++) {
                int sx = x + 5 + i * sw;
                rounded(g, sx, y + 39, sw - 1, 15, GlassStyle.radius(GlassStyle.SMALL), gradient.get().get(i).color());
                if (selected == i) RoundedRenderer.outline(g, sx, y + 39, sw - 1, 15, GlassStyle.radius(GlassStyle.SMALL), fade(drawnAccent));
            }
            RoundedRenderer.gradient(g, x + 5, y + 22, w - 10, 9, GlassStyle.radius(GlassStyle.SMALL), gradient.get(), eased(open));
            draw(g, "+", x + w - 32, y + 43, TEXT); draw(g, "-", x + w - 16, y + 43, TEXT);
            drawClipped(g, "Stop position", x + 5, y + 65, w - 10, TEXT);
            slider(g, x + 6, y + 84, w - 12, gradient.get().get(selected).position(), gradient, 4);
            renderColor(g, gradient.get().get(selected).color(), "Selected stop", setting, x, y + 94, w);
        }
        g.disableScissor();
    }
    private int selectedStop(GradientSetting setting) {
        return Math.max(0, Math.min(setting.get().size() - 1, gradientSelection.getOrDefault(setting, 0)));
    }
    private String selectedBlock(BlockListSetting blocks) {
        String id = blockSelection.get(blocks);
        if (id == null || !blocks.get().containsKey(id)) id = blocks.get().isEmpty() ? "" : blocks.get().keySet().iterator().next();
        return id;
    }
    private void option(GuiGraphics g, ControlVisual visual, int index, boolean selected, int x, int y, int w,
                        float mx, float my) {
        float state = visual.options[index].value();
        float hover = rowState(visual.optionHover[index], hovered(g, mx, my, x + 2, y + 1, w - 4, 18));
        int row = GlassStyle.row(hover);
        int fill = blend(row, GlassStyle.selected(row, drawnAccent), .45f * state);
        rounded(g, x + 2, y + 1, w - 4, 18, inset(11), fill);
        drawClipped(g, visual.optionLabels[index * 2 + (selected ? 1 : 0)], x + 5, y + 6, w - 10,
                blend(MUTED, drawnAccent, state));
    }

    private void toggle(GuiGraphics g, int x, int y, float state) {
        toggle(g, x, y, state, null);
    }

    private void toggle(GuiGraphics g, int x, int y, float state, ScreenRectangle clip) {
        rounded(g, x, y, 24, 12, 6, blend(GlassStyle.TRACK, drawnAccent, clamp(state, 0, 1)), clip);
        roundedSmooth(g, x + 2 + 12 * state, y + 2, 8, 8, 4, GlassStyle.KNOB, clip);
    }

    private int panelRadius() { return GlassStyle.radius(GlassStyle.LARGE, theme.radius.get().intValue()); }
    private int inset(int padding) { return GlassStyle.insetRadius(panelRadius(), padding); }

    private float rowState(Animation motion, boolean hovered) {
        if (sidebar != null) return sidebar.spring(motion, hovered ? (pointerDown ? -1 : 1) : 0, SidebarMotion.Spring.HOVER);
        return GlassStyle.rowState(motion, hovered, pointerDown);
    }

    private boolean hovered(GuiGraphics g, float mx, float my, int x, int y, int w, int h) {
        return inside(mx, my, x, y, w, h) && g.containsPointInScissor(
                (int) (mx * transform.scale() + originX), (int) (my * transform.scale() + originY));
    }

    private void renderColor(GuiGraphics g, int color, String label, Setting<?> setting, int x, int y, int w) {
        ControlVisual visual = controls.get(setting);

        color = visual.colorMotion.update(color, dt * theme.animationSpeed.get(), UiTokens.STATE_FREQUENCY, 1);
        drawClipped(g, label, x + 5, y + 6, w - 31, TEXT);
        Color.RGBtoHSB((color >> 16) & 255, (color >> 8) & 255, color & 255, hsb);
        rounded(g, x + w - 23, y + 4, 18, 15, GlassStyle.radius(GlassStyle.SMALL), GlassStyle.TRACK);
        rounded(g, x + w - 23, y + 4, 18, 15, GlassStyle.radius(GlassStyle.SMALL), color);
        for (int channel = 0; channel < 4; channel++) {
            draw(g, channel == 0 ? "H" : channel == 1 ? "S" : channel == 2 ? "B" : "A", x + 5, y + 28 + channel * 18, MUTED);
            slider(g, x + 17, y + 32 + channel * 18, w - 23, channel < 3 ? hsb[channel] : (color >>> 24) / 255.0, setting, channel);
        }
        int swatchWidth = Math.max(5, (w - 18) / 4);
        for (int i = 0; i < COLOR_SWATCHES.length; i++)
            rounded(g, x + 5 + i * (swatchWidth + 2), y + 102, swatchWidth, 12, GlassStyle.radius(GlassStyle.SMALL), COLOR_SWATCHES[i].color);
    }

    private void slider(GuiGraphics g, int x, int y, int w, double fraction, Setting<?> key) {
        slider(g, x, y, w, fraction, key, 0);
    }
    private void slider(GuiGraphics g, int x, int y, int w, double fraction, Setting<?> key, int channel) {
        if (w < 1) return;
        rounded(g, x, y, w, 3, 1, GlassStyle.TRACK);
        float target = (float)Math.max(0, Math.min(1, fraction));
        float value = motion(controls.get(key).fills[channel], target);
        roundedSmooth(g, x, y, Math.max(1, w * value), 3, 1, drawnAccent);
        roundedSmooth(g, x + w * value - 3, y - 2, 6, 7, 3, GlassStyle.KNOB);
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (closing) return true;
        stopSeedEditing();
        editingBlocks = null;
        float mx = localX(event.x()), my = localY(event.y());
        if (sidebar != null) return sidebar.click(mx, my, event.button());
        Panel p = panelAt(mx, my);
        if (p == null) return false;
        panels.remove(p); panels.add(p);
        int x = p.drawX(), y = p.drawY(), w = p.width;
        if (my < y + HEADER) {
            if (event.button() == 1 || (event.button() == 0 && w >= 90 && mx >= x + w - 24)) {
                p.setOpen(!p.state.open());
            } else if (event.button() == 0) {
                draggedPanel = p;
                dragOffsetX = mx - p.x; dragOffsetY = my - p.y;
            }
            return true;
        }
        if (my < y + HEADER + 3 || my >= y + p.drawHeight() - Math.max(5, theme.radius.get().intValue() / 2)) return true;
        if (mx >= x + w - 8 && p.maxScroll() > 0 && event.button() == 0) {
            activePanel = p; scrolling = true; updateScroll(p, my); return true;
        }
        int cursor = Math.round(y + HEADER + 3 - p.scroll);
        for (Module module : modules.in(p.category)) {
            Visual v = visuals.get(module);
            if (inside(mx, my, x + 7, cursor, w - 14, ROW)) {
                if (event.button() == 0) module.toggle(Module.ToggleSource.CLICK_GUI);
                else if (event.button() == 1) v.expanded = !v.expanded;
                return true;
            }
            cursor += ROW;
            int expanded = Math.round(moduleSettingsHeight(module) * v.expansion);
            if (my >= cursor && my < cursor + expanded) {
                int sy = cursor + 4;
                for (Setting<?> setting : module.settings()) {
                    if (inside(mx, my, x + 9, sy, w - 18, settingHeight(setting))) {
                        settingClick(p, setting, x + 9, sy, w - 18, mx, my, event.button());
                        return true;
                    }
                    sy += settingHeight(setting);
                }
                if (my >= sy && my < sy + 32 && event.button() == 0) { bindingModule = module; bindingGui = false; bindingHudEditor = false; }
                return true;
            }
            cursor += expanded;
        }
        if (p.category == Category.CLIENT) {
            if (inside(mx, my, x + 7, cursor, w - 14, ROW)) {
                if (event.button() <= 1) appearance.expanded = !appearance.expanded;
                return true;
            }
            cursor += ROW;
            if (my < cursor || my >= cursor + Math.round(appearanceHeight() * appearance.expansion)) return true;
            int sy = cursor + 4;
            for (Setting<?> setting : appearanceSettings) {
                if (inside(mx, my, x + 9, sy, w - 18, settingHeight(setting))) {
                    settingClick(p, setting, x + 9, sy, w - 18, mx, my, event.button());
                    return true;
                }
                sy += settingHeight(setting);
            }
            appearanceClick(my, sy, event.button());
        }
        return true;
    }

    private void appearanceClick(float mouseY, int y, int button) {
        if (button != 0) return;
        if (mouseY >= y && mouseY < y + 35) { bindingGui = true; bindingHudEditor = false; bindingModule = null; }
        else if (mouseY >= y + 35 && mouseY < y + 70) {
            config.reset();
            for (Panel panel : panels) panel.state = config.panel(panel.category);
        }
    }

    private void settingClick(Panel p, Setting<?> setting, int x, int y, int w, float mx, float my, int button) {
        if (button != 0) return;
        if (setting == theme.accent) {
            minecraft.setScreen(new ThemeColorScreen(this, theme, config, sidebar != null));
        } else if (setting instanceof com.scrimmy.client.module.basefinding.ChunkFinderV2.RankedSetting ranks) {
            int row = (int)(my - y - 22) / 34;
            var rows = ranks.module.visible();
            if (my >= y + 22 && row >= 0 && row < Math.min(5, rows.size())) ranks.module.sendToDrillTrail(rows.get(row));
        }
        else if (setting instanceof GroupSetting group) group.toggle();
        else if (setting instanceof SeedSetting seed) {
            stopSeedEditing();
            editingSeed = seed; bindingModule = null; bindingGui = false; bindingHudEditor = false; islandText = null;
        } else if (setting instanceof ActionSetting action) action.run();
        else if (setting instanceof com.scrimmy.client.island.IslandTextSetting text) { islandText = text; islandInput = text.get(); }
        else if (setting instanceof KeybindSetting key) { bindingSetting = key; }
        else if (setting instanceof BooleanSetting bool) bool.toggle();
        else if (setting instanceof ModeSetting mode) {
            int row = (int)(my - y - SETTING) / 20;
            if (my < y + SETTING) controls.get(setting).expanded = !controls.get(setting).expanded;
            else if (row >= 0 && row < mode.options().size()) { mode.set(mode.options().get(row)); controls.get(setting).expanded = false; }
        } else if (setting instanceof MultiSelectSetting multi) {
            int row = (int)(my - y - SETTING) / 20;
            if (my < y + SETTING) controls.get(setting).expanded = !controls.get(setting).expanded;
            else if (row >= 0 && row < multi.options().size()) multi.toggle(multi.options().get(row));
        } else if (setting instanceof BlockListSetting blocks) {
            float local = my - y;
            if (local < SETTING) { controls.get(setting).expanded = !controls.get(setting).expanded; editingBlocks = null; }
            else if (local < SETTING + 26) { editingBlocks = blocks; blockInput = ""; bindingModule = null; bindingGui = false; }
            else {
                int row = (int)(local - SETTING - 26) / 20;
                if (row < blocks.get().size()) {
                    String id = new ArrayList<>(blocks.get().keySet()).get(row);
                    if (mx >= x + w - 22) { blocks.remove(id); activeSetting = null; }
                    else blockSelection.put(blocks, id);
                } else if (!blocks.get().isEmpty()) colorClick(p, blocks, x, y + SETTING + 26 + blocks.get().size() * 20, w, mx, my);
            }
        } else if (setting instanceof NumberSetting number) {
            activeSetting = setting; activePanel = p;
            activeTrack = track(x + 6, w - 12);
            updateNumber(number, mx * transform.scale() + originX);
        } else if (setting instanceof ColorSetting) {
            colorClick(p, setting, x, y, w, mx, my);
        } else if (setting instanceof GradientSetting gradient) {
            float localY = my - y;
            if (localY < 34) controls.get(setting).expanded = !controls.get(setting).expanded;
            else if (localY < 60) {
                if (mx >= x + w - 36) {
                    if (mx < x + w - 20) gradient.insert(); else gradient.remove(selectedStop(gradient));
                } else {
                    int sw = Math.max(3, (w - 46) / gradient.get().size());
                    gradientSelection.put(gradient, Math.max(0, Math.min(gradient.get().size() - 1, (int)(mx - x - 5) / sw)));
                    controls.get(setting).expanded = true;
                }
            } else if (localY < 94) {
                activeSetting = setting; activePanel = p; gradientPosition = true;
                activeTrack = track(x + 6, w - 12);
                updateGradientPosition(gradient, mx * transform.scale() + originX);
            } else colorClick(p, setting, x, y + 94, w, mx, my);
        }
    }
    private void colorClick(Panel p, Setting<?> setting, int x, int y, int w, float mx, float my) {
        float localY = my - y;
        if (localY >= 102 && localY < 114) {
            int swatchWidth = Math.max(5, (w - 18) / 4);
            int index = (int)(mx - x - 5) / (swatchWidth + 2);
            if (mx >= x + 5 && index >= 0 && index < COLOR_SWATCHES.length) setColor(setting, COLOR_SWATCHES[index].color);
        } else if (localY >= 25 && localY < 98) {
            activeSetting = setting; activePanel = p; gradientPosition = false;
            activeTrack = track(x + 17, w - 23);
            activeColorChannel = Math.max(0, Math.min(3, (int)(localY - 25) / 18));
            updateColor(setting, mx * transform.scale() + originX);
        }
    }
    private void setColor(Setting<?> setting, int value) {
        if (setting instanceof ColorSetting color) color.set(value);
        else if (setting instanceof GradientSetting gradient) gradient.color(selectedStop(gradient), value);
        else if (setting instanceof BlockListSetting blocks && !blocks.get().isEmpty()) blocks.put(selectedBlock(blocks), value);
    }
    private void updateGradientPosition(GradientSetting gradient, double screenX) {
        gradientSelection.put(gradient, gradient.position(selectedStop(gradient), activeTrack.fraction(screenX)));
    }

    @Override public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        float mx = localX(event.x()), my = localY(event.y());
        if (draggedPanel != null) {
            draggedPanel.drag(mx - dragOffsetX, my - dragOffsetY);
            return true;
        }
        if (activePanel != null || sidebar != null && activeSetting != null) {
            if (scrolling) { updateScroll(activePanel, my); return true; }
            if (activeSetting instanceof NumberSetting number) updateNumber(number, event.x());
            else if (activeSetting instanceof GradientSetting gradient && gradientPosition) updateGradientPosition(gradient, event.x());
            else if (activeSetting instanceof ColorSetting || activeSetting instanceof GradientSetting || activeSetting instanceof BlockListSetting) updateColor(activeSetting, event.x());
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }
    private void updateScroll(Panel p, float mouseY) {
        float top = p.drawY() + HEADER + 3;
        float height = p.drawHeight() - HEADER - 3 - Math.max(5, theme.radius.get().intValue() / 2);
        float thumb = Math.max(12, height * Math.min(1, height / Math.max(1, p.content)));
        p.scrollTarget = clamp((mouseY - top - thumb / 2) / Math.max(1, height - thumb), 0, 1) * p.maxScroll();
    }
    @Override public boolean mouseReleased(MouseButtonEvent event) {
        if (draggedPanel != null) draggedPanel.persistPosition();
        draggedPanel = null; activeSetting = null; activeTrack = null; activePanel = null; activeColorChannel = -1; scrolling = false;
        return true;
    }
    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (sidebar != null) return !closing && sidebar.scroll(localX(x), localY(y), vertical);
        Panel p = panelAt(localX(x), localY(y));
        if (p == null || !p.state.open()) return false;
        p.scrollTarget = clamp(p.scrollTarget - (float)vertical * 28, 0, p.maxScroll());
        return true;
    }
    private void stopSeedEditing() {
        editingSeed = null;
        seedInput.setLength(0);
    }

    @Override public boolean keyPressed(KeyEvent event) {
        if (editingSeed != null) {
            if (event.key() == GLFW.GLFW_KEY_ESCAPE) stopSeedEditing();
            else if (event.key() == GLFW.GLFW_KEY_ENTER || event.key() == GLFW.GLFW_KEY_KP_ENTER) {
                editingSeed.set(seedInput.toString());
                stopSeedEditing();
            } else if (event.key() == GLFW.GLFW_KEY_BACKSPACE && !seedInput.isEmpty()) {
                seedInput.setLength(seedInput.offsetByCodePoints(seedInput.length(), -1));
            } else if (event.isPaste()) seedInput.append(minecraft.keyboardHandler.getClipboard());
            return true;
        }
        if (openHudEditor) return true;
        if (bindingHudEditor) {
            config.hudEditorKey(event.key() == GLFW.GLFW_KEY_ESCAPE ? -1 : event.key());
            bindingHudEditor = false;
            return true;
        }
        if (bindingSetting != null) { bindingSetting.set(event.key() == GLFW.GLFW_KEY_ESCAPE ? -1 : event.key()); bindingSetting = null; return true; }
        if (islandText != null) {
            if (event.key() == GLFW.GLFW_KEY_ESCAPE) islandText = null;
            else if (event.key() == GLFW.GLFW_KEY_ENTER) { islandText.set(islandInput); islandText = null; }
            else if (event.key() == GLFW.GLFW_KEY_BACKSPACE && !islandInput.isEmpty()) islandInput = islandInput.substring(0,islandInput.length()-1);
            else if (event.key() == GLFW.GLFW_KEY_V && (event.modifiers() & GLFW.GLFW_MOD_CONTROL) != 0) {
                String pasted = minecraft.keyboardHandler.getClipboard(); islandInput = pasted.substring(0,Math.min(80,pasted.length()));
            }
            return true;
        }
        if (editingBlocks != null) {
            if (event.key() == GLFW.GLFW_KEY_ESCAPE) editingBlocks = null;
            else if (event.key() == GLFW.GLFW_KEY_BACKSPACE && !blockInput.isEmpty()) blockInput = blockInput.substring(0, blockInput.length() - 1);
            else if (event.key() == GLFW.GLFW_KEY_ENTER || event.key() == GLFW.GLFW_KEY_KP_ENTER) {
                if (editingBlocks.put(blockInput, 0xff58bd8b)) {
                    blockSelection.put(editingBlocks, blockInput.contains(":") ? blockInput : "minecraft:" + blockInput);
                    blockInput = ""; blockStatus = "Added. Select a block below to edit its color";
                } else blockStatus = "Unknown block ID or list full (256 max)";
            } else if (event.key() == GLFW.GLFW_KEY_V && (event.modifiers() & GLFW.GLFW_MOD_CONTROL) != 0) {
                String pasted = minecraft.keyboardHandler.getClipboard();
                if (pasted.length() <= 160) blockInput = pasted.trim();
            }
            return true;
        }
        if (bindingModule != null) {
            bindingModule.keybind(event.key() == GLFW.GLFW_KEY_ESCAPE ? -1 : event.key());
            bindingModule = null; return true;
        }
        if (bindingGui) {
            if (event.key() != GLFW.GLFW_KEY_ESCAPE) config.guiKey(event.key());
            bindingGui = false; return true;
        }
        if (sidebar != null && !closing && sidebar.keyPressed(event)) return true;
        if (!closing && event.key() == config.hudEditorKey() && event.key() != GLFW.GLFW_KEY_ESCAPE) {
            openHudEditor();
            return true;
        }
        if (event.key() == config.guiKey() && event.key() != GLFW.GLFW_KEY_ESCAPE) {
            if (closing) closing = false; else onClose();
            return true;
        }
        return super.keyPressed(event);
    }
    @Override public boolean charTyped(CharacterEvent event) {
        if (editingSeed != null) {
            if (!Character.isISOControl(event.codepoint())) seedInput.appendCodePoint(event.codepoint());
            return true;
        }
        if (islandText != null) { if (event.codepoint() >= 32 && event.codepoint() < 127 && islandInput.length() < 80) islandInput += (char)event.codepoint(); return true; }
        if (editingBlocks == null) {
            if (sidebar != null && !closing && sidebar.charTyped(event.codepoint())) return true;
            return super.charTyped(event);
        }
        int code = event.codepoint();
        if (code < 128 && blockInput.length() < 160 && "abcdefghijklmnopqrstuvwxyz0123456789_:./-".indexOf(code) >= 0) blockInput += (char)code;
        return true;
    }

    private void updateNumber(NumberSetting number, double screenX) {
        number.set(number.min() + activeTrack.fraction(screenX) * (number.max() - number.min()));
    }
    private void updateColor(Setting<?> setting, double screenX) {
        int color = setting instanceof ColorSetting c ? c.get() : setting instanceof BlockListSetting blocks ? blocks.get().getOrDefault(selectedBlock(blocks), 0xff58bd8b) : ((GradientSetting)setting).get().get(selectedStop((GradientSetting)setting)).color();
        Color.RGBtoHSB((color >> 16) & 255, (color >> 8) & 255, color & 255, hsb);
        int alpha = color >>> 24;
        if (activeColorChannel == 3) alpha = (int)(activeTrack.fraction(screenX) * 255);
        else hsb[activeColorChannel] = (float)activeTrack.fraction(screenX);
        setColor(setting, (alpha << 24) | (Color.HSBtoRGB(hsb[0], hsb[1], hsb[2]) & 0xffffff));
    }
    private Panel panelAt(float x, float y) {
        for (int i = panels.size() - 1; i >= 0; i--) if (panels.get(i).contains(x, y)) return panels.get(i);
        return null;
    }
    private int contentHeight(Panel panel) {
        int height = 0;
        for (Module module : modules.in(panel.category))
            height += ROW + Math.round(moduleSettingsHeight(module) * visuals.get(module).expansion);
        if (panel.category == Category.CLIENT) height += ROW + Math.round(appearanceHeight() * appearance.expansion);
        return Math.max(ROW, height);
    }
    private int appearanceHeight() {
        int height = 78;
        for (Setting<?> setting : appearanceSettings) height += settingHeight(setting);
        return height;
    }
    private int moduleSettingsHeight(Module module) {
        int height = 40;
        for (Setting<?> setting : module.settings()) height += settingHeight(setting);
        return height;
    }
    private int settingHeight(Setting<?> setting) {
        int height = SETTING;
        if (setting instanceof com.scrimmy.client.module.basefinding.ChunkFinderV2.RankedSetting ranks)
            height = 22 + Math.max(1, Math.min(5, ranks.module.visible().size())) * 34;
        float expansion = clamp(controls.get(setting).expansion.value(), 0, 1);
        if (setting instanceof ColorSetting && setting != theme.accent) height = COLOR;
        else if (setting instanceof BlockListSetting blocks) height += Math.round((26 + blocks.get().size() * 20 + (blocks.get().isEmpty() ? 0 : COLOR)) * expansion);
        else if (setting instanceof GradientSetting) height = 60 + Math.round((34 + COLOR) * expansion);
        else if (setting instanceof ModeSetting mode) height += Math.round(mode.options().size() * 20 * expansion);
        else if (setting instanceof MultiSelectSetting multi) height += Math.round(multi.options().size() * 20 * expansion);
        if (setting.group() != null) height = Math.round(height * clamp(controls.get(setting.group()).group.value(), 0, 1));
        return height;
    }
    private String numberLabel(NumberSetting number) {
        if (number == theme.notifications.cornerRadius && number.get() < 0) return "Auto";
        ControlVisual visual = controls.get(number);
        double animated = visual.label.value();
        double current = number.step() >= 1 ? Math.round(animated) : Math.round(animated * 100) / 100.0;
        if (visual.labelText == null || current != visual.displayedLabel) {
            visual.displayedLabel = current;
            visual.labelText = number.step() >= 1 ? Long.toString(Math.round(current)) : Double.toString(current);
        }
        return visual.labelText;
    }
    private float response(float rate) {
        return theme.animations.get() ? 1 - (float)Math.exp(-rate * theme.animationSpeed.get() * dt) : 1;
    }
    private float motion(Animation animation, double target) {
        if (sidebar != null) return sidebar.spring(animation, target, SidebarMotion.Spring.SETTING);
        if (!theme.animations.get()) { animation.snap(target); return animation.value(); }
        return animation.spring(target, dt * theme.animationSpeed.get(), motionFrequency, motionDamping);
    }
    private float reveal(Animation animation, double index) {
        if (!theme.animations.get()) { animation.snap(closing ? 0 : 1); return animation.value(); }
        return animation.tween(closing ? 0 : 1, dt * theme.animationSpeed.get(), style.duration(), style.easing(), index * motionStagger);
    }
    private boolean panelsClosed() {
        for (Panel panel : panels) if (panel.reveal > .001f) return false;
        return true;
    }
    private int rowSlide(Visual visual) { return Math.round(motionSlide * (1 - visual.reveal) * (motionStagger > .001f ? 1 : 0)); }
    private float localX(double x) { return transform.local(x - originX); }
    private float localY(double y) { return transform.local(y - originY); }
    private GuiTransform.Track track(float x, float width) { return new GuiTransform.Track(x * transform.scale() + originX, width * transform.scale()); }
    private static float eased(float x) { return x * x * (3 - 2 * x); }
    private static float clamp(float value, float min, float max) { return Math.max(min, Math.min(max, value)); }
    private static boolean inside(float x, float y, float left, float top, int width, int height) {
        return x >= left && y >= top && x < left + width && y < top + height;
    }
    private static int blend(int a, int b, float f) {
        int result = 0;
        for (int shift = 0; shift <= 24; shift += 8) {
            int value = (int)(((a >>> shift) & 255) * (1 - f) + ((b >>> shift) & 255) * f);
            result |= value << shift;
        }
        return result;
    }
    private int fade(int color) { return ((int)((color >>> 24) * clamp(open, 0, 1) * drawOpacity) << 24) | (color & 0xffffff); }
    private void rounded(GuiGraphics g, int x, int y, int w, int h, int radius, int color) {
        RoundedRenderer.rounded(g, x, y, w, h, radius, fade(color));
    }
    private void rounded(GuiGraphics g, int x, int y, int w, int h, int radius, int color, ScreenRectangle clip) {
        if (clip == null) rounded(g, x, y, w, h, radius, color);
        else RoundedRenderer.rounded(g, x, y, w, h, radius, fade(color), clip);
    }
    private void roundedSmooth(GuiGraphics g, float x, float y, float w, int h, int radius, int color) {
        roundedSmooth(g, x, y, w, h, radius, color, null);
    }
    private void roundedSmooth(GuiGraphics g, float x, float y, float w, int h, int radius, int color, ScreenRectangle clip) {
        int left = (int)Math.floor(x), top = (int)Math.floor(y), width = Math.max(1, (int)Math.ceil(w));
        g.pose().pushMatrix();
        g.pose().translate(x - left, y - top);
        g.pose().translate(left, top);
        g.pose().scale(w / width, 1);
        rounded(g, 0, 0, width, h, radius, color, clip);
        g.pose().popMatrix();
    }
    private void draw(GuiGraphics g, String value, int x, int y, int color) {
        int textColor = fade(GlassStyle.readableText(color));
        if (textColor >>> 24 != 0) ClientFonts.draw(g, value, x, y, textColor);
    }
    private void drawClipped(GuiGraphics g, String value, int x, int y, int maxWidth, int color) {
        if (maxWidth <= 0) return;
        g.enableScissor(x, y - 3, x + maxWidth, y + 12);
        draw(g, value, x, y, color);
        g.disableScissor();
    }
    private void renderTooltip(GuiGraphics g, float mx, float my, int screenWidth, int screenHeight) {
        boolean sameHover = tooltip != null && tooltip.equals(hoveredTooltip);
        if (sameHover) tooltipTime += sidebar == null ? dt * theme.animationSpeed.get() : (float) sidebar.seconds;
        else { hoveredTooltip = tooltip; tooltipTime = 0; }
        boolean same = tooltip != null && tooltip.equals(lastTooltip);
        boolean immediate = sidebar != null && sidebar.instant;
        float opacity = motion(tooltipFade, same && (immediate || tooltipTime >= UiTokens.TOOLTIP_DELAY) ? 1 : 0);
        if (!same && opacity < .01f && tooltip != null) {
            lastTooltip = tooltip;
            tooltipLines = ClientFonts.wrap(tooltip, Math.max(1, Math.min(304, screenWidth - 26)));
            tooltipFontRevision = ClientFonts.revision();
            if (immediate) opacity = motion(tooltipFade, 1);
        }
        if (lastTooltip != null && tooltipFontRevision != ClientFonts.revision()) {
            tooltipLines = ClientFonts.wrap(lastTooltip, Math.max(1, Math.min(304, screenWidth - 26)));
            tooltipFontRevision = ClientFonts.revision();
        }
        if (opacity < .001f || tooltipLines.length == 0) return;
        tooltipWidth = 0;
        for (String line : tooltipLines) tooltipWidth = Math.max(tooltipWidth, ClientFonts.width(line));
        int w = Math.min(screenWidth - 10, tooltipWidth + 16), h = tooltipLines.length * 12 + 12;
        int x = (int)clamp(mx + 9, 5, Math.max(5, screenWidth - w - 5));
        int y = (int)clamp(my + 13, 5, Math.max(5, screenHeight - h - 5));
        drawOpacity = opacity;
        g.nextStratum();
        RoundedRenderer.surface(g, x, y, w, h, GlassStyle.radius(GlassStyle.MEDIUM),
                clamp(open, 0, 1) * opacity, blur.texture());
        for (int i = 0; i < tooltipLines.length; i++) draw(g, tooltipLines[i], x + 8, y + 7 + i * 12, TEXT);
        drawOpacity = 1;
    }
    private static String keyName(int key) {
        if (key < 0) return "None";
        if (key == GLFW.GLFW_KEY_RIGHT_SHIFT) return "Right Shift";
        if (key == GLFW.GLFW_KEY_LEFT_SHIFT) return "Left Shift";
        if (key == GLFW.GLFW_KEY_ESCAPE) return "Escape";
        String name = GLFW.glfwGetKeyName(key, 0);
        return name == null ? "Key " + key : name.toUpperCase();
    }

    private final class Sidebar {
        private static final int CATEGORY_TOP = 43, CATEGORY_STEP = 22, CATEGORY_HEIGHT = 20;
        private static final int GEAR_X = 6, GEAR_Y = 37, GEAR_WIDTH = 24, GEAR_HEIGHT = 21;
        private static final int TOGGLE_RIGHT = 35, TOGGLE_Y = 42;
        private static final int MAX_QUERY = 64, ICON_SIZE = 12;
        private static final String SETTINGS_GEAR = "\ue006";
        private static final Style ICON_STYLE = Style.EMPTY.withFont(
                new FontDescription.Resource(Identifier.fromNamespaceAndPath("scrimmyclient", "sidebar_icons")));
        private final Category[] categories = Category.values();
        private final Animation[] categoryHover = new Animation[categories.length];
        private final SidebarLabel[] categoryNames = new SidebarLabel[categories.length];
        private final ClientFonts.RetainedGlyph[] categoryIcons = new ClientFonts.RetainedGlyph[categories.length];
        private final SidebarLabel[] categorySizes = new SidebarLabel[categories.length];
        private final String[] categoryCounts = new String[categories.length];
        private final Card[] cards = new Card[modules.all().size() + 1], visible = new Card[cards.length];
        private final Card[] exitingSettings = new Card[cards.length];
        private final Animation window = new Animation(), scrollMotion = new Animation(), scrollbar = new Animation();
        private final Animation indicatorY = new Animation(CATEGORY_TOP), indicatorHeight = new Animation(CATEGORY_HEIGHT);
        private final Animation indicatorAlpha = new Animation(1), searchFocus = new Animation(), searchHover = new Animation();
        private final Animation backHover = new Animation();
        private final Animation emptyAlpha = new Animation(), header = new Animation(1);
        private final WindowFrame[] windowFrames = new WindowFrame[SidebarMotion.WINDOW_SCALE_STEPS + 1];
        private final IslandLogo logo = new IslandLogo();
        private final SidebarLabel brand = new SidebarLabel(true), player = new SidebarLabel(true),
                active = new SidebarLabel(false), search = new SidebarLabel(false), back = new SidebarLabel(true), empty = new SidebarLabel(false);
        private SidebarLabel title = new SidebarLabel(true), counts = new SidebarLabel(false);
        private SidebarLabel previousTitle = new SidebarLabel(true), previousCounts = new SidebarLabel(false);
        private Category selected = categories[0];
        private Card settings;
        private SidebarLayout layout;
        private ScreenRectangle viewport, contentClip;
        private float preferredScale, scrollTarget, scroll, maxScroll, savedGridScroll;
        private int visibleCount, exitingSettingsCount;
        private boolean firstFrame = true, instant, gridMoving, previousHadCounts, snapLabels;
        private double seconds, scrollbarHold;
        private float previousHeadingOpacity;
        private int frameGuiScale;
        private float pixelScaleX, pixelScaleY;
        private int headingCount = -1, headingEnabled = -1, activeCount = -1;
        private String countsText = "", activeText = "";
        private String query = "";
        private boolean searchFocused, selectQuery;
        private int fontRevision = -1;

        Sidebar() {
            for (int i = 0; i < cards.length - 1; i++) {
                Module module = modules.all().get(i);
                cards[i] = new Card(module, module.name(), ModuleDescriptions.forModule(module));
            }
            cards[cards.length - 1] = new Card(null, APPEARANCE, "Customize the ClickGUI and notifications.");
            for (int i = 0; i < categories.length; i++) {
                categoryHover[i] = new Animation();
                categoryNames[i] = new SidebarLabel(false);
                categorySizes[i] = new SidebarLabel(false);
                categoryCounts[i] = Integer.toString(modules.in(categories[i]).size());
            }
            filter();
        }

        void prepare() {
            float preference = theme.guiScale.get().floatValue();
            boolean resized = viewport == null || viewport.width() != width || viewport.height() != height;
            var clientWindow = minecraft.getWindow();
            int guiScale = clientWindow.getGuiScale();
            float px = Math.max(1, clientWindow.getWidth()) / (float) Math.max(1, width);
            float py = Math.max(1, clientWindow.getHeight()) / (float) Math.max(1, height);
            if (resized || preference != preferredScale || frameGuiScale != guiScale || pixelScaleX != px || pixelScaleY != py) {
                preferredScale = preference;
                frameGuiScale = guiScale;
                pixelScaleX = px;
                pixelScaleY = py;
                viewport = new ScreenRectangle(0, 0, width, height);
                layout = SidebarLayout.fit(width, height, preference);
                prepareWindowFrames();
                useWindowFrame(window.value());
                placeGrid(scroll, scroll, false);
            }
            int revision = ClientFonts.revision();
            if (fontRevision != revision) {
                fontRevision = revision;
                logo.prepare();
                for (int i = 0; i < categories.length; i++) {
                    categoryIcons[i] = ClientFonts.retainGlyph(categoryIcon(categories[i]), ICON_STYLE);
                }
                // Each card needs its own retained draw state for its position and tint.
                for (Card card : cards) card.gear = ClientFonts.retainGlyph(SETTINGS_GEAR, ICON_STYLE);
            }
            int brandX = logo.ready ? 44 : 14;
            brand.set("Scrimmy Client", SidebarLayout.RAIL - brandX - 5);
            player.set(minecraft.getUser().getName(), SidebarLayout.RAIL - 26);
            empty.set("No modules found", layout.contentWidth() - 10);
            back.set("Back", 48);
            for (int i = 0; i < categories.length; i++) {
                categoryNames[i].set(categories[i].title(), SidebarLayout.RAIL - 50);
                categorySizes[i].set(categoryCounts[i], 16);
            }
            for (Card card : cards) {
                card.title.set(card.name, layout.cardWidth() - 16);
                card.detail.set(card.description, layout.cardWidth() - 16);
            }
            refreshSearch();
            refreshCounts();
        }

        private String categoryIcon(Category category) {
            return switch (category) {
                case COMBAT -> "\ue000"; // Shield
                case RENDER -> "\ue001"; // Eye
                case CLIENT -> "\ue002"; // Sliders
                case BASEFINDING -> "\ue003"; // Magnifying glass
                case VISUAL -> "\ue004"; // Sparkle
                default -> "\ue005"; // Generic plus
            };
        }

        private void refreshCounts() {
            int totalEnabled = 0, matchingEnabled = 0, matchingCount = 0;
            for (Card card : cards) {
                if (card.module != null && card.module.enabled()) totalEnabled++;
            }
            for (int i = 0; i < visibleCount; i++) {
                Module module = visible[i].module;
                if (module == null) continue;
                matchingCount++;
                if (module.enabled()) matchingEnabled++;
            }
            if (headingCount != matchingCount || headingEnabled != matchingEnabled) {
                headingCount = matchingCount;
                headingEnabled = matchingEnabled;
                countsText = matchingCount + (matchingCount == 1 ? " module, " : " modules, ") + matchingEnabled + " enabled";
            }
            if (activeCount != totalEnabled) {
                activeCount = totalEnabled;
                activeText = totalEnabled + " active";
            }
            title.set(heading(settings), layout.contentWidth() - (settings == null ? 0 : 65));
            counts.set(countsText, layout.contentWidth());
            active.set(activeText, SidebarLayout.RAIL - 26);
        }

        private void filter() {
            String term = query.strip().toLowerCase(Locale.ROOT);
            visibleCount = 0;
            for (Card card : cards) {
                if (term.isEmpty() ? card.category == selected : card.searchName.contains(term))
                    visible[visibleCount++] = card;
            }
        }

        // Clip rectangles are immutable. Reuse a finely sampled set for the opening zoom.
        private void prepareWindowFrames() {
            for (int i = 0; i < windowFrames.length; i++) {
                float progress = (float) i / SidebarMotion.WINDOW_SCALE_STEPS;
                float zoom = SidebarMotion.WINDOW_START_SCALE + (1 - SidebarMotion.WINDOW_START_SCALE) * progress;
                float scale = layout.scale() * zoom;
                float x = (width - layout.width() * scale) / 2;
                float y = (height - layout.height() * scale) / 2;
                if (i == SidebarMotion.WINDOW_SCALE_STEPS) {
                    x = Math.round(x * pixelScaleX) / pixelScaleX;
                    y = Math.round(y * pixelScaleY) / pixelScaleY;
                }
                int left = (int) Math.ceil(x + SidebarLayout.CONTENT_X * scale);
                int top = (int) Math.ceil(y + SidebarLayout.CONTENT_TOP * scale);
                int right = (int) Math.floor(x + layout.contentRight() * scale);
                int bottom = (int) Math.floor(y + layout.contentBottom() * scale);
                windowFrames[i] = new WindowFrame(x, y, scale,
                        new ScreenRectangle(left, top, Math.max(0, right - left), Math.max(0, bottom - top)));
            }
        }

        private void useWindowFrame(float progress) {
            WindowFrame frame = windowFrames[Math.round(SidebarMotion.unit(progress) * SidebarMotion.WINDOW_SCALE_STEPS)];
            originX = frame.x();
            originY = frame.y();
            contentClip = frame.clip();
            if (transform.scale() != frame.scale() || transform.minecraftScale() != frameGuiScale)
                transform.update(frame.scale(), frameGuiScale);
        }

        private record WindowFrame(float x, float y, float scale, ScreenRectangle clip) {}

        private boolean animationsOff() {
            return !theme.animations.get() || theme.guiAnimations.get().equals("Off");
        }

        private float spring(Animation value, double target, SidebarMotion.Spring tuning) {
            return SidebarMotion.spring(value, target, seconds, instant, tuning);
        }

        private float ease(Animation value, float target, double duration, double delay) {
            return SidebarMotion.ease(value, target, seconds, instant, duration, delay);
        }

        void render(GuiGraphics g) {
            if (layout == null) return;
            instant = animationsOff();
            double rate = theme.guiAnimations.get().equals("Fast") ? SidebarMotion.FAST_MULTIPLIER : 1;
            seconds = firstFrame ? 0 : dt * theme.animationSpeed.get() * rate;
            firstFrame = false;
            open = ease(window, closing ? 0 : 1, closing ? SidebarMotion.WINDOW_CLOSE : SidebarMotion.WINDOW_OPEN, 0);
            if (closing && open == 0) { finishClose(); return; }
            if (open <= SidebarMotion.EPSILON) return;

            useWindowFrame(open);
            snapLabels = open == 1;
            drawnAccent = theme.colors.displayed();
            pointerDown = GlassStyle.pointerDown();
            float mx = localX(minecraft.mouseHandler.getScaledXPos(minecraft.getWindow()));
            float my = localY(minecraft.mouseHandler.getScaledYPos(minecraft.getWindow()));
            tooltip = null;
            maxScroll = Math.max(0, (settings == null ? layout.gridHeight(visibleCount) : updateSettings()) - layout.contentHeight());
            scrollTarget = clamp(scrollTarget, 0, maxScroll);
            scroll = clamp(spring(scrollMotion, scrollTarget, SidebarMotion.Spring.SCROLL), 0, maxScroll);
            advanceGrid();

            blur.capture(minecraft);
            rounded(g, 0, 0, width, height, 0, GlassStyle.SCRIM);
            g.pose().pushMatrix().translate(originX, originY).scale(transform.scale(), transform.scale());
            g.nextStratum();
            RoundedRenderer.surface(g, 0, 0, layout.width(), layout.height(), panelRadius(), open, blur.texture(), eased(open));
            g.nextStratum();
            renderChrome(g, mx, my);
            g.nextStratum();
            renderExitingSettings(g);
            renderCards(g, mx, my);
            if (settings != null) {
                g.nextStratum();
                float amount = ease(settings.settingsAlpha, 1, SidebarMotion.SETTINGS_IN, 0);
                settings.renderedSlide = SidebarMotion.SETTINGS_SLIDE * (1 - amount);
                renderSettings(g, settings, scroll, settings.renderedSlide, amount, mx, my);
            }
            renderScrollbar(g);
            renderTooltip(g, mx, my, layout.width(), layout.height());
            g.pose().popMatrix();
        }

        private void renderChrome(GuiGraphics g, float mx, float my) {
            int radius = GlassStyle.radius(GlassStyle.SMALL);
            for (int i = 0; i < categories.length; i++) {
                int y = CATEGORY_TOP + i * CATEGORY_STEP;
                float hover = rowState(categoryHover[i], inside(mx, my, 9, y, SidebarLayout.RAIL - 17, CATEGORY_HEIGHT));
                rounded(g, 9, y, SidebarLayout.RAIL - 17, CATEGORY_HEIGHT, radius, GlassStyle.row(hover));
            }
            float targetY = CATEGORY_TOP + selected.ordinal() * CATEGORY_STEP;
            float y = spring(indicatorY, targetY, SidebarMotion.Spring.INDICATOR);
            float alpha = SidebarMotion.unit(spring(indicatorAlpha, query.isBlank() ? 1 : 0, SidebarMotion.Spring.INDICATOR));
            float height = spring(indicatorHeight, query.isBlank() ? CATEGORY_HEIGHT : 0, SidebarMotion.Spring.INDICATOR);
            height = Math.max(0, height - Math.min(3, Math.abs(targetY - y) * .12f));
            if (alpha > SidebarMotion.EPSILON && height > SidebarMotion.EPSILON) {
                if (open == 1 && y == targetY) y = snapY(y);
                g.pose().pushMatrix().translate(0, y + (CATEGORY_HEIGHT - height) / 2).scale(1, height / CATEGORY_HEIGHT);
                drawOpacity = alpha;
                rounded(g, 9, 0, SidebarLayout.RAIL - 17, CATEGORY_HEIGHT, radius, GlassStyle.selected(0, drawnAccent));
                rounded(g, 9, 5, 2, 10, radius, drawnAccent);
                drawOpacity = 1;
                g.pose().popMatrix();
            }
            for (int i = 0; i < categories.length; i++) {
                int row = CATEGORY_TOP + i * CATEGORY_STEP;
                float highlight = alpha * clamp(1 - Math.abs(y - row) / CATEGORY_STEP, 0, 1);
                float hover = categoryHover[i].value();
                drawIcon(g, categoryIcons[i], 16, row + (CATEGORY_HEIGHT - ICON_SIZE) / 2,
                        GlassStyle.readableText(blend(MUTED, drawnAccent, highlight)), viewport);
                categoryNames[i].draw(g, 30, row + 6, blend(TEXT, MUTED, .22f * Math.max(0, -hover)), viewport);
                categorySizes[i].draw(g, SidebarLayout.RAIL - 24, row + 6, blend(MUTED, TEXT, .5f * Math.max(0, hover)), viewport);
            }
            if (logo.ready) logo.draw(g, 13, 12, Math.min(20, 25 / logo.aspect), fade(TEXT), viewport);
            brand.draw(g, logo.ready ? 44 : 14, 17, TEXT, viewport);
            int profileY = layout.height() - 43;
            rounded(g, 9, profileY, SidebarLayout.RAIL - 17, 31, radius, GlassStyle.ROW);
            player.draw(g, 15, profileY + 5, TEXT, viewport);
            active.draw(g, 15, profileY + 18, MUTED, viewport);

            renderHeading(g, mx, my, radius);
            int x = SidebarLayout.CONTENT_X, sy = layout.searchY();
            float focus = SidebarMotion.unit(spring(searchFocus, searchFocused ? 1 : 0, SidebarMotion.Spring.HOVER));
            int searchFill = GlassStyle.row(rowState(searchHover, inside(mx, my, x, sy, layout.contentWidth(), 24)));
            rounded(g, x, sy, layout.contentWidth(), 24, radius,
                    blend(searchFill, GlassStyle.selected(searchFill, drawnAccent), focus));
            RoundedRenderer.outline(g, x, sy, layout.contentWidth(), 24, radius,
                    fade(GlassStyle.alpha(drawnAccent, focus * .42f)));
            if (focus > SidebarMotion.EPSILON && (searchFocused || !query.isEmpty())) {
                int textWidth = search.drawnWidth();
                drawOpacity = focus;
                if (selectQuery) rounded(g, x + 7, sy + 5, textWidth + 2, 14, radius,
                        GlassStyle.selected(GlassStyle.ROW_HOVER, drawnAccent));
                else rounded(g, x + 8 + textWidth, sy + 6, 1, 12, radius, drawnAccent);
                drawOpacity = 1;
            }
            search.draw(g, x + 8, sy + 8, blend(MUTED, TEXT, query.isEmpty() ? focus : 1), viewport);
        }

        private void renderHeading(GuiGraphics g, float mx, float my, int radius) {
            int x = SidebarLayout.CONTENT_X;
            float progress = ease(header, 1, SidebarMotion.HEADER_DURATION, 0);
            boolean previousSnap = snapLabels;
            snapLabels &= progress == 1;
            if (progress < 1 && previousTitle.label != null && previousTitle.revision == fontRevision) {
                drawOpacity = previousHeadingOpacity * (1 - progress);
                g.pose().pushMatrix().translate(0, -SidebarMotion.HEADER_SLIDE * progress);
                previousTitle.draw(g, x, 16, TEXT, viewport);
                if (previousHadCounts) previousCounts.draw(g, x, 31, MUTED, viewport);
                g.pose().popMatrix();
            }
            drawOpacity = progress;
            g.pose().pushMatrix().translate(0, SidebarMotion.HEADER_SLIDE * (1 - progress));
            title.draw(g, x, 16, TEXT, viewport);
            if (settings == null) counts.draw(g, x, 31, MUTED, viewport);
            g.pose().popMatrix();
            float backOpacity = settings == null ? (previousHadCounts ? 0 : 1 - progress) : progress;
            if (backOpacity > SidebarMotion.EPSILON) {
                drawOpacity = backOpacity;
                int bx = layout.contentRight() - 54;
                float hover = rowState(backHover, settings != null && inside(mx, my, bx, 11, 54, 23));
                rounded(g, bx, 11, 54, 23, radius, GlassStyle.row(hover));
                back.draw(g, bx + 9, 18, blend(TEXT, drawnAccent, .35f * Math.max(0, hover)), viewport);
            }
            drawOpacity = 1;
            snapLabels = previousSnap;
        }

        private float snapY(float y) {
            return snapCoordinate(y, originY, transform.scale(), pixelScaleY);
        }

        private float snapCoordinate(float value, float origin, float scale, float pixelScale) {
            float physical = (origin + value * scale) * pixelScale;
            return value + (Math.round(physical) - physical) / (scale * pixelScale);
        }

        /** Rebase surviving cards into the new scroll space and let removed cards finish in place. */
        private void placeGrid(float oldScroll, float nextScroll, boolean animate) {
            for (Card card : cards) card.nextSlot = -1;
            if (settings == null) for (int i = 0; i < visibleCount; i++) visible[i].nextSlot = i;
            int first = Math.max(0, (int) (nextScroll / SidebarLayout.CARD_STEP) * 2);
            for (Card card : cards) {
                int next = card.nextSlot;
                if (next >= 0) {
                    float previousX = card.targetX, previousY = card.targetY;
                    card.targetX = layout.cardX(next);
                    card.targetY = layout.cardY(next);
                    if (!animate) {
                        card.entering = false;
                        card.x.snap(card.targetX);
                        card.y.snap(card.targetY);
                        card.alpha.snap(1);
                    } else if (card.slot < 0 && card.alpha.value() == 0) {
                        card.entering = true;
                        card.x.snap(card.targetX);
                        card.y.snap(card.targetY + SidebarMotion.CARD_ENTER_SLIDE);
                        card.delay = Math.min(SidebarMotion.MAX_STAGGER, SidebarMotion.CARD_STAGGER * Math.max(0, next - first));
                    } else {
                        float scrollShift = nextScroll - (card.slot < 0 ? 0 : oldScroll);
                        if (scrollShift != 0) card.y.snap(card.y.value() + scrollShift);
                        if (scrollShift != 0 || previousX != card.targetX || previousY != card.targetY) {
                            card.entering = false;
                            card.delay = 0;
                        }
                    }
                } else if (!animate) {
                    card.entering = false;
                    card.alpha.snap(0);
                } else if (card.slot >= 0) {
                    card.entering = false;
                    float y = card.y.value() - oldScroll;
                    card.y.snap(y);
                    card.targetX = card.x.value();
                    card.targetY = y - SidebarMotion.CARD_EXIT_SLIDE;
                    card.delay = 0;
                    // A tile still waiting for its entry stagger has never been displayed.
                    if (card.alpha.value() == 0) card.alpha.snap(0);
                }
                card.slot = next;
            }
            gridMoving = animate;
        }

        private void advanceGrid() {
            if (!gridMoving) return;
            boolean moving = false;
            for (Card card : cards) {
                if (card.slot < 0 && card.alpha.value() == 0) continue;
                float goal = card.slot < 0 ? 0 : 1;
                float alpha = ease(card.alpha, goal, goal == 0 ? SidebarMotion.CARD_OUT : SidebarMotion.CARD_IN, card.delay);
                if (card.entering) {
                    // The slide shares the staggered fade's clock, including partial frames at the delay boundary.
                    card.y.snap(card.targetY + SidebarMotion.CARD_ENTER_SLIDE * (1 - alpha));
                    if (alpha == 1) card.entering = false;
                } else if (alpha > 0) {
                    spring(card.x, card.targetX, SidebarMotion.Spring.REFLOW);
                    spring(card.y, card.targetY, SidebarMotion.Spring.REFLOW);
                }
                if (!SidebarMotion.settled(card.alpha, goal) || alpha > 0 && (!SidebarMotion.settled(card.x, card.targetX)
                        || !SidebarMotion.settled(card.y, card.targetY))) moving = true;
            }
            gridMoving = moving;
        }

        private void renderCards(GuiGraphics g, float mx, float my) {
            if (gridMoving) {
                for (Card card : cards) {
                    if (card.slot < 0 && card.alpha.value() > 0) renderCard(g, card, false, mx, my);
                }
            }
            if (settings == null) {
                int first = gridMoving ? 0 : Math.max(0, (int) (scroll / SidebarLayout.CARD_STEP) * 2);
                for (int i = first; i < visibleCount; i++) {
                    if (!gridMoving && layout.cardY(i) - scroll >= layout.contentBottom()) break;
                    renderCard(g, visible[i], true, mx, my);
                }
            }
            float emptyOpacity = ease(emptyAlpha, settings == null && visibleCount == 0 ? 1 : 0,
                    SidebarMotion.CARD_IN, 0);
            if (emptyOpacity > SidebarMotion.EPSILON) {
                drawOpacity = emptyOpacity;
                empty.draw(g, SidebarLayout.CONTENT_X + 5, SidebarLayout.CONTENT_TOP + 10, MUTED, contentClip);
                drawOpacity = 1;
            }
        }

        private float cardY(Card card) {
            float y = card.y.value() - (card.slot < 0 ? 0 : scroll);
            return open == 1 && !gridMoving && SidebarMotion.settled(scrollMotion, scrollTarget) ? snapY(y) : y;
        }

        private float cardX(Card card) {
            float x = card.x.value();
            return open == 1 && !gridMoving ? snapCoordinate(x, originX, transform.scale(), pixelScaleX) : x;
        }

        private void renderCard(GuiGraphics g, Card card, boolean interactive, float mx, float my) {
            int w = layout.cardWidth(), h = SidebarLayout.CARD_HEIGHT;
            float x = cardX(card), y = cardY(card);
            float alpha = SidebarMotion.unit(card.alpha.value());
            if (alpha <= SidebarMotion.EPSILON || y >= layout.contentBottom() || y + h <= SidebarLayout.CONTENT_TOP) return;
            boolean listHovered = interactive && inContent(mx, my);
            boolean cardHover = listHovered && inside(mx, my, x, y, w, h);
            boolean gearHover = listHovered && inside(mx, my, x + GEAR_X, y + GEAR_Y, GEAR_WIDTH, GEAR_HEIGHT);
            float cardState = rowState(card.hover, cardHover), gearState = rowState(card.gearHover, gearHover);

            drawOpacity = alpha;
            boolean previousSnap = snapLabels;
            snapLabels &= !gridMoving && SidebarMotion.settled(scrollMotion, scrollTarget);
            g.pose().pushMatrix().translate(x, y);
            rounded(g, 0, 0, w, h, GlassStyle.radius(GlassStyle.MEDIUM), GlassStyle.row(cardState), contentClip);
            card.title.draw(g, 8, 8, blend(TEXT, MUTED, .24f * Math.max(0, -cardState)), contentClip);
            card.detail.draw(g, 8, 24, blend(MUTED, TEXT, .32f * Math.max(0, cardState)), contentClip);
            if (card.module != null) {
                float state = SidebarMotion.unit(spring(card.toggle, card.module.enabled() ? 1 : 0, SidebarMotion.Spring.TOGGLE));
                toggle(g, w - TOGGLE_RIGHT, TOGGLE_Y, state, contentClip);
            }
            rounded(g, GEAR_X, GEAR_Y, GEAR_WIDTH, GEAR_HEIGHT, GlassStyle.radius(GlassStyle.SMALL),
                    GlassStyle.row(gearState), contentClip);
            drawIcon(g, card.gear, GEAR_X + (GEAR_WIDTH - ICON_SIZE) / 2, GEAR_Y + (GEAR_HEIGHT - ICON_SIZE) / 2,
                    blend(MUTED, drawnAccent, Math.max(0, gearState)), contentClip);
            g.pose().popMatrix();
            drawOpacity = 1;
            snapLabels = previousSnap;
            if (gearHover) tooltip = "Settings";
            else if (cardHover) tooltip = card.description;
        }

        private void renderScrollbar(GuiGraphics g) {
            scrollbarHold = Math.max(0, scrollbarHold - seconds);
            boolean moving = !SidebarMotion.settled(scrollMotion, scrollTarget) || scrollbarHold > 0;
            float alpha = SidebarMotion.unit(spring(scrollbar, maxScroll > 0 && moving ? 1 : 0,
                    SidebarMotion.Spring.SCROLLBAR));
            if (alpha <= SidebarMotion.EPSILON || maxScroll <= 0) return;
            int height = layout.contentHeight();
            int thumb = Math.max(12, Math.round(height * (height / (height + maxScroll))));
            float y = SidebarLayout.CONTENT_TOP + (height - thumb) * scroll / maxScroll;
            drawOpacity = alpha;
            rounded(g, layout.contentRight() + 3, SidebarLayout.CONTENT_TOP, 2, height,
                    GlassStyle.radius(GlassStyle.SMALL), GlassStyle.ROW_HOVER);
            g.pose().pushMatrix().translate(layout.contentRight() + 3, y);
            rounded(g, 0, 0, 2, thumb, GlassStyle.radius(GlassStyle.SMALL), GlassStyle.alpha(MUTED, .55f));
            g.pose().popMatrix();
            drawOpacity = 1;
        }

        private void drawIcon(GuiGraphics g, ClientFonts.RetainedGlyph icon, int x, int y, int color, ScreenRectangle clip) {
            float tx = x, ty = y;
            if (snapLabels) {
                var pose = g.pose();
                tx = snapCoordinate(tx, pose.m20(), pose.m00(), pixelScaleX);
                ty = snapCoordinate(ty, pose.m21(), pose.m11(), pixelScaleY);
            }
            icon.draw(g, tx, ty, fade(color), clip);
        }

        private String heading(Card pane) {
            return pane != null ? pane.name : query.isBlank() ? selected.title() : "Search results";
        }

        private List<Setting<?>> settingsList(Card pane) {
            return pane.module == null ? appearanceSettings : pane.module.settings();
        }

        private int updateSettings() {
            List<Setting<?>> entries = settingsList(settings);
            int total = 0;
            for (int i = 0; i < entries.size(); i++) {
                Setting<?> setting = entries.get(i);
                if (!controls.containsKey(setting)) controls.put(setting, new ControlVisual(setting));
                animateSetting(setting);
                total += settingHeight(setting);
            }
            settings.settingsHeight = total;
            motion(guiBinding, bindingGui ? 1 : 0);
            return total + (settings.module == null ? 70 : 32);
        }

        private void renderExitingSettings(GuiGraphics g) {
            for (int i = 0; i < exitingSettingsCount;) {
                Card pane = exitingSettings[i];
                float amount = ease(pane.settingsAlpha, 0, SidebarMotion.SETTINGS_OUT, 0);
                if (amount <= SidebarMotion.EPSILON) {
                    pane.settingsAlpha.snap(0);
                    exitingSettings[i] = exitingSettings[--exitingSettingsCount];
                    exitingSettings[exitingSettingsCount] = null;
                    continue;
                }
                g.nextStratum();
                float slide = SidebarMotion.SETTINGS_SLIDE * (1 - amount);
                renderSettings(g, pane, pane.settingsScroll, slide, amount, -10000, -10000);
                i++;
            }
        }

        private void renderSettings(GuiGraphics g, Card pane, float paneScroll, float slide, float alpha, float mx, float my) {
            if (alpha <= SidebarMotion.EPSILON) return;
            int x = SidebarLayout.CONTENT_X, w = layout.contentWidth();
            float offset = slide - paneScroll;
            int whole = (int) Math.floor(offset);
            float fraction = offset - whole;
            int startY = SidebarLayout.CONTENT_TOP + whole, y = startY;
            boolean hovered = inContent(mx, my);
            my = hovered ? my - fraction : -10000;
            drawOpacity = alpha;
            g.enableScissor(x, SidebarLayout.CONTENT_TOP, layout.contentRight(), layout.contentBottom());
            g.pose().pushMatrix().translate(0, fraction);
            List<Setting<?>> entries = settingsList(pane);
            for (int i = 0; i < entries.size(); i++) {
                Setting<?> setting = entries.get(i);
                int height = settingHeight(setting);
                if (y >= layout.contentBottom()) break;
                if (y + height > SidebarLayout.CONTENT_TOP) renderSetting(g, setting, x, y, w, mx, my);
                y += height;
            }
            int actionsY = startY + pane.settingsHeight;
            if (actionsY < layout.contentBottom() && actionsY + 70 > SidebarLayout.CONTENT_TOP) {
                if (pane.module == null) renderAppearanceActions(g, x, actionsY, w, mx, my);
                else renderKeybind(g, pane.module, x, actionsY, w, mx, my);
            }
            g.pose().popMatrix();
            g.disableScissor();
            drawOpacity = 1;
        }

        boolean click(float x, float y, int button) {
            if (layout == null || !inside(x, y, 0, 0, layout.width(), layout.height())) return false;
            if (button != 0) return true;
            if (inside(x, y, SidebarLayout.CONTENT_X, layout.searchY(), layout.contentWidth(), 24)) {
                focusSearch(false);
                return true;
            }
            if (searchFocused) {
                searchFocused = selectQuery = false;
                refreshSearch();
            }
            for (int i = 0; i < categories.length; i++) {
                if (!inside(x, y, 9, CATEGORY_TOP + i * CATEGORY_STEP, SidebarLayout.RAIL - 17, CATEGORY_HEIGHT)) continue;
                if (selected != categories[i] || !query.isEmpty() || settings != null) {
                    selected = categories[i];
                    query = "";
                    filter();
                    refreshSearch();
                    changeView(null, 0);
                }
                return true;
            }
            if (settings != null && inside(x, y, layout.contentRight() - 54, 11, 54, 23)) {
                changeView(null, savedGridScroll);
                return true;
            }
            if (!inContent(x, y)) return true;
            if (settings != null) {
                clickSettings(x, y);
                return true;
            }
            int cardWidth = layout.cardWidth();
            for (int i = visibleCount - 1; i >= 0; i--) {
                Card card = visible[i];
                if (card.alpha.value() <= SidebarMotion.EPSILON) continue;
                float cx = cardX(card), cy = cardY(card);
                if (!inside(x, y, cx, cy, cardWidth, SidebarLayout.CARD_HEIGHT)) continue;
                if (card.module == null || inside(x, y, cx + GEAR_X, cy + GEAR_Y, GEAR_WIDTH, GEAR_HEIGHT)) {
                    savedGridScroll = scroll;
                    changeView(card, 0);
                } else if (inside(x, y, cx + cardWidth - TOGGLE_RIGHT - 6, cy + TOGGLE_Y - 6, 36, 24)) {
                    card.module.toggle(Module.ToggleSource.CLICK_GUI);
                    refreshCounts();
                }
                break;
            }
            return true;
        }

        private void clickSettings(float x, float y) {
            float offset = settings.renderedSlide - scroll;
            int whole = (int) Math.floor(offset);
            int rowY = SidebarLayout.CONTENT_TOP + whole;
            y -= offset - whole;
            int w = layout.contentWidth();
            List<Setting<?>> entries = settingsList(settings);
            for (int i = 0; i < entries.size(); i++) {
                Setting<?> setting = entries.get(i);
                int height = settingHeight(setting);
                if (inside(x, y, SidebarLayout.CONTENT_X, rowY, w, height)) {
                    settingClick(null, setting, SidebarLayout.CONTENT_X, rowY, w, x, y, 0);
                    return;
                }
                rowY += height;
            }
            if (settings.module == null) appearanceClick(y, rowY, 0);
            else if (y >= rowY && y < rowY + 32) { bindingModule = settings.module; bindingGui = false; bindingHudEditor = false; }
        }

        private boolean inContent(float x, float y) {
            return inside(x, y, SidebarLayout.CONTENT_X, SidebarLayout.CONTENT_TOP,
                    layout.contentWidth(), layout.contentHeight());
        }

        boolean scroll(float x, float y, double vertical) {
            if (layout == null || !inContent(x, y)) return false;
            scrollTarget = clamp(scrollTarget - (float) vertical * 34, 0, maxScroll);
            scrollbarHold = SidebarMotion.SCROLLBAR_HOLD;
            return true;
        }

        private void changeView(Card next, float target) {
            boolean animate = !animationsOff();
            if (animate && !heading(next).equals(title.value)) beginHeadingTransition();
            if (settings != next) {
                if (animate && settings != null && settings.settingsAlpha.value() > 0) {
                    settings.settingsScroll = scroll;
                    exitingSettings[exitingSettingsCount++] = settings;
                } else if (settings != null) settings.settingsAlpha.snap(0);
                for (int i = 0; i < exitingSettingsCount; i++) {
                    if (exitingSettings[i] != next) continue;
                    exitingSettings[i] = exitingSettings[--exitingSettingsCount];
                    exitingSettings[exitingSettingsCount] = null;
                    break;
                }
                settings = next;
                if (settings != null)
                    settings.renderedSlide = animate ? SidebarMotion.SETTINGS_SLIDE * (1 - SidebarMotion.unit(settings.settingsAlpha.value())) : 0;
            }
            if (next == null) {
                maxScroll = Math.max(0, layout.gridHeight(visibleCount) - layout.contentHeight());
                target = clamp(target, 0, maxScroll);
            }
            placeGrid(scroll, target, animate);
            scrollTarget = scroll = target;
            scrollMotion.snap(target);
            scrollbarHold = 0;
            clearEditing();
            refreshCounts();
        }

        private void beginHeadingTransition() {
            float amount = SidebarMotion.unit(header.value());
            if (previousTitle.label == null || amount >= .5f) {
                SidebarLabel swap = previousTitle;
                previousTitle = title;
                title = swap;
                swap = previousCounts;
                previousCounts = counts;
                counts = swap;
                previousHadCounts = settings == null;
                previousHeadingOpacity = amount;
            } else {
                previousHeadingOpacity *= 1 - amount;
            }
            header.snap(0);
        }

        private void clearEditing() {
            bindingGui = false;
            bindingHudEditor = false;
            bindingModule = null;
            editingBlocks = null;
            islandText = null;
            bindingSetting = null;
            activeSetting = null;
            activeTrack = null;
            activeColorChannel = -1;
        }

        private void focusSearch(boolean selectAll) {
            clearEditing();
            searchFocused = true;
            selectQuery = selectAll && !query.isEmpty();
            refreshSearch();
        }

        private void refreshSearch() {
            if (layout == null) return;
            String value = query.isEmpty() && !searchFocused ? "Search modules   Ctrl+F" : query;
            search.set(value, layout.contentWidth() - 26);
        }

        private void updateQuery(String value) {
            query = value;
            selectQuery = false;
            filter();
            refreshSearch();
            changeView(null, 0);
        }

        boolean keyPressed(KeyEvent event) {
            boolean ctrl = (event.modifiers() & GLFW.GLFW_MOD_CONTROL) != 0;
            int key = event.key();
            if (ctrl && key == GLFW.GLFW_KEY_F) {
                focusSearch(true);
                return true;
            }
            if (!searchFocused || key == GLFW.GLFW_KEY_ESCAPE) return false;
            if (ctrl && key == GLFW.GLFW_KEY_A) selectQuery = !query.isEmpty();
            else if (ctrl && key == GLFW.GLFW_KEY_V) appendQuery(minecraft.keyboardHandler.getClipboard());
            else if (ctrl && (key == GLFW.GLFW_KEY_C || key == GLFW.GLFW_KEY_X) && selectQuery) {
                minecraft.keyboardHandler.setClipboard(query);
                if (key == GLFW.GLFW_KEY_X) updateQuery("");
            } else if (key == GLFW.GLFW_KEY_BACKSPACE && !query.isEmpty()) {
                updateQuery(selectQuery ? "" : query.substring(0, query.offsetByCodePoints(query.length(), -1)));
            } else if (key == GLFW.GLFW_KEY_DELETE && selectQuery) updateQuery("");
            else if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER || key == GLFW.GLFW_KEY_TAB) {
                searchFocused = selectQuery = false;
                refreshSearch();
            }
            return true;
        }

        boolean charTyped(int codepoint) {
            if (!searchFocused) return false;
            if (!Character.isISOControl(codepoint)) appendQuery(Character.toString(codepoint));
            return true;
        }

        private void appendQuery(String text) {
            StringBuilder result = new StringBuilder(selectQuery ? "" : query);
            for (int i = 0; i < text.length() && result.length() < MAX_QUERY;) {
                int codepoint = text.codePointAt(i);
                i += Character.charCount(codepoint);
                if (!Character.isISOControl(codepoint) && result.length() + Character.charCount(codepoint) <= MAX_QUERY)
                    result.appendCodePoint(codepoint);
            }
            String value = result.toString();
            if (!query.equals(value)) updateQuery(value);
        }

        private final class SidebarLabel {
            final boolean bold;
            String value;
            int width, revision = -1;
            ClientFonts.RetainedLabel label;

            SidebarLabel(boolean bold) { this.bold = bold; }

            void set(String text, int limit) {
                if (text.equals(value) && limit == width && revision == fontRevision) return;
                value = text;
                width = limit;
                revision = fontRevision;
                label = ClientFonts.retain(ClientFonts.fit(text, limit, bold), bold);
            }

            void draw(GuiGraphics g, int x, int y, int color, ScreenRectangle clip) {
                if (label == null) return;
                float tx = x, ty = y;
                if (snapLabels) {
                    var pose = g.pose();
                    tx = snapCoordinate(tx, pose.m20(), pose.m00(), pixelScaleX);
                    ty = snapCoordinate(ty, pose.m21(), pose.m11(), pixelScaleY);
                }
                label.draw(g, tx, ty, fade(GlassStyle.readableText(color)), clip);
            }

            int drawnWidth() { return label == null ? 0 : (int) Math.ceil(label.width()); }
        }

        private final class Card {
            final Module module;
            final Category category;
            final String name, description, searchName;
            final SidebarLabel title = new SidebarLabel(true), detail = new SidebarLabel(false);
            ClientFonts.RetainedGlyph gear;
            final Animation hover = new Animation(), gearHover = new Animation();
            final Animation x = new Animation(), y = new Animation(), alpha = new Animation();
            final Animation toggle, settingsAlpha = new Animation();
            int slot = -1, nextSlot, settingsHeight;
            float targetX, targetY, settingsScroll, renderedSlide;
            double delay;
            boolean entering;

            Card(Module module, String name, String description) {
                this.module = module;
                toggle = new Animation(module != null && module.enabled() ? 1 : 0);
                category = module == null ? Category.CLIENT : module.category();
                this.name = name;
                this.description = description;
                searchName = name.toLowerCase(Locale.ROOT);
            }
        }
    }

    private final class Panel {
        final Category category;
        PanelState state;
        float x, y, targetX, targetY, scroll, scrollTarget, height = HEADER;
        int width, content, viewportWidth, viewportHeight;
        boolean initialized;
        float reveal;
        final Animation revealMotion = new Animation(), hoverMotion = new Animation();
        final Animation heightMotion = new Animation(HEADER), xMotion = new Animation(), yMotion = new Animation(), scrollMotion = new Animation();
        Panel(Category category) { this.category = category; state = config.panel(category); }
        void layout(PanelLayout layout, float autoY, int content, int screenWidth, int screenHeight) {
            int width = layout.width();
            this.width = width; this.content = content;
            viewportWidth = screenWidth; viewportHeight = screenHeight;
            float wantedHeight = state.open() ? Math.min(HEADER + content + 9, (state.automatic() ? layout.cellHeight() : screenHeight - 8)) : HEADER;
            height = motion(heightMotion, Math.max(HEADER, wantedHeight));
            // A shrinking viewport must constrain the current frame, not just the animation target.
            if (state.automatic()) height = Math.min(height, layout.cellHeight());
            if (draggedPanel != this) {
                targetX = state.automatic() ? layout.x(category.ordinal()) : 4 + (float)state.x() * Math.max(0, screenWidth - width - 8);
                targetY = state.automatic() ? autoY : 4 + (float)state.y() * Math.max(0, screenHeight - HEADER - 8);
            }
            targetX = clamp(targetX, 4, Math.max(4, screenWidth - width - 4));
            targetY = clamp(targetY, 4, Math.max(4, screenHeight - drawHeight() - 4));
            if (!initialized) { xMotion.snap(targetX); yMotion.snap(targetY); x = targetX; y = targetY; initialized = true; }
            x = clamp(draggedPanel == this ? xMotion.spring(targetX, dt * theme.animationSpeed.get(), UiTokens.DRAG_FREQUENCY, 1) : motion(xMotion, targetX), 4, Math.max(4, screenWidth - width - 4));
            y = clamp(draggedPanel == this ? yMotion.spring(targetY, dt * theme.animationSpeed.get(), UiTokens.DRAG_FREQUENCY, 1) : motion(yMotion, targetY), 4, Math.max(4, screenHeight - drawHeight() - 4));
            scrollTarget = clamp(scrollTarget, 0, maxScroll());
            scroll = theme.animations.get() ? scrollMotion.spring(scrollTarget, dt * theme.animationSpeed.get(), UiTokens.SCROLL_FREQUENCY, 1) : scrollTarget;
            if (!theme.animations.get()) scrollMotion.snap(scrollTarget);
            scroll = clamp(scroll, 0, maxScroll());
        }
        void setOpen(boolean open) {
            state = new PanelState(state.x(), state.y(), open, state.automatic());
            config.panel(category, state);
        }
        void drag(float x, float y) { targetX = x; targetY = y; }
        void persistPosition() {
            state = new PanelState((targetX - 4) / Math.max(1, viewportWidth - width - 8),
                (targetY - 4) / Math.max(1, viewportHeight - HEADER - 8), state.open());
            config.panel(category, state);
        }
        float maxScroll() { return Math.max(0, content - (drawHeight() - HEADER - 9)); }
        int drawX() { return Math.round(x); }
        int drawY() { return Math.round(y + motionSlide * (1 - reveal)); }
        int drawHeight() { return Math.round(height); }
        boolean contains(float px, float py) {
            int x = drawX(), y = drawY(), h = drawHeight();
            if (!inside(px, py, x, y, width, h)) return false;
            float r = Math.min(theme.radius.get().floatValue(), Math.min(width, h) / 2f);
            float qx = Math.max(Math.abs(px - x - width / 2f) - width / 2f + r, 0);
            float qy = Math.max(Math.abs(py - y - h / 2f) - h / 2f + r, 0);
            return qx * qx + qy * qy <= r * r;
        }
    }
    private static final class Visual {
        boolean expanded;
        float expansion, toggle, reveal;
        final Animation expandMotion = new Animation(), toggleMotion = new Animation(), hoverMotion = new Animation();
        final Animation revealMotion = new Animation(), bindMotion = new Animation(), bindHover = new Animation();
    }
    private static final class ControlVisual {
        boolean expanded;
        final AnimatedColor colorMotion;
        double displayedLabel;
        String labelText;
        final Animation expansion = new Animation(), hover = new Animation(), toggle, group, label;
        final Animation[] fills = {new Animation(), new Animation(), new Animation(), new Animation(), new Animation()};
        final Animation[] options, optionHover, rankedHover;
        final String[] optionLabels;
        ControlVisual(Setting<?> setting) {
            int initialColor = setting instanceof ColorSetting c ? c.get()
                : setting instanceof GradientSetting gradient ? gradient.get().getFirst().color()
                : setting instanceof BlockListSetting blocks && !blocks.get().isEmpty() ? blocks.get().values().iterator().next() : 0xffffffff;
            colorMotion = new AnimatedColor(initialColor);
            toggle = new Animation(setting instanceof BooleanSetting b && b.get() ? 1 : 0);
            group = new Animation(setting instanceof GroupSetting g && g.get() ? 1 : 0);
            label = new Animation(setting instanceof NumberSetting n ? n.get() : 0);
            int count = setting instanceof ModeSetting m ? m.options().size() : setting instanceof MultiSelectSetting m ? m.options().size() : 0;
            options = new Animation[count];
            optionHover = new Animation[count];
            optionLabels = new String[count * 2];
            rankedHover = setting instanceof com.scrimmy.client.module.basefinding.ChunkFinderV2.RankedSetting
                    ? new Animation[]{new Animation(), new Animation(), new Animation(), new Animation(), new Animation()} : null;
            for (int i = 0; i < count; i++) {
                boolean selected = setting instanceof ModeSetting mode ? mode.options().get(i).equals(mode.get())
                    : setting instanceof MultiSelectSetting multi && multi.get().contains(multi.options().get(i));
                options[i] = new Animation(selected ? 1 : 0);
                optionHover[i] = new Animation();
                String option = setting instanceof ModeSetting mode ? mode.options().get(i) : ((MultiSelectSetting) setting).options().get(i);
                optionLabels[i * 2] = "  " + option;
                optionLabels[i * 2 + 1] = "+ " + option;
            }
        }
    }
}
