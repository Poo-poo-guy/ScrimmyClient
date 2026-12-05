package com.scrimmy.client.gui;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.scrimmy.client.animation.Animation;
import com.scrimmy.client.animation.AnimationClock;
import com.scrimmy.client.config.ConfigStore;
import com.scrimmy.client.mixin.EditBoxSelectionAccessor;
import com.scrimmy.client.render.ClientFonts;
import com.scrimmy.client.render.PanelBlur;
import com.scrimmy.client.render.RoundedRenderer;
import com.scrimmy.client.theme.GlassStyle;
import com.scrimmy.client.theme.Theme;
import com.scrimmy.client.theme.ThemeAccent;
import com.scrimmy.client.theme.ThemeAccent.Preset;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.gui.render.state.GuiElementRenderState;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2f;
import org.lwjgl.glfw.GLFW;

import java.awt.Color;
import java.util.HexFormat;

/** Shared accent picker reached from the appearance settings in either ClickGUI layout. */
final class ThemeColorScreen extends Screen {
    private static final Preset[] PRESETS = Preset.values();
    private static final HexFormat HEX = HexFormat.of().withUpperCase();
    private static final String DIGITS = "0123456789ABCDEF";
    private static final int WIDTH = 324, CLOSED = 146, OPEN = 294, PAD = 14;
    private static final int CELL = (WIDTH - 2 * PAD) / PRESETS.length, SWATCH = CELL - 8;
    private static final int SWATCH_Y = 43, SWATCH_HEIGHT = 47, LABEL_Y = 100;
    private static final int CUSTOM_Y = 116, CUSTOM_HEIGHT = 22;
    private static final int WHEEL_X = 15, WHEEL_Y = 154, WHEEL_SIZE = 124, WHEEL_RADIUS = WHEEL_SIZE / 2;
    private static final int FIELD_X = 158, FIELD_W = WIDTH - PAD - FIELD_X;
    private static final int TRACK_X = FIELD_X + 5, TRACK_W = FIELD_W - 10;
    private static final int BRIGHTNESS_Y = 224, HEX_Y = 264, HEX_HEIGHT = 21;
    private static final int BACK_X = WIDTH - PAD - 48, BACK_Y = 12, BACK_W = 48, BACK_H = 20;
    private static final double OPEN_FREQUENCY = 27, SWATCH_FREQUENCY = 31;

    private enum Drag { NONE, WHEEL, BRIGHTNESS }

    private record Frame(int panelHeight, float x, float y, ScreenRectangle customClip) {}

    private final Screen parent;
    private final Theme theme;
    private final ConfigStore config;
    private final boolean fromSidebar;
    private final PanelBlur blur = new PanelBlur();
    private final WheelTexture wheel = new WheelTexture();
    private final Animation expansion = new Animation(), customHover = new Animation(), backHover = new Animation();
    private final Animation[] selection = new Animation[PRESETS.length], swatchHover = new Animation[PRESETS.length];
    private final ClientFonts.RetainedLabel[] names = new ClientFonts.RetainedLabel[PRESETS.length];
    private final ClientFonts.RetainedLabel[][] hexDigits = new ClientFonts.RetainedLabel[6][16];
    private final Frame[] frames = new Frame[OPEN - CLOSED + 1];
    private final float[] hsv = new float[3], prefixWidths = new float[8];

    private ClientFonts.RetainedLabel heading, back, customLabel, previewLabel, brightnessLabel, hexLabel, hexError, hexText, hexHash;
    private int fontRevision = -1;
    private ScreenRectangle viewport;
    private Frame frame;
    private float scale, customOpacity, hue, saturation, brightness;
    private float wheelMarkerX, wheelMarkerY;
    private EditBox hex;
    private String canonicalHex;
    private int caret, selectionFrom, selectionTo;
    private boolean custom, invalidHex;
    private Drag drag = Drag.NONE;

