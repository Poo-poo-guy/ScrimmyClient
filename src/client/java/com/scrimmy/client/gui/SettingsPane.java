package com.scrimmy.client.gui;

import com.scrimmy.client.animation.*;
import com.scrimmy.client.config.ConfigStore;
import com.scrimmy.client.module.Module;
import com.scrimmy.client.module.ModuleManager;
import com.scrimmy.client.module.client.PacketLab;
import com.scrimmy.client.module.visual.CustomSky;
import com.scrimmy.client.module.visual.HitParticles;
import com.scrimmy.client.module.visual.Island;
import com.scrimmy.client.render.ClientFonts;
import com.scrimmy.client.render.RoundedRenderer;
import com.scrimmy.client.setting.*;
import com.scrimmy.client.theme.GlassStyle;
import com.scrimmy.client.theme.Theme;
import com.scrimmy.client.theme.ThemeAccent;
import com.scrimmy.client.theme.UiTokens;
import com.scrimmy.client.util.GuiTransform;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import org.lwjgl.glfw.GLFW;
import java.awt.Color;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** The settings of one module, or of ScrimmyClient+ when the module is null. */
final class SettingsPane {
    // Settings use the same slim rows as the module list.
    private static final int SETTING = 20, STACKED = 30, SEGMENTED = 32, SLIDER = 26, OPTION = 16, PICKER = 66, FOOTER = 20;
    private static final int SWATCH_Y = 52;
    private static final int TEXT = GuiDraw.TEXT, MUTED = GuiDraw.MUTED;
    private static final ThemeAccent.Preset[] COLOR_SWATCHES = ThemeAccent.Preset.values();
    private final GuiDraw d;
    private final Theme theme;
    private final ModuleManager modules;
    private final ConfigStore config;
    private final Screen screen;
    private final Minecraft minecraft = Minecraft.getInstance();
    private final Island island;
    private final CustomSky customSky;
    private final PacketLab packetLab;
    private final Map<Setting<?>, ControlVisual> controls = new IdentityHashMap<>();
    private final Map<GradientSetting, Integer> gradientSelection = new IdentityHashMap<>();
    private final Map<BlockListSetting, String> blockSelection = new IdentityHashMap<>();
    private final List<Setting<?>> appearanceSettings = new ArrayList<>();
    private final ActionSetting editHudKey = new ActionSetting("editHudKey", "Edit HUD key", this::bindHudEditor);
    private final Animation footerHover = new Animation(), resetHover = new Animation();
    private final float[] hsb = new float[3];
    private Module module;
    private int width = 200, activeColorChannel = -1;
    private BlockListSetting editingBlocks;
    private com.scrimmy.client.island.IslandTextSetting islandText;
    private KeybindSetting bindingSetting;
    private String islandInput = "", blockInput = "", blockStatus = "Enter ID to add; click x to remove";
    private boolean gradientPosition, bindingModule, bindingGui, bindingHudEditor;
    private Setting<?> activeSetting;
    private GuiTransform.Track activeTrack;
    String tooltip;

    SettingsPane(GuiDraw d, ModuleManager modules, ConfigStore config, Screen screen, Runnable editHud) {
        this.d = d; this.theme = d.theme; this.modules = modules; this.config = config; this.screen = screen;
        island = modules.find(Island.class);
        customSky = modules.find(CustomSky.class);
        packetLab = modules.find(PacketLab.class);
        appearanceSettings.add(new ActionSetting("editHud", "Edit HUD", editHud));
        appearanceSettings.add(editHudKey);
        appearanceSettings.addAll(theme.settings());
    }

    void show(Module next) {
        if (module != next) clearEditing();
        module = next;
        for (Setting<?> setting : entries()) control(setting);
    }
    private List<Setting<?>> entries() { return module == null ? appearanceSettings : module.settings(); }
    private ControlVisual control(Setting<?> setting) { return controls.computeIfAbsent(setting, ControlVisual::new); }
    private void bindHudEditor() { bindingHudEditor = true; bindingGui = false; bindingModule = false; }

