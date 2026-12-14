package com.scrimmy.client.gui;

import com.scrimmy.client.render.ClientFonts;
import com.scrimmy.client.render.ClientFonts.RetainedLabel;
import com.scrimmy.client.render.PanelBlur;
import com.scrimmy.client.render.RoundedRenderer;
import com.scrimmy.client.setting.BooleanSetting;
import com.scrimmy.client.setting.ModeSetting;
import com.scrimmy.client.setting.MultiSelectSetting;
import com.scrimmy.client.setting.NumberSetting;
import com.scrimmy.client.theme.GlassStyle;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** RTP controls reached from the module settings. */
public final class RtpSettingsScreen extends Screen {
    private static final int ROW = 22, HEIGHT = 216;
    private static final String[] TABS = {"Regions", "Timing", "Map"};
    private static final int REGIONS = 0, TIMING = 1, MAP = 2;

    private final List<NumberSetting> numbers;
    private final int timingCount;
    private final ModeSetting dotColor, region;
    private final BooleanSetting pauseNearCenter, cycleRegions;
    private final MultiSelectSetting enabledRegions;
    private final Screen parent;
    private final PanelBlur blur = new PanelBlur();
    private final EditBox[] fields;
    private final RetainedLabel[] numberLabels;
    private final String[] drafts;
    private final double[] values;
    private final Set<String> selectedRegions;
    private boolean pauseChoice, cycleChoice, dropdown;
    private String colorChoice, regionChoice, validationError;
    private RetainedLabel heading, regionLabel, cycleLabel, enabledLabel, colorLabel, pauseLabel, errorLabel;
    private ScreenRectangle viewport;
    private int tab, x, y, panelWidth, body, footer, fontRevision = -1;

    public RtpSettingsScreen(List<NumberSetting> timing, List<NumberSetting> mapNumbers, ModeSetting dotColor,
                             BooleanSetting pauseNearCenter, ModeSetting region, BooleanSetting cycleRegions,
                             MultiSelectSetting enabledRegions, Screen parent) {
        super(ClientFonts.component("RTP settings"));
        this.numbers = new ArrayList<>(timing);
        numbers.addAll(mapNumbers);
        timingCount = timing.size();
        this.dotColor = dotColor;
        this.pauseNearCenter = pauseNearCenter;
        this.region = region;
        this.cycleRegions = cycleRegions;
        this.enabledRegions = enabledRegions;
        this.parent = parent;
        fields = new EditBox[numbers.size()];
        numberLabels = new RetainedLabel[numbers.size()];
        drafts = new String[numbers.size()];
        values = new double[numbers.size()];
        for (int i = 0; i < drafts.length; i++) drafts[i] = display(numbers.get(i).get());
        colorChoice = dotColor.get();
        regionChoice = region.get();
        pauseChoice = pauseNearCenter.get();
        cycleChoice = cycleRegions.get();
        selectedRegions = new HashSet<>(enabledRegions.get());
    }

    @Override protected void init() {
        viewport = new ScreenRectangle(0, 0, width, height);
        tick();
        panelWidth = Math.min(350, width - 18);
        x = (width - panelWidth) / 2;
        y = (height - HEIGHT) / 2;
        body = y + 46;
        footer = y + HEIGHT - 23;
        int tabWidth = (panelWidth - 30) / TABS.length;
        for (int i = 0; i < TABS.length; i++) {
            int target = i;
            var button = new GlassButton(x + 11 + i * (tabWidth + 4), y + 19, tabWidth, 18, TABS[i],
                    pressed -> showTab(target));
            button.active = i != tab;
            addRenderableWidget(button);
        }
        if (tab == REGIONS) initRegions();
        else initNumbers();
        addRenderableWidget(new GlassButton(x + panelWidth - 127, footer, 52, 16, "Save", button -> save()));
        addRenderableWidget(new GlassButton(x + panelWidth - 69, footer, 58, 16, "Cancel", button -> onClose()));
    }

    private void showTab(int target) {
        tab = target;
        dropdown = false;
        validationError = null;
        errorLabel = null;
        rebuildWidgets();
    }

    private void initRegions() {
        int right = x + panelWidth - 119;
        addRenderableWidget(new GlassButton(right, body, 108, 18, dropdown ? regionChoice + "  -" : regionChoice + "  +",
                button -> {
                    dropdown = !dropdown;
                    rebuildWidgets();
                }));
        if (dropdown) {
            var options = region.options();
            for (int i = 0; i < options.size(); i++) {
                String option = options.get(i);
                addRenderableWidget(new GlassButton(right, body + 20 + i * 17, 108, 16, option, button -> {
                    regionChoice = option;
                    dropdown = false;
                    rebuildWidgets();
                }));
            }
            return;
        }

        addRenderableWidget(new GlassButton(right, body + ROW, 108, 18, onOff(cycleChoice), button -> {
            cycleChoice = !cycleChoice;
            rebuildWidgets();
        }));
        if (!cycleChoice) return;

        int optionWidth = (panelWidth - 26) / 2;
        var options = enabledRegions.options();
        for (int i = 0; i < options.size(); i++) {
            String option = options.get(i);
            boolean selected = selectedRegions.contains(option);
            var button = new GlassButton(x + 11 + (i % 2) * (optionWidth + 4), body + 56 + (i / 2) * 20,
                    optionWidth, 18, option + " · " + onOff(selected), pressed -> {
                        if (selected) selectedRegions.remove(option);
                        else selectedRegions.add(option);
                        rebuildWidgets();
                    });
            button.active = !selected || selectedRegions.size() > 1;
            addRenderableWidget(button);
        }
    }