    ThemeColorScreen(Screen parent, Theme theme, ConfigStore config, boolean fromSidebar) {
        super(Component.literal("Accent color"));
        this.parent = parent;
        this.theme = theme;
        this.config = config;
        this.fromSidebar = fromSidebar;
        Preset selected = theme.colors.selected();
        for (int i = 0; i < PRESETS.length; i++) {
            selection[i] = new Animation(selected == PRESETS[i] ? 1 : 0);
            swatchHover[i] = new Animation();
        }
        readColor(theme.accent.get());
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override protected void init() {
        String draft = hex == null || drag != Drag.NONE ? null : hex.getValue();
        viewport = new ScreenRectangle(0, 0, width, height);
        int marginX = Math.min(8, Math.max(0, (width - 1) / 2));
        int marginY = Math.min(8, Math.max(0, (height - 1) / 2));
        scale = Math.min(theme.guiScale.get().floatValue(), Math.min(
                Math.max(1, width - 2 * marginX) / (float) WIDTH, Math.max(1, height - 2 * marginY) / (float) OPEN));
        for (int i = 0; i < frames.length; i++) {
            int height = CLOSED + i;
            float x = (width - WIDTH * scale) / 2, y = (this.height - height * scale) / 2;
            int left = (int) Math.ceil(x + PAD * scale), top = (int) Math.ceil(y + (CLOSED - 1) * scale);
            int right = (int) Math.floor(x + (WIDTH - PAD) * scale);
            int bottom = (int) Math.floor(y + (height - 6) * scale);
            frames[i] = new Frame(height, x, y, new ScreenRectangle(left, top,
                    Math.max(0, right - left), Math.max(0, bottom - top)));
        }
        frame = frames[Math.round(expansion.value() * (frames.length - 1))];
        drag = Drag.NONE;
        hex = addWidget(new EditBox(ClientFonts.widgetFont(), 0, 0,
                Math.max(1, Math.round((FIELD_W - 12) * scale)), Math.max(1, Math.round(HEX_HEIGHT * scale)),
                Component.literal("Hex color")));
        hex.setBordered(false);
        hex.setMaxLength(7);
        hex.setFilter(ThemeColorScreen::validHexDraft);
        hex.setResponder(this::refreshHexText);
        refreshLabels();
        syncHex();
        if (draft != null) hex.setValue(draft);
        refreshHexText(hex.getValue());
        updateHexBounds();
    }

    @Override public void tick() {
        if (fontRevision != ClientFonts.revision()) refreshLabels();
    }

    private void refreshLabels() {
        fontRevision = ClientFonts.revision();
        heading = ClientFonts.retain("Accent color", true);
        back = ClientFonts.retain("Back", false);
        customLabel = ClientFonts.retain("Custom", true);
        previewLabel = ClientFonts.retain("Preview", false);
        brightnessLabel = ClientFonts.retain("Brightness", false);
        hexLabel = ClientFonts.retain("Hex · Enter to apply", false);
        hexError = ClientFonts.retain("Use six hex digits", false);
        hexHash = ClientFonts.retain("#", false);
        for (int digit = 0; digit < 16; digit++) {
            String value = String.valueOf(DIGITS.charAt(digit));
            for (int index = 0; index < hexDigits.length; index++) hexDigits[index][digit] = ClientFonts.retain(value, false);
        }
        for (int i = 0; i < PRESETS.length; i++) names[i] = ClientFonts.retain(PRESETS[i].label, false);
        if (hex != null) refreshHexText(hex.getValue());
        wheel.prepare(minecraft);
    }

    private boolean animated() {
        return theme.animations.get() && (!fromSidebar || !theme.guiAnimations.get().equals("Off"));
    }

    @Override public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float delta) {
        blur.capture(minecraft);
        RoundedRenderer.rounded(g, 0, 0, width, height, 0, GlassStyle.SCRIM);
    }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        boolean animate = animated();
        double seconds = AnimationClock.UI.delta() * theme.animationSpeed.get();
        if (fromSidebar && theme.guiAnimations.get().equals("Fast")) seconds *= SidebarMotion.FAST_MULTIPLIER;
        customOpacity = SidebarMotion.unit(move(expansion, custom ? 1 : 0, seconds, OPEN_FREQUENCY, animate));
        Frame shown = frames[Math.round(customOpacity * (frames.length - 1))];
        if (shown != frame) {
            frame = shown;
            updateHexBounds();
        }
        float mx = localX(mouseX), my = localY(mouseY);
        boolean pressed = GlassStyle.pointerDown();

