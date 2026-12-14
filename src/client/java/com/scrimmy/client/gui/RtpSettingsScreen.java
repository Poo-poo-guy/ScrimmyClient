package com.scrimmy.client.gui;

import com.scrimmy.client.render.ClientFonts;
import com.scrimmy.client.render.PanelBlur;
import com.scrimmy.client.render.RoundedRenderer;
import com.scrimmy.client.setting.ModeSetting;
import com.scrimmy.client.setting.NumberSetting;
import com.scrimmy.client.theme.GlassStyle;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;

import java.util.List;

/** Advanced controls reached from the RtpMapper module settings. */
public final class RtpSettingsScreen extends Screen {
    private static final int ROW = 22;
    private final List<NumberSetting> numbers;
    private final ModeSetting dotColor;
    private final Screen parent;
    private final PanelBlur blur = new PanelBlur();
    private final EditBox[] fields;
    private final double[] values;
    private String colorChoice, error;
    private int x, y, panelWidth, panelHeight, footer;

    public RtpSettingsScreen(List<NumberSetting> numbers, ModeSetting dotColor, Screen parent) {
        super(ClientFonts.component("RTP settings"));
        this.numbers = numbers;
        this.dotColor = dotColor;
        this.parent = parent;
        fields = new EditBox[numbers.size()];
        values = new double[numbers.size()];
        colorChoice = dotColor.get();
    }

    @Override protected void init() {
        panelWidth = Math.min(350, width - 18);
        panelHeight = 17 + (numbers.size() + 1) * ROW + 37;
        x = (width - panelWidth) / 2;
        y = (height - panelHeight) / 2;
        for (int i = 0; i < fields.length; i++) {
            NumberSetting number = numbers.get(i);
            String draft = fields[i] == null ? display(number.get()) : fields[i].getValue();
            EditBox field = new EditBox(ClientFonts.widgetFont(), x + panelWidth - 107, y + 20 + i * ROW,
                    96, 17, ClientFonts.component(number.label()));
            field.setMaxLength(10);
            field.setFilter(value -> value.chars().allMatch(c -> c == '.' || c >= '0' && c <= '9'));
            field.setValue(draft);
            field.setResponder(value -> error = null);
            field.setTooltip(Tooltip.create(ClientFonts.component(range(number))));
            fields[i] = addRenderableWidget(field);
        }
        addRenderableWidget(new GlassButton(x + panelWidth - 107, y + 20 + fields.length * ROW, 96, 17,
                colorChoice, button -> {
                    var options = dotColor.options();
                    colorChoice = options.get((options.indexOf(colorChoice) + 1) % options.size());
                    button.setMessage(ClientFonts.component(colorChoice));
                }));
        footer = y + panelHeight - 23;
        addRenderableWidget(new GlassButton(x + panelWidth - 127, footer, 52, 16, "Save", button -> save()));
        addRenderableWidget(new GlassButton(x + panelWidth - 69, footer, 58, 16, "Cancel", button -> onClose()));
    }

    private void save() {
        for (int i = 0; i < fields.length; i++) {
            NumberSetting number = numbers.get(i);
            double value;
            try {
                value = Double.parseDouble(fields[i].getValue());
            } catch (NumberFormatException e) {
                value = Double.NaN;
            }
            if (!(value >= number.min() && value <= number.max())) {
                error = range(number);
                setFocused(fields[i]);
                return;
            }
            values[i] = value;
        }
        for (int i = 0; i < numbers.size(); i++) numbers.get(i).set(values[i]);
        dotColor.set(colorChoice);
        onClose();
    }

    private static String display(double value) {
        return value == (int) value ? Integer.toString((int) value) : Double.toString(value);
    }

    private static String range(NumberSetting setting) {
        return "Enter " + display(setting.min()) + " to " + display(setting.max());
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public void removed() { blur.close(); }

    @Override public void renderBackground(GuiGraphics g, int mx, int my, float delta) {
        blur.capture(minecraft);
        g.fill(0, 0, width, height, GlassStyle.SCRIM);
    }

    @Override public void render(GuiGraphics g, int mx, int my, float delta) {
        RoundedRenderer.surface(g, x, y, panelWidth, panelHeight, GlassStyle.radius(GlassStyle.LARGE), 1, blur.texture());
        ClientFonts.drawBold(g, "RTP settings", x + 11, y + 7, GlassStyle.TEXT);
        for (int i = 0; i < numbers.size(); i++) {
            ClientFonts.draw(g, numbers.get(i).label(), x + 11, y + 24 + i * ROW, GlassStyle.TEXT);
        }
        ClientFonts.draw(g, dotColor.label(), x + 11, y + 24 + numbers.size() * ROW, GlassStyle.TEXT);
        if (error != null) ClientFonts.draw(g, error, x + 11, footer + 4, 0xfff59892);
        super.render(g, mx, my, delta);
    }
}