    private void initNumbers() {
        int first = tab == TIMING ? 0 : timingCount;
        int end = tab == TIMING ? timingCount : numbers.size();
        int right = x + panelWidth - 119;
        for (int i = first; i < end; i++) {
            int index = i;
            NumberSetting number = numbers.get(i);
            EditBox field = new EditBox(ClientFonts.widgetFont(), right, body + (i - first) * ROW,
                    108, 18, ClientFonts.component(number.label()));
            field.setMaxLength(10);
            field.setFilter(value -> value.chars().allMatch(c -> c == '.' || c >= '0' && c <= '9'));
            field.setValue(drafts[i]);
            field.setResponder(value -> {
                drafts[index] = value;
                validationError = null;
                errorLabel = null;
            });
            field.setTooltip(Tooltip.create(ClientFonts.component(range(number))));
            fields[i] = addRenderableWidget(field);
        }
        if (tab != MAP) return;
        int afterFields = body + (end - first) * ROW;
        addRenderableWidget(new GlassButton(right, afterFields, 108, 18, colorChoice, button -> {
            var options = dotColor.options();
            colorChoice = options.get((options.indexOf(colorChoice) + 1) % options.size());
            button.setMessage(ClientFonts.component(colorChoice));
        }));
        addRenderableWidget(new GlassButton(right, afterFields + ROW, 108, 18, onOff(pauseChoice), button -> {
            pauseChoice = !pauseChoice;
            button.setMessage(ClientFonts.component(onOff(pauseChoice)));
        }));
    }

    private void save() {
        for (int i = 0; i < drafts.length; i++) {
            NumberSetting number = numbers.get(i);
            double value;
            try {
                value = Double.parseDouble(drafts[i]);
            } catch (NumberFormatException e) {
                value = Double.NaN;
            }
            if (!(value >= number.min() && value <= number.max())) {
                showTab(i < timingCount ? TIMING : MAP);
                validationError = range(number);
                errorLabel = ClientFonts.retain(validationError, false);
                setFocused(fields[i]);
                return;
            }
            values[i] = value;
        }
        for (int i = 0; i < numbers.size(); i++) numbers.get(i).set(values[i]);
        dotColor.set(colorChoice);
        pauseNearCenter.set(pauseChoice);
        region.set(regionChoice);
        cycleRegions.set(cycleChoice);
        enabledRegions.set(enabledRegions.options().stream().filter(selectedRegions::contains).toList());
        onClose();
    }

    private static String onOff(boolean enabled) { return enabled ? "On" : "Off"; }

    private static String display(double value) {
        return value == (int) value ? Integer.toString((int) value) : Double.toString(value);
    }

    private static String range(NumberSetting setting) {
        return "Enter " + display(setting.min()) + " to " + display(setting.max());
    }

    @Override public boolean keyPressed(KeyEvent event) {
        if (dropdown && event.key() == GLFW.GLFW_KEY_ESCAPE) {
            dropdown = false;
            rebuildWidgets();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public void removed() { blur.close(); }

    @Override public void renderBackground(GuiGraphics g, int mx, int my, float delta) {
        blur.capture(minecraft);
        RoundedRenderer.rounded(g, 0, 0, width, height, 0, GlassStyle.SCRIM);
    }

    @Override public void tick() {
        if (fontRevision == ClientFonts.revision()) return;
        fontRevision = ClientFonts.revision();
        heading = ClientFonts.retain("RTP settings", true);
        regionLabel = ClientFonts.retain(region.label(), false);
        cycleLabel = ClientFonts.retain(cycleRegions.label(), false);
        enabledLabel = ClientFonts.retain(enabledRegions.label(), false);
        colorLabel = ClientFonts.retain(dotColor.label(), false);
        pauseLabel = ClientFonts.retain(pauseNearCenter.label(), false);
        for (int i = 0; i < numbers.size(); i++) numberLabels[i] = ClientFonts.retain(numbers.get(i).label(), false);
        errorLabel = validationError == null ? null : ClientFonts.retain(validationError, false);
    }

    @Override public void render(GuiGraphics g, int mx, int my, float delta) {
        RoundedRenderer.surface(g, x, y, panelWidth, HEIGHT, GlassStyle.radius(GlassStyle.LARGE), 1, blur.texture());
        g.nextStratum();
        heading.draw(g, x + 11, y + 6, GlassStyle.TEXT, viewport);
        if (tab == REGIONS) {
            label(g, regionLabel, body);
            if (!dropdown) {
                label(g, cycleLabel, body + ROW);
                if (cycleChoice) label(g, enabledLabel, body + 44);
            }
        } else {
            int first = tab == TIMING ? 0 : timingCount;
            int end = tab == TIMING ? timingCount : numbers.size();
            for (int i = first; i < end; i++) label(g, numberLabels[i], body + (i - first) * ROW);
            if (tab == MAP) {
                label(g, colorLabel, body + (end - first) * ROW);
                label(g, pauseLabel, body + (end - first + 1) * ROW);
            }
        }
        if (errorLabel != null) errorLabel.draw(g, x + 11, footer + 4, 0xfff59892, viewport);
        super.render(g, mx, my, delta);
    }

    private void label(GuiGraphics g, RetainedLabel label, int top) {
        label.draw(g, x + 11, top + 5, GlassStyle.TEXT, viewport);
    }
}