    void clearEditing() {
        bindingModule = bindingGui = bindingHudEditor = false;
        editingBlocks = null; islandText = null; bindingSetting = null;
        release();
    }
    void release() { activeSetting = null; activeTrack = null; activeColorChannel = -1; }

    /** Advances every control and returns the height of the whole list at this width. */
    int layout(int width) {
        this.width = width;
        int total = FOOTER * (module == null ? 2 : 1);
        for (Setting<?> setting : entries()) { control(setting); animateSetting(setting); }
        for (Setting<?> setting : entries()) total += settingHeight(setting);
        return total;
    }

    void render(GuiGraphics g, int x, int y, int w, float mx, float my, int top, int bottom) {
        tooltip = null;
        for (Setting<?> setting : entries()) {
            int height = settingHeight(setting);
            if (y + height > top && y < bottom) renderSetting(g, setting, x, y, w, mx, my);
            y += height;
        }
        if (module == null) {
            footer(g, footerHover, bindingGui ? "Press a key..." : "GUI key: " + keyName(config.guiKey()), bindingGui, x, y, w, mx, my);
            footer(g, resetHover, "Reset to defaults", false, x, y + FOOTER, w, mx, my);
        } else {
            footer(g, footerHover, bindingModule ? "Press a key (Esc clears)" : module.keybindLabel() + ": " + keyName(module.keybind()), bindingModule, x, y, w, mx, my);
        }
    }
    private void footer(GuiGraphics g, Animation hover, String label, boolean active, int x, int y, int w, float mx, float my) {
        highlight(g, d.hover(hover, d.hovered(g, mx, my, x, y, w, FOOTER)), x, y, w, FOOTER);
        d.fit(g, label, x + 5, y + 6, w - 10, active ? d.accent : MUTED);
    }
    private void highlight(GuiGraphics g, float hover, int x, int y, int w, int h) {
        d.rounded(g, x, y + 1, w, h - 2, d.corner(5), GlassStyle.alpha(GlassStyle.ROW_HOVER, Math.abs(hover)));
    }

    void click(int x, int y, int w, float mx, float my, int button) {
        editingBlocks = null;
        if (button != 0) return;
        for (Setting<?> setting : entries()) {
            int height = settingHeight(setting);
            if (GuiDraw.inside(mx, my, x, y, w, height)) {
                settingClick(setting, x, y, w, mx, my, button);
                return;
            }
            y += height;
        }
        if (my >= y && my < y + FOOTER) {
            if (module == null) { bindingGui = true; bindingHudEditor = false; }
            else bindingModule = true;
        } else if (module == null && my >= y + FOOTER && my < y + 2 * FOOTER) config.reset();
    }

    boolean dragging() { return activeSetting != null; }
    void drag(double screenX) {
        if (activeSetting instanceof NumberSetting number) updateNumber(number, screenX);
        else if (activeSetting instanceof GradientSetting gradient && gradientPosition) updateGradientPosition(gradient, screenX);
        else if (activeSetting != null) updateColor(activeSetting, screenX);
    }

    /** True when the key belonged to a binding or text field in this pane. */
    boolean keyPressed(KeyEvent event) {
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
        if (bindingModule) {
            module.keybind(event.key() == GLFW.GLFW_KEY_ESCAPE ? -1 : event.key());
            bindingModule = false; return true;
        }
        if (bindingGui) {
            if (event.key() != GLFW.GLFW_KEY_ESCAPE) config.guiKey(event.key());
            bindingGui = false; return true;
        }
        return false;
    }

    boolean charTyped(CharacterEvent event) {
        if (islandText != null) { if (event.codepoint() >= 32 && event.codepoint() < 127 && islandInput.length() < 80) islandInput += (char)event.codepoint(); return true; }
        if (editingBlocks == null) return bindingModule || bindingGui || bindingHudEditor || bindingSetting != null;
        int code = event.codepoint();
        if (code < 128 && blockInput.length() < 160 && "abcdefghijklmnopqrstuvwxyz0123456789_:./-".indexOf(code) >= 0) blockInput += (char)code;
        return true;
    }

