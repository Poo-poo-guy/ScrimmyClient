package com.scrimmy.client.gui;

import com.scrimmy.client.theme.GlassStyle;
import com.scrimmy.client.module.basefinding.SoundFinder;
import com.scrimmy.client.render.PanelBlur;
import com.scrimmy.client.render.RoundedRenderer;
import com.scrimmy.client.render.ClientFonts;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Uses the existing action-setting convention without changing ClickGUI's controls or layout. */
public final class SoundIgnoreScreen extends Screen {
    private final SoundFinder module;
    private final Screen parent;
    private final PanelBlur blur = new PanelBlur();
    private EditBox input;
    public SoundIgnoreScreen(SoundFinder module, Screen parent) {
        super(Component.literal("SoundFinder ignore list")); this.module = module; this.parent = parent;
    }
    @Override public boolean isPauseScreen() { return false; }
    @Override protected void init() {
        String value = input == null ? module.ignoreList() : input.getValue();
        int w = Math.min(620, width - 32), x = (width - w) / 2, y = height / 2;
        input = new EditBox(ClientFonts.widgetFont(), x + 12, y - 10, w - 24, 20, Component.literal("Comma-separated sound prefixes"));
        input.setMaxLength(4096); input.setValue(value); addRenderableWidget(input); setInitialFocus(input);
        addRenderableWidget(new GlassButton(x + 12, y + 30, 80, 20, "Save", b -> {
            module.ignoreList(input.getValue());
            onClose();
        }));
        addRenderableWidget(new GlassButton(x + 100, y + 30, 80, 20, "Cancel", b -> onClose()));
    }
    @Override public void renderBackground(GuiGraphics g, int mx, int my, float delta) {
        blur.capture(minecraft);
        g.fill(0, 0, width, height, GlassStyle.SCRIM);
    }
    @Override public void render(GuiGraphics g, int mx, int my, float delta) {
        int w = Math.min(620, width - 32), x = (width - w) / 2, y = height / 2;
        RoundedRenderer.surface(g, x, y - 64, w, 130, GlassStyle.radius(GlassStyle.LARGE), 1, blur.texture());
        ClientFonts.draw(g, title.getString(), x + 12, y - 50, GlassStyle.TEXT);
        ClientFonts.draw(g, "Comma-separated prefixes; empty list captures all sounds.", x + 12, y - 32, GlassStyle.MUTED);
        super.render(g, mx, my, delta);
    }
    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public void removed() { blur.close(); }
}