        g.pose().pushMatrix().translate(frame.x(), frame.y()).scale(scale, scale);
        g.nextStratum();
        RoundedRenderer.surface(g, 0, 0, WIDTH, frame.panelHeight(), GlassStyle.radius(GlassStyle.LARGE), 1, blur.texture());
        g.nextStratum();
        heading.draw(g, PAD, 17, GlassStyle.TEXT, viewport);
        fill(g, BACK_X, BACK_Y, BACK_W, BACK_H, GlassStyle.SMALL,
                row(backHover, inside(mx, my, BACK_X, BACK_Y, BACK_W, BACK_H), pressed, seconds, animate), null);
        back.draw(g, BACK_X + (BACK_W - back.width()) / 2, 18, GlassStyle.TEXT, viewport);
        renderPresets(g, mx, my, pressed, seconds, animate);

        int customFill = row(customHover, inside(mx, my, PAD, CUSTOM_Y, WIDTH - 2 * PAD, CUSTOM_HEIGHT), pressed, seconds, animate);
        fill(g, PAD, CUSTOM_Y, WIDTH - 2 * PAD, CUSTOM_HEIGHT, GlassStyle.SMALL, customFill, null);
        customLabel.draw(g, PAD + 9, CUSTOM_Y + 7, GlassStyle.TEXT, viewport);
        int stem = Math.round(7 * (1 - customOpacity));
        fill(g, WIDTH - PAD - 37, CUSTOM_Y + 10, 7, 1, GlassStyle.SMALL, GlassStyle.MUTED, null);
        fill(g, WIDTH - PAD - 34, CUSTOM_Y + 11 - stem / 2, 1, stem, GlassStyle.SMALL, GlassStyle.MUTED, null);
        fill(g, WIDTH - PAD - 22, CUSTOM_Y + 5, 14, 12, GlassStyle.SMALL, rawColor(), null);
        RoundedRenderer.outline(g, WIDTH - PAD - 22, CUSTOM_Y + 5, 14, 12, GlassStyle.radius(GlassStyle.SMALL),
                GlassStyle.alpha(GlassStyle.MUTED, .55f));
        if (theme.colors.selected() == null) {
            RoundedRenderer.outline(g, PAD, CUSTOM_Y, WIDTH - 2 * PAD, CUSTOM_HEIGHT, GlassStyle.radius(GlassStyle.SMALL),
                    GlassStyle.alpha(theme.colors.displayed(), .45f));
        }