    private void animateSetting(Setting<?> setting) {
        ControlVisual v = controls.get(setting);
        if (setting instanceof GroupSetting group) d.motion(v.group, group.get() ? 1 : 0);
        d.motion(v.expansion, v.expanded ? 1 : 0);
        if (setting instanceof BooleanSetting bool) d.motion(v.toggle, bool.get() ? 1 : 0);
        if (setting instanceof NumberSetting number) d.motion(v.label, number.get());
        if (setting instanceof ModeSetting choice) d.motion(v.slide, choice.options().indexOf(choice.get()));
        if (setting instanceof ModeSetting mode)
            for (int i = 0; i < v.options.length; i++) d.motion(v.options[i], mode.options().get(i).equals(mode.get()) ? 1 : 0);
        else if (setting instanceof MultiSelectSetting multi)
            for (int i = 0; i < v.options.length; i++) d.motion(v.options[i], multi.get().contains(multi.options().get(i)) ? 1 : 0);
    }
    private boolean segmented(ModeSetting mode, int w) {
        int count = mode.options().size();
        if (count < 2 || count > 3) return false;
        for (String option : mode.options()) if (ClientFonts.width(option) > (w - 10) / count - 6) return false;
        return true;
    }

    private void renderSetting(GuiGraphics g, Setting<?> setting, int x, int y, int w, float mx, float my) {
        int h = settingHeight(setting);
        if (h <= 0) return;
        g.enableScissor(x, y, x + w, y + h);
        var clip = g.scissorStack.peek();
        if (clip != null && (clip.width() <= 0 || clip.height() <= 0)) { g.disableScissor(); return; }
        boolean hovered = d.hovered(g, mx, my, x, y, w, h);
        ControlVisual visual = controls.get(setting);
        float hover = d.hover(visual.hover, d.hovered(g, mx, my, x, y, w, SETTING));
        if (hovered) tooltip = setting.tooltip();
        // A segmented control or slider sits inside its row, so the highlight has to wrap all of it.
        boolean whole = setting instanceof NumberSetting || setting instanceof ModeSetting choice && segmented(choice, w);
        highlight(g, hover, x, y, w, whole ? h : Math.min(h, headHeight(setting, w)));
        if (setting instanceof com.scrimmy.client.module.basefinding.ChunkFinderV2.RankedSetting ranks) {
            var rows = ranks.module.visible();
            d.clipped(g, "Best chunks", x + 5, y + 6, w - 10, TEXT);
            if (rows.isEmpty()) d.clipped(g, "No scores above minimum", x + 5, y + 25, w - 10, MUTED);
            for (int i = 0; i < Math.min(5, rows.size()); i++) {
                var row = rows.get(i); int ry = y + 22 + i * 34;
                float rowHover = d.hover(visual.rankedHover[i], d.hovered(g, mx, my, x + 2, ry, w - 4, 31));
                d.rounded(g, x + 2, ry, w - 4, 31, d.corner(6), GlassStyle.row(rowHover));
                d.clipped(g, row.x() + ", " + row.z() + "  " + Math.round(row.score()) + "/100", x + 6, ry + 3, w - 12, TEXT);
                d.clipped(g, "Send to DrillTrail", x + 6, ry + 17, w - 12, MUTED);
            }
        } else if (setting == theme.accent) {
            d.fit(g, "Accent color", x + 5, y + 6, w - 26, TEXT);
            swatch(g, x + w - 17, y + 5, theme.accent.get() | 0xff000000);
        } else if (setting instanceof GroupSetting group) {
            d.fit(g, group.label(), x + 5, y + 6, w - 22, GuiDraw.blend(MUTED, d.accent, visual.group.value()));
            d.chevron(g, x + w - 9, y + 10, Math.clamp(visual.group.value(), 0, 1), d.fade(0x90ffffff));
        } else if (setting instanceof SeedSetting seed) {
            d.clipped(g, seed.label(), x + 5, y + 4, w - 10, TEXT);
            d.clipped(g, seed.get().isEmpty() ? "Click to enter seed" : seed.get(), x + 5, y + 17, w - 10, d.accent);
        } else if (setting instanceof ActionSetting action) {
            boolean binding = action == editHudKey && bindingHudEditor;
            String label = packetLab == null ? action.label() : packetLab.actionLabel(action);
            if (action == editHudKey) label = binding ? "Press a key (Esc clears)" : label + ": " + keyName(config.hudEditorKey());
            boolean accented = binding || action.key().equals(com.scrimmy.client.seedlab.SeedLab.OPEN_FOLDER_ACTION);
            d.fit(g, label, x + 5, y + 6, w - 18, accented ? d.accent : TEXT);
            // A sideways chevron marks a row that does something rather than holds a value.
            g.pose().pushMatrix();
            g.pose().translate(x + w - 9, y + 10);
            g.pose().rotate((float) -Math.PI / 2);
            d.chevron(g, 0, 0, 0, d.fade(0x70ffffff));
            g.pose().popMatrix();
            if (hovered && action.key().endsWith("Preset")) {
                HitParticles hit = modules.find(HitParticles.class);
                if (hit != null) tooltip = hit.presetStatus();
            }
        } else if (setting instanceof BooleanSetting) {
            d.fit(g, setting.label(), x + 5, y + 6, w - 34, TEXT);
            d.toggle(g, x + w - 25, y + 4, visual.toggle.value());
        } else if (setting instanceof ModeSetting mode && segmented(mode, w)) {
            d.fit(g, setting.label(), x + 5, y + 4, w - 10, TEXT);
            int count = mode.options().size(), part = (w - 10) / count;
            d.rounded(g, x + 4, y + 15, part * count + 2, 15, d.corner(5), GlassStyle.TRACK);
            // One pill slides between the options, so a quick re-pick never cross-fades two fills.
            float at = Math.clamp(visual.slide.value(), 0, count - 1);
            d.smooth(g, x + 5 + at * part, y + 16, part, 13, d.corner(4), d.accent);
            for (int i = 0; i < count; i++) {
                float covered = Math.clamp(1 - Math.abs(at - i), 0, 1);
                String option = mode.options().get(i);
                d.ink(g, option, x + 5 + i * part + (part - ClientFonts.width(option)) / 2, y + 19,
                        GuiDraw.blend(MUTED, 0xff0b0e13, covered));
            }
        } else if (setting instanceof ModeSetting mode) {
            choiceHeader(g, visual, mode.label(), mode.get(), x, y, w);
            int sy = y + headHeight(mode, w);
            if (visual.expansion.value() > .001f) for (int i = 0; i < mode.options().size(); i++) {
                option(g, visual, i, mode.get().equals(mode.options().get(i)), x, sy, w, mx, my);
                sy += OPTION;
            }
        } else if (setting instanceof MultiSelectSetting multi) {
            choiceHeader(g, visual, multi.label(), multi.get().size() + " on", x, y, w);
            int sy = y + headHeight(multi, w);
            if (visual.expansion.value() > .001f) for (int i = 0; i < multi.options().size(); i++) {
                option(g, visual, i, multi.get().contains(multi.options().get(i)), x, sy, w, mx, my);
                sy += OPTION;
            }
        } else if (setting instanceof BlockListSetting blocks) {
            choiceHeader(g, visual, blocks.label(), Integer.toString(blocks.get().size()), x, y, w);
            int sy = y + SETTING;
            d.rounded(g, x + 2, sy + 1, w - 4, 16, d.corner(5), GlassStyle.ROW_HOVER);
            d.clipped(g, editingBlocks == blocks ? blockInput + "_" : "+ registry ID (Enter)", x + 5, sy + 5, w - 10, d.accent);
            if (hovered) tooltip = blockStatus;
            sy += 20;
            for (var entry : blocks.get().entrySet()) {
                d.rounded(g, x + 4, sy + 3, 9, 9, 2, entry.getValue());
                d.clipped(g, entry.getKey(), x + 17, sy + 4, w - 32, entry.getKey().equals(selectedBlock(blocks)) ? d.accent : TEXT);
                d.text(g, "x", x + w - 11, sy + 4, MUTED);
                sy += OPTION;
            }
            if (!blocks.get().isEmpty()) {
                d.clipped(g, "Selected block", x + 5, sy + 4, w - 10, MUTED);
                renderPicker(g, blocks.get().get(selectedBlock(blocks)), blocks, x, sy + OPTION, w);
            }
        } else if (setting instanceof com.scrimmy.client.island.IslandTextSetting text) {
            d.clipped(g, text.label(), x+5,y+4,w-10,TEXT);
            d.clipped(g, islandText == text ? islandInput + "_" : text.get(), x+5,y+17,w-10,d.accent);
        } else if (setting instanceof KeybindSetting key) {
            d.fit(g, bindingSetting == key ? "Press a key (Esc clears)" : key.label() + ": " + keyName(key.get()), x+5,y+6,w-10,TEXT);
        } else if (setting instanceof NumberSetting number) {
            String value = numberLabel(number);
            int valueWidth = ClientFonts.width(value);
            d.fit(g, setting.label(), x + 5, y + 5, w - valueWidth - 14, TEXT);
            d.text(g, value, x + w - valueWidth - 5, y + 5, MUTED);
            slider(g, x + 6, y + 18, w - 12, (number.get() - number.min()) / (number.max() - number.min()), setting);
        } else if (setting instanceof ColorSetting color) {
            d.fit(g, color.label(), x + 5, y + 6, w - 26, TEXT);
            swatch(g, x + w - 17, y + 5, color.get());
            if (visual.expansion.value() > .001f) renderPicker(g, color.get(), setting, x, y + SETTING, w);
        } else if (setting instanceof GradientSetting gradient) {
            d.fit(g, gradient.label(), x + 5, y + 6, w - 46, TEXT);
            RoundedRenderer.gradient(g, x + w - 35, y + 6, 30, 8, GlassStyle.radius(GlassStyle.SMALL), gradient.get(), d.opacity);
            if (visual.expansion.value() > .001f) {
                RoundedRenderer.gradient(g, x + 5, y + 20, w - 10, 8, GlassStyle.radius(GlassStyle.SMALL), gradient.get(), d.opacity);
                int sw = Math.max(3, (w - 40) / gradient.get().size());
                int selected = selectedStop(gradient);
                for (int i = 0; i < gradient.get().size(); i++) {
                    int sx = x + 5 + i * sw;
                    d.rounded(g, sx, y + 32, sw - 1, 11, GlassStyle.radius(GlassStyle.SMALL), gradient.get().get(i).color());
                    if (selected == i) RoundedRenderer.outline(g, sx, y + 32, sw - 1, 11, GlassStyle.radius(GlassStyle.SMALL), d.fade(d.accent));
                }
                d.text(g, "+", x + w - 27, y + 34, TEXT); d.text(g, "-", x + w - 12, y + 34, TEXT);
                d.clipped(g, "Stop position", x + 5, y + 48, w - 10, MUTED);
                slider(g, x + 6, y + 60, w - 12, gradient.get().get(selected).position(), gradient, 4);
                renderPicker(g, gradient.get().get(selected).color(), setting, x, y + 68, w);
            }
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
    private void swatch(GuiGraphics g, int x, int y, int color) {
        d.rounded(g, x, y, 12, 10, GlassStyle.radius(GlassStyle.SMALL), GlassStyle.TRACK);
        d.rounded(g, x, y, 12, 10, GlassStyle.radius(GlassStyle.SMALL), color);
    }
    /** A choice whose name and value cannot share a line puts the value underneath. */
    private int choiceHeight(String label, String value, int w) {
        return ClientFonts.width(label) + ClientFonts.width(value) + 24 > w ? STACKED : SETTING;
    }
    private int headHeight(Setting<?> setting, int w) {
        if (setting instanceof ModeSetting mode) return choiceHeight(mode.label(), mode.get(), w);
        if (setting instanceof MultiSelectSetting multi) return choiceHeight(multi.label(), multi.get().size() + " on", w);
        return SETTING;
    }
    private void choiceHeader(GuiGraphics g, ControlVisual visual, String label, String value, int x, int y, int w) {
        if (choiceHeight(label, value, w) == STACKED) {
            d.fit(g, label, x + 5, y + 5, w - 22, TEXT);
            d.clipped(g, value, x + 5, y + 17, w - 22, d.accent);
        } else {
            int valueWidth = ClientFonts.width(value);
            d.clipped(g, label, x + 5, y + 6, w - valueWidth - 24, TEXT);
            // One spare pixel so rounding cannot shave the last letter.
            d.clipped(g, value, x + w - 17 - valueWidth, y + 6, valueWidth + 1, d.accent);
        }
        d.chevron(g, x + w - 9, y + 10, Math.clamp(visual.expansion.value(), 0, 1), d.fade(0x90ffffff));
    }
    private void option(GuiGraphics g, ControlVisual visual, int index, boolean selected, int x, int y, int w,
                        float mx, float my) {
        float state = visual.options[index].value();
        float hover = d.hover(visual.optionHover[index], d.hovered(g, mx, my, x + 2, y + 1, w - 4, OPTION - 2));
        int row = GlassStyle.row(hover);
        int fill = GuiDraw.blend(row, GlassStyle.selected(row, d.accent), .45f * state);
        d.rounded(g, x + 2, y + 1, w - 4, OPTION - 2, d.corner(5), fill);
        d.clipped(g, visual.optionLabels[index * 2 + (selected ? 1 : 0)], x + 5, y + 4, w - 10,
                GuiDraw.blend(MUTED, d.accent, state));
    }

    /** Four channel sliders and the presets, drawn under whichever row opened them. */
    private void renderPicker(GuiGraphics g, int color, Setting<?> setting, int x, int y, int w) {
        ControlVisual visual = controls.get(setting);
        color = visual.colorMotion.update(color, d.dt * theme.animationSpeed.get(), UiTokens.STATE_FREQUENCY, 1);
        Color.RGBtoHSB((color >> 16) & 255, (color >> 8) & 255, color & 255, hsb);
        for (int channel = 0; channel < 4; channel++) {
            d.text(g, channel == 0 ? "H" : channel == 1 ? "S" : channel == 2 ? "B" : "A", x + 5, y + 2 + channel * 12, MUTED);
            slider(g, x + 16, y + 4 + channel * 12, w - 22, channel < 3 ? hsb[channel] : (color >>> 24) / 255.0, setting, channel);
        }
        int swatchWidth = Math.max(5, (w - 16) / 4);
        for (int i = 0; i < COLOR_SWATCHES.length; i++)
            d.rounded(g, x + 5 + i * (swatchWidth + 2), y + SWATCH_Y, swatchWidth, 9, GlassStyle.radius(GlassStyle.SMALL), COLOR_SWATCHES[i].color);
    }

    private void slider(GuiGraphics g, int x, int y, int w, double fraction, Setting<?> key) {
        slider(g, x, y, w, fraction, key, 0);
    }
    private void slider(GuiGraphics g, int x, int y, int w, double fraction, Setting<?> key, int channel) {
        if (w < 1) return;
        d.rounded(g, x, y, w, 3, 1, GlassStyle.TRACK);
        float target = (float)Math.max(0, Math.min(1, fraction));
        float value = d.motion(controls.get(key).fills[channel], target);
        d.smooth(g, x, y, Math.max(1, w * value), 3, 1, d.accent);
        d.smooth(g, x + w * value - 3, y - 2, 6, 7, 3, GlassStyle.KNOB);
    }

    private void settingClick(Setting<?> setting, int x, int y, int w, float mx, float my, int button) {
        if (button != 0) return;
        if (setting == theme.accent) {
            minecraft.setScreen(new ThemeColorScreen(screen, theme, config));
        } else if (setting instanceof com.scrimmy.client.module.basefinding.ChunkFinderV2.RankedSetting ranks) {
            int row = (int)(my - y - 22) / 34;
            var rows = ranks.module.visible();
            if (my >= y + 22 && row >= 0 && row < Math.min(5, rows.size())) ranks.module.sendToDrillTrail(rows.get(row));
        }
        else if (setting instanceof GroupSetting group) group.toggle();
        else if (setting instanceof SeedSetting seed) minecraft.setScreen(new SeedInputScreen(seed, screen));
        else if (setting instanceof ActionSetting action) action.run();
        else if (setting instanceof com.scrimmy.client.island.IslandTextSetting text) { islandText = text; islandInput = text.get(); }
        else if (setting instanceof KeybindSetting key) { bindingSetting = key; }
        else if (setting instanceof BooleanSetting bool) bool.toggle();
        else if (setting instanceof ModeSetting mode) {
            int head = headHeight(mode, w), row = (int)(my - y - head) / OPTION;
            if (segmented(mode, w)) {
                int part = (w - 10) / mode.options().size(), index = (int) (mx - x - 5) / part;
                if (my >= y + 14 && index >= 0 && index < mode.options().size()) mode.set(mode.options().get(index));
            } else if (my < y + head) controls.get(setting).expanded = !controls.get(setting).expanded;
            else if (row >= 0 && row < mode.options().size()) { mode.set(mode.options().get(row)); controls.get(setting).expanded = false; }
        } else if (setting instanceof MultiSelectSetting multi) {
            int head = headHeight(multi, w), row = (int)(my - y - head) / OPTION;
            if (my < y + head) controls.get(setting).expanded = !controls.get(setting).expanded;
            else if (row >= 0 && row < multi.options().size()) multi.toggle(multi.options().get(row));
        } else if (setting instanceof BlockListSetting blocks) {
            float local = my - y;
            if (local < SETTING) { controls.get(setting).expanded = !controls.get(setting).expanded; editingBlocks = null; }
            else if (local < SETTING + 20) { editingBlocks = blocks; blockInput = ""; bindingModule = false; bindingGui = false; }
            else {
                int row = (int)(local - SETTING - 20) / OPTION;
                if (row < blocks.get().size()) {
                    String id = new ArrayList<>(blocks.get().keySet()).get(row);
                    if (mx >= x + w - 16) { blocks.remove(id); activeSetting = null; }
                    else blockSelection.put(blocks, id);
                } else if (!blocks.get().isEmpty()) colorClick(blocks, x, y + SETTING + 20 + blocks.get().size() * OPTION + OPTION, w, mx, my);
            }
        } else if (setting instanceof NumberSetting number) {
            activeSetting = setting;
            activeTrack = d.track(x + 6, w - 12);
            updateNumber(number, mx * d.transform.scale());
        } else if (setting instanceof ColorSetting) {
            if (my < y + SETTING) controls.get(setting).expanded = !controls.get(setting).expanded;
            else colorClick(setting, x, y + SETTING, w, mx, my);
        } else if (setting instanceof GradientSetting gradient) {
            float localY = my - y;
            if (localY < SETTING) controls.get(setting).expanded = !controls.get(setting).expanded;
            else if (localY >= 30 && localY < 46) {
                if (mx >= x + w - 31) {
                    if (mx < x + w - 16) gradient.insert(); else gradient.remove(selectedStop(gradient));
                } else {
                    int sw = Math.max(3, (w - 40) / gradient.get().size());
                    gradientSelection.put(gradient, Math.max(0, Math.min(gradient.get().size() - 1, (int)(mx - x - 5) / sw)));
                }
            } else if (localY >= 54 && localY < 68) {
                activeSetting = setting; gradientPosition = true;
                activeTrack = d.track(x + 6, w - 12);
                updateGradientPosition(gradient, mx * d.transform.scale());
            } else if (localY >= 68) colorClick(setting, x, y + 68, w, mx, my);
        }
    }
    /** y is the top of the picker drawn by renderPicker. */
    private void colorClick(Setting<?> setting, int x, int y, int w, float mx, float my) {
        float localY = my - y;
        if (localY >= SWATCH_Y && localY < SWATCH_Y + 10) {
            int swatchWidth = Math.max(5, (w - 16) / 4);
            int index = (int)(mx - x - 5) / (swatchWidth + 2);
            if (mx >= x + 5 && index >= 0 && index < COLOR_SWATCHES.length) setColor(setting, COLOR_SWATCHES[index].color);
        } else if (localY >= 0 && localY < 48) {
            activeSetting = setting; gradientPosition = false;
            activeTrack = d.track(x + 16, w - 22);
            activeColorChannel = Math.max(0, Math.min(3, (int)(localY / 12)));
            updateColor(setting, mx * d.transform.scale());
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
    private int settingHeight(Setting<?> setting) {
        if (island != null && !island.settingVisible(setting)) return 0;
        if (customSky != null && !customSky.aurora.settingVisible(setting)) return 0;
        int height = SETTING;
        if (setting instanceof ModeSetting mode && segmented(mode, width)) height = SEGMENTED;
        else if (setting instanceof NumberSetting) height = SLIDER;
        else if (setting instanceof SeedSetting || setting instanceof com.scrimmy.client.island.IslandTextSetting) height = STACKED;
        else height = headHeight(setting, width);
        if (setting instanceof com.scrimmy.client.module.basefinding.ChunkFinderV2.RankedSetting ranks)
            height = 22 + Math.max(1, Math.min(5, ranks.module.visible().size())) * 34;
        float expansion = Math.clamp(controls.get(setting).expansion.value(), 0, 1);
        if (setting instanceof ColorSetting && setting != theme.accent) height += Math.round(PICKER * expansion);
        else if (setting instanceof BlockListSetting blocks) height += Math.round((20 + blocks.get().size() * OPTION + (blocks.get().isEmpty() ? 0 : OPTION + PICKER)) * expansion);
        else if (setting instanceof GradientSetting) height += Math.round((48 + PICKER) * expansion);
        else if (setting instanceof ModeSetting mode && !segmented(mode, width)) height += Math.round(mode.options().size() * OPTION * expansion);
        else if (setting instanceof MultiSelectSetting multi) height += Math.round(multi.options().size() * OPTION * expansion);
        if (setting.group() != null) height = Math.round(height * Math.clamp(controls.get(setting.group()).group.value(), 0, 1));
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

    static String keyName(int key) {
        if (key < 0) return "None";
        if (key == GLFW.GLFW_KEY_RIGHT_SHIFT) return "Right Shift";
        if (key == GLFW.GLFW_KEY_LEFT_SHIFT) return "Left Shift";
        if (key == GLFW.GLFW_KEY_ESCAPE) return "Escape";
        String name = GLFW.glfwGetKeyName(key, 0);
        return name == null ? "Key " + key : name.toUpperCase();
    }

    private static final class ControlVisual {
        boolean expanded;
        final AnimatedColor colorMotion;
        double displayedLabel;
        String labelText;
        final Animation expansion = new Animation(), hover = new Animation(), toggle, group, label;
        final Animation slide;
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
            slide = new Animation(setting instanceof ModeSetting m ? m.options().indexOf(m.get()) : 0);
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
