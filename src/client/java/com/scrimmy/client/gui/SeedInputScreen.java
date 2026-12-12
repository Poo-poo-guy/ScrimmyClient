package com.scrimmy.client.gui;

import com.scrimmy.client.render.ClientFonts;
import com.scrimmy.client.render.PanelBlur;
import com.scrimmy.client.render.RoundedRenderer;
import com.scrimmy.client.setting.SeedSetting;
import com.scrimmy.client.theme.GlassStyle;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

final class SeedInputScreen extends Screen {
    private final SeedSetting seed;
    private final Screen parent;
    private final PanelBlur blur = new PanelBlur();
    private EditBox input;
    private int panelX, panelY, panelWidth;

    SeedInputScreen(SeedSetting seed, Screen parent) {
        super(Component.literal(seed.label()));
        this.seed = seed;
        this.parent = parent;
    }

    @Override protected void init() {
        String value = input == null ? seed.get() : input.getValue();
        panelWidth = Math.min(420, width - 24);
        panelX = (width - panelWidth) / 2;
        panelY = (height - 94) / 2;
        input = addRenderableWidget(new EditBox(ClientFonts.widgetFont(), panelX + 12, panelY + 28,
                panelWidth - 24, 20, title));
        input.setMaxLength(Math.max(4096, value.length()));
        input.setValue(value);
        addRenderableWidget(new GlassButton(panelX + 12, panelY + 60, 64, 20, "Save", button -> save()));
        addRenderableWidget(new GlassButton(panelX + 84, panelY + 60, 68, 20, "Cancel", button -> onClose()));
        setInitialFocus(input);
    }

    @Override public boolean keyPressed(KeyEvent event) {
        if (input.isFocused() && (event.key() == GLFW.GLFW_KEY_ENTER || event.key() == GLFW.GLFW_KEY_KP_ENTER)) {
            save();
            return true;
        }
        return super.keyPressed(event);
    }

    private void save() {
        seed.set(input.getValue());
        onClose();
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public void removed() { blur.close(); }

    @Override public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        blur.capture(minecraft);
        graphics.fill(0, 0, width, height, GlassStyle.SCRIM);
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        RoundedRenderer.surface(graphics, panelX, panelY, panelWidth, 94,
                GlassStyle.radius(GlassStyle.LARGE), 1, blur.texture());
        ClientFonts.draw(graphics, title.getString(), panelX + 12, panelY + 12, GlassStyle.TEXT);
        super.render(graphics, mouseX, mouseY, delta);
    }
}