        if (frame.customClip().height() > 0) renderCustom(g);
        g.pose().popMatrix();
    }

    private void renderPresets(GuiGraphics g, float mx, float my, boolean pressed, double seconds, boolean animated) {
        Preset active = theme.colors.selected();
        for (int i = 0; i < PRESETS.length; i++) {
            int x = swatchX(i);
            boolean hovered = inside(mx, my, x, SWATCH_Y, SWATCH, SWATCH_HEIGHT);
            float hover = move(swatchHover[i], hovered ? (pressed ? -1 : 1) : 0, seconds, SWATCH_FREQUENCY, animated);
            float amount = SidebarMotion.unit(move(selection[i], active == PRESETS[i] ? 1 : 0, seconds, SWATCH_FREQUENCY, animated));
            int color = PRESETS[i].color;
            if (hover > 0) color = mix(color, GlassStyle.TEXT, hover * .12f);
            else if (hover < 0) color = mix(color, GlassStyle.TINT, -hover * .12f);
            fill(g, x, SWATCH_Y, SWATCH, SWATCH_HEIGHT, GlassStyle.MEDIUM, color, null);
            int radius = GlassStyle.radius(GlassStyle.MEDIUM);
            if (amount > .001f) {
                RoundedRenderer.outline(g, x - 3, SWATCH_Y - 3, SWATCH + 6, SWATCH_HEIGHT + 6, radius + 3,
                        GlassStyle.alpha(PRESETS[i].color, .25f * amount));
                RoundedRenderer.outline(g, x - 2, SWATCH_Y - 2, SWATCH + 4, SWATCH_HEIGHT + 4, radius + 2,
                        GlassStyle.alpha(GlassStyle.TEXT, .78f * amount));
                check(g, x + SWATCH - 15, SWATCH_Y + 12, GlassStyle.alpha(GlassStyle.TINT, amount));
            }
            names[i].draw(g, x + (SWATCH - names[i].width()) / 2, LABEL_Y,
                    mix(GlassStyle.MUTED, GlassStyle.TEXT, amount), viewport);
        }
    }

    private void renderCustom(GuiGraphics g) {
        ScreenRectangle clip = frame.customClip();
        int rgb = Math.round(brightness * 255);
        int wheelTint = GlassStyle.alpha(0xff000000 | rgb * 0x010101, customOpacity);
        wheel.draw(g, wheelTint, clip);
        marker(g, wheelMarkerX, wheelMarkerY, clip);

        previewLabel.draw(g, FIELD_X, 160, GlassStyle.alpha(GlassStyle.MUTED, customOpacity), clip);
        fill(g, FIELD_X, 173, FIELD_W, 25, GlassStyle.SMALL, GlassStyle.alpha(rawColor(), customOpacity), clip);
        RoundedRenderer.outline(g, FIELD_X, 173, FIELD_W, 25, GlassStyle.radius(GlassStyle.SMALL),
                GlassStyle.alpha(GlassStyle.MUTED, .55f * customOpacity), clip);
        brightnessLabel.draw(g, FIELD_X, 207, GlassStyle.alpha(GlassStyle.MUTED, customOpacity), clip);
        fill(g, TRACK_X, BRIGHTNESS_Y, TRACK_W, 4, GlassStyle.SMALL, GlassStyle.alpha(GlassStyle.TRACK, customOpacity), clip);
        fill(g, TRACK_X, BRIGHTNESS_Y, Math.round(TRACK_W * brightness), 4, GlassStyle.SMALL,
                GlassStyle.alpha(theme.colors.displayed(), customOpacity), clip);
        marker(g, TRACK_X + TRACK_W * brightness, BRIGHTNESS_Y + 2, clip);

        (invalidHex ? hexError : hexLabel).draw(g, FIELD_X, 250, GlassStyle.alpha(GlassStyle.MUTED, customOpacity), clip);
        int fieldFill = hex.isFocused() ? GlassStyle.selected(GlassStyle.ROW) : GlassStyle.ROW;
        fill(g, FIELD_X, HEX_Y, FIELD_W, HEX_HEIGHT, GlassStyle.SMALL, GlassStyle.alpha(fieldFill, customOpacity), clip);
        float textX = FIELD_X + 6;
        if (hex.isFocused() && hex.isVisible()) {
            float left = prefixWidths[selectionFrom], right = prefixWidths[selectionTo];
            fill(g, Math.round(textX + left), HEX_Y + 5, Math.round(right - left), 12, GlassStyle.SMALL,
                    GlassStyle.alpha(GlassStyle.accent(), .32f * customOpacity), clip);
            fill(g, Math.round(textX + prefixWidths[caret]), HEX_Y + 5, 1, 12, GlassStyle.SMALL,
                    GlassStyle.alpha(GlassStyle.accent(), customOpacity), clip);
        }
        int textColor = GlassStyle.alpha(GlassStyle.TEXT, customOpacity);
        if (drag == Drag.NONE) hexText.draw(g, textX, HEX_Y + 7, textColor, clip);
        else renderLiveHex(g, textX, textColor, clip);
    }

    private void renderLiveHex(GuiGraphics g, float x, int color, ScreenRectangle clip) {
        hexHash.draw(g, x, HEX_Y + 7, color, clip);
        x += hexHash.width();
        int raw = rawColor();
        for (int i = 0; i < hexDigits.length; i++) {
            ClientFonts.RetainedLabel digit = hexDigits[i][raw >>> ((5 - i) * 4) & 15];
            digit.draw(g, x, HEX_Y + 7, color, clip);
            x += digit.width();
        }
    }

    private void check(GuiGraphics g, int x, int y, int color) {
        g.pose().pushMatrix().translate(x, y).rotate(-.72f);
        fill(g, 0, 0, 9, 2, GlassStyle.SMALL, color, null);
        g.pose().popMatrix();
        g.pose().pushMatrix().translate(x - 3, y - 3).rotate(.74f);
        fill(g, 0, 0, 5, 2, GlassStyle.SMALL, color, null);
        g.pose().popMatrix();
    }

    private void marker(GuiGraphics g, float x, float y, ScreenRectangle clip) {
        g.pose().pushMatrix().translate(x, y);
        fill(g, -5, -5, 10, 10, GlassStyle.SMALL, GlassStyle.alpha(GlassStyle.TINT, customOpacity), clip);
        fill(g, -3, -3, 6, 6, GlassStyle.SMALL, GlassStyle.alpha(GlassStyle.KNOB, customOpacity), clip);
        g.pose().popMatrix();
    }

    private static void fill(GuiGraphics g, int x, int y, int w, int h, int radius, int color, ScreenRectangle clip) {
        if (clip == null) RoundedRenderer.rounded(g, x, y, w, h, GlassStyle.radius(radius), color);
        else RoundedRenderer.rounded(g, x, y, w, h, GlassStyle.radius(radius), color, clip);
    }

    private static float move(Animation motion, double target, double delta, double frequency, boolean animated) {
        if (!animated || SidebarMotion.settled(motion, target)) {
            if (motion.value() != (float) target || motion.velocity() != 0) motion.snap(target);
            return (float) target;
        }
        return motion.spring(target, delta, frequency, 1);
    }

    private static int row(Animation motion, boolean hover, boolean pressed, double seconds, boolean animated) {
        return GlassStyle.row(move(motion, hover ? (pressed ? -1 : 1) : 0, seconds, SWATCH_FREQUENCY, animated));
    }

    private static int mix(int a, int b, float weight) {
        return com.scrimmy.client.setting.GradientSetting.mix(a, b, weight);
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
        if (event.button() != 0) return super.mouseClicked(event, twice);
        float x = localX(event.x()), y = localY(event.y());
        if (hex.isVisible() && inside(x, y, FIELD_X, HEX_Y, FIELD_W, HEX_HEIGHT)) {
            boolean handled = super.mouseClicked(event, twice);
            if (!handled) setFocused(hex);
            updateCaret();
            return true;
        }
        if (hex.isFocused()) {
            applyHex();
            setFocused(null);
        }
        if (inside(x, y, BACK_X, BACK_Y, BACK_W, BACK_H)) { onClose(); return true; }
        for (int i = 0; i < PRESETS.length; i++) {
            if (inside(x, y, swatchX(i), SWATCH_Y, SWATCH, SWATCH_HEIGHT)) {
                theme.colors.select(PRESETS[i], !animated());
                readColor(theme.accent.get());
                syncHex();
                return true;
            }
        }
        if (inside(x, y, PAD, CUSTOM_Y, WIDTH - 2 * PAD, CUSTOM_HEIGHT)) {
            custom = !custom;
            updateHexBounds();
            return true;
        }
        if (!custom || y < CLOSED || y >= frame.panelHeight() - 6) return false;
        float dx = x - WHEEL_X - WHEEL_RADIUS, dy = y - WHEEL_Y - WHEEL_RADIUS;
        if (dx * dx + dy * dy <= WHEEL_RADIUS * WHEEL_RADIUS) drag = Drag.WHEEL;
        else if (inside(x, y, FIELD_X - 4, BRIGHTNESS_Y - 7, FIELD_W + 8, 18)) drag = Drag.BRIGHTNESS;
        else return false;
        updateDrag(x, y);
        return true;
    }

    @Override public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (drag == Drag.NONE) {
            boolean handled = super.mouseDragged(event, dx, dy);
            updateCaret();
            return handled;
        }
        updateDrag(localX(event.x()), localY(event.y()));
        return true;
    }

    @Override public boolean mouseReleased(MouseButtonEvent event) {
        if (drag == Drag.NONE || event.button() != 0) return super.mouseReleased(event);
        drag = Drag.NONE;
        syncHex();
        return true;
    }

    @Override public boolean keyPressed(KeyEvent event) {
        if (hex.isFocused()) {
            int key = event.key();
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                applyHex();
                return true;
            }
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                syncHex();
                setFocused(null);
                return true;
            }
        }
        boolean handled = super.keyPressed(event);
        updateCaret();
        return handled;
    }

    @Override public boolean charTyped(CharacterEvent event) {
        boolean handled = super.charTyped(event);
        updateCaret();
        return handled;
    }

    @Override public void onClose() {
        if (hex != null && hex.isFocused()) applyHex();
        minecraft.setScreen(parent);
    }

    @Override public void removed() {
        blur.close();
        config.save();
    }

    private void updateDrag(float x, float y) {
        if (drag == Drag.WHEEL) {
            float dx = x - WHEEL_X - WHEEL_RADIUS, dy = y - WHEEL_Y - WHEEL_RADIUS;
            double distance = Math.hypot(dx, dy);
            saturation = (float) Math.min(1, distance / (WHEEL_RADIUS - 1));
            if (distance > .01) {
                double turns = Math.atan2(dy, dx) / (2 * Math.PI);
                hue = (float) (turns - Math.floor(turns));
            }
            positionMarker();
        } else brightness = Math.clamp((x - TRACK_X) / TRACK_W, 0, 1);
        theme.colors.custom(Color.HSBtoRGB(hue, saturation, brightness), true);
        invalidHex = false;
    }

    private void readColor(int color) {
        Color.RGBtoHSB(color >> 16 & 255, color >> 8 & 255, color & 255, hsv);
        // Keep the intended hue on gray, and both hue and saturation at zero brightness.
        if (hsv[1] > 0) hue = hsv[0];
        if (hsv[2] > 0) saturation = hsv[1];
        brightness = hsv[2];
        positionMarker();
    }

    private void positionMarker() {
        double angle = hue * Math.PI * 2;
        float radius = (WHEEL_RADIUS - 1) * saturation;
        wheelMarkerX = WHEEL_X + WHEEL_RADIUS + (float) Math.cos(angle) * radius;
        wheelMarkerY = WHEEL_Y + WHEEL_RADIUS + (float) Math.sin(angle) * radius;
    }

    private void applyHex() {
        String value = hex.getValue();
        if (value.equals(canonicalHex)) return;
        int rgb = ThemeAccent.parseRgb(value);
        if (rgb < 0) { invalidHex = true; return; }
        theme.colors.custom(rgb, !animated());
        readColor(rgb);
        syncHex();
    }

    private void syncHex() {
        int raw = rawColor();
        int current = canonicalHex == null ? -1 : ThemeAccent.parseRgb(canonicalHex);
        if ((raw & 0xffffff) != current) canonicalHex = "#" + HEX.toHexDigits(raw & 0xffffff).substring(2);
        if (!canonicalHex.equals(hex.getValue())) hex.setValue(canonicalHex);
        invalidHex = false;
        updateCaret();
    }

    private void refreshHexText(String text) {
        invalidHex = false;
        hexText = ClientFonts.retain(text, false);
        for (int i = 0; i <= text.length(); i++) prefixWidths[i] = ClientFonts.widthExact(text.substring(0, i));
        updateCaret();
    }

    private void updateCaret() {
        caret = Math.clamp(hex.getCursorPosition(), 0, hex.getValue().length());
        int other = Math.clamp(((EditBoxSelectionAccessor) hex).scrimmy$selectionAnchor(), 0, hex.getValue().length());
        selectionFrom = Math.min(caret, other);
        selectionTo = Math.max(caret, other);
    }

    private void updateHexBounds() {
        hex.setX(Math.round(frame.x() + (FIELD_X + 6) * scale));
        hex.setY(Math.round(frame.y() + HEX_Y * scale));
        hex.setVisible(custom && frame.panelHeight() >= HEX_Y + HEX_HEIGHT + 6);
    }

    private static boolean validHexDraft(String value) {
        int start = value.startsWith("#") ? 1 : 0;
        if (value.length() - start > 6) return false;
        for (int i = start; i < value.length(); i++) if (Character.digit(value.charAt(i), 16) < 0) return false;
        return true;
    }

    private int rawColor() { return theme.accent.get() | 0xff000000; }
    private float localX(double x) { return (float) ((x - frame.x()) / scale); }
    private float localY(double y) { return (float) ((y - frame.y()) / scale); }
    private static int swatchX(int i) { return PAD + CELL * i + (CELL - SWATCH) / 2; }
    private static boolean inside(float x, float y, int left, int top, int w, int h) {
        return x >= left && y >= top && x < left + w && y < top + h;
    }

    /** The wheel is a single cached texture and retained quad. Vertex tint controls its brightness. */
    private static final class WheelTexture implements GuiElementRenderState {
        private static final Identifier ID = Identifier.fromNamespaceAndPath("scrimmyclient", "textures/gui/theme_color_wheel.png");
        private final Matrix3x2f pose = new Matrix3x2f();
        private TextureSetup texture;
        private ScreenRectangle clip;
        private int tint;

        void prepare(net.minecraft.client.Minecraft client) {
            var cached = client.getTextureManager().getTexture(ID);
            texture = TextureSetup.singleTexture(cached.getTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
        }

        void draw(GuiGraphics g, int tint, ScreenRectangle clip) {
            if (tint >>> 24 == 0) return;
            this.tint = tint;
            this.clip = clip;
            pose.set(g.pose()).translate(WHEEL_X, WHEEL_Y);
            g.guiRenderState.submitGuiElement(this);
        }

        @Override public RenderPipeline pipeline() { return RenderPipelines.GUI_TEXTURED; }
        @Override public TextureSetup textureSetup() { return texture; }
        @Override public ScreenRectangle scissorArea() { return clip; }
        @Override public ScreenRectangle bounds() { return clip; }
        @Override public void buildVertices(VertexConsumer v) {
            v.addVertexWith2DPose(pose, 0, 0).setUv(0, 0).setColor(tint);
            v.addVertexWith2DPose(pose, 0, WHEEL_SIZE).setUv(0, 1).setColor(tint);
            v.addVertexWith2DPose(pose, WHEEL_SIZE, WHEEL_SIZE).setUv(1, 1).setColor(tint);
            v.addVertexWith2DPose(pose, WHEEL_SIZE, 0).setUv(1, 0).setColor(tint);
        }
    }
}
